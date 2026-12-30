package com.diamondq.tengri.shim.process;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runs one command to its end, for the health check of {@code start} (EX-D7 point 5): the program is launched directly
 * with its arguments (EX-D1), with a minimal environment (EX-D2 point 2) and a working directory that is never the
 * host's (EX-D2 point 3). A call that passes its timeout is ended with its whole process tree.
 */
final class CommandRunner {

  /** The most characters of output that are kept: the tail. */
  private static final int TAIL = 4000;

  private CommandRunner() {
  }

  /**
   * The result of a command.
   *
   * @param exitCode the exit code, or -1 when it timed out
   * @param timedOut true when the command did not end in time and was killed
   * @param tail the tail of stdout and stderr together
   */
  record Result(int exitCode, boolean timedOut, String tail) {
  }

  /**
   * The environment of a program run (EX-D2 point 2): the entries that a process cannot start without, and the host's
   * {@code PATH} only when {@code inheritPath} is true. Nothing else of the host's environment is passed.
   *
   * @param inheritPath whether to pass the host's {@code PATH}
   * @return the environment
   */
  static Map<String, String> minimalEnvironment(boolean inheritPath) {
    Map<String, String> env = new LinkedHashMap<>();
    boolean windows = isWindows();
    for (String name : windows ? List.of("SystemRoot", "SystemDrive", "TEMP", "TMP") : List.<String>of()) {
      String value = System.getenv(name);
      if (value != null) env.put(name, value);
    }
    if (inheritPath) {
      String path = System.getenv(windows ? "Path" : "PATH");
      if (path == null) path = System.getenv("PATH");
      if (path != null) env.put(windows ? "Path" : "PATH", path);
    }
    return env;
  }

  /**
   * One argument as {@link ProcessBuilder} must get it so that the program receives exactly this argument (JX-D3 point
   * 4). On Windows the process gets one command line, and the JDK joins the arguments without escaping a quote in them
   * and drops an empty one; so an argument that is empty, or holds a quote, a space or a tab, is quoted here by the rules
   * of the C runtime (a quote becomes a backslash and a quote, the backslashes before a quote or the closing quote are
   * doubled). The JDK leaves an argument that starts and ends with a quote as it is. Elsewhere the argument is passed as
   * it is.
   *
   * @param value the argument
   * @return the argument to give to the {@link ProcessBuilder}
   */
  static String argument(String value) {
    if (!isWindows()) return value;
    if (!value.isEmpty() && value.indexOf('"') < 0 && value.indexOf(' ') < 0 && value.indexOf('\t') < 0) return value;
    StringBuilder sb = new StringBuilder("\"");
    int backslashes = 0;
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '\\') {
        backslashes++;
        continue;
      }
      if (c == '"') sb.append("\\".repeat(backslashes * 2 + 1)).append('"');
      else sb.append("\\".repeat(backslashes)).append(c);
      backslashes = 0;
    }
    sb.append("\\".repeat(backslashes * 2)).append('"');
    return sb.toString();
  }

  static boolean isWindows() {
    return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
  }

  /**
   * Runs a command.
   *
   * @param program the resolved program
   * @param args the arguments, which do not hold the program
   * @param env the whole environment of the program
   * @param dir the working directory
   * @param timeoutSeconds how long to wait before the process tree is killed
   * @return the result
   * @throws IOException when the process cannot be launched
   * @throws InterruptedException when the thread is interrupted while it waits
   */
  static Result run(Path program, List<String> args, Map<String, String> env, Path dir, long timeoutSeconds)
    throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(program.toString());
    for (String a : args)
      command.add(argument(a));
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.directory(dir.toFile());
    builder.environment().clear();
    builder.environment().putAll(env);
    builder.redirectErrorStream(true);
    Process process = builder.start();
    process.getOutputStream().close();
    StringBuilder tail = new StringBuilder();
    Thread reader = new Thread(() -> drain(process.getInputStream(), tail), "tengri-process-output");
    reader.setDaemon(true);
    reader.start();
    boolean ended;
    try {
      ended = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
    }
    catch (InterruptedException ex) {
      kill(process);
      throw ex;
    }
    if (!ended) kill(process);
    reader.join(2000);
    String text;
    synchronized (tail) {
      text = tail.toString().strip();
    }
    return new Result(ended ? process.exitValue() : -1, !ended, text);
  }

  private static void kill(Process process) throws InterruptedException {
    List<ProcessHandle> tree = process.descendants().toList();
    tree.forEach(ProcessHandle::destroyForcibly);
    process.destroyForcibly();
    process.waitFor(5, TimeUnit.SECONDS);
  }

  /**
   * The output of a call of a method.
   *
   * @param exitCode the exit code, or -1 when the process was killed
   * @param stdout the standard output, whole (up to the limit)
   * @param stderr the whole stderr (up to the limit), stripped: what a {@code stderr} policy checks (EX-D7 point 2)
   * @param stderrTail the tail of stderr
   * @param timedOut true when {@code timeoutSeconds} passed and the process tree was killed
   * @param limitPassed true when {@code maxOutputBytes} was passed and the process tree was killed
   */
  record Output(int exitCode, byte[] stdout, String stderr, String stderrTail, boolean timedOut, boolean limitPassed) {
  }

  /** Reads a stream; it keeps all of it (stdout) or its tail (stderr), and counts the bytes of the call. */
  private static final class Drain
    implements Runnable {

    private final InputStream mIn;

    private final boolean mKeepAll;

    private final AtomicLong mTotal;

    private final long mLimit;

    private final AtomicBoolean mOver;

    private final ByteArrayOutputStream mKept = new ByteArrayOutputStream();

    Drain(InputStream in, boolean keepAll, AtomicLong total, long limit, AtomicBoolean over) {
      mIn = in;
      mKeepAll = keepAll;
      mTotal = total;
      mLimit = limit;
      mOver = over;
    }

    @Override
    public void run() {
      byte[] buffer = new byte[8192];
      try {
        int n;
        while ((n = mIn.read(buffer)) >= 0) {
          long sum = mTotal.addAndGet(n);
          if (mLimit > 0 && sum > mLimit) mOver.set(true);
          if (mOver.get()) continue;
          synchronized (mKept) {
            mKept.write(buffer, 0, n);
            if (!mKeepAll && mKept.size() > TAIL * 4) {
              byte[] all = mKept.toByteArray();
              mKept.reset();
              mKept.write(all, all.length - TAIL * 2, TAIL * 2);
            }
          }
        }
      }
      catch (IOException ex) {
        // the process ended or was killed; what was read is enough
      }
    }

    byte[] bytes() {
      synchronized (mKept) {
        return mKept.toByteArray();
      }
    }

    String text() {
      return new String(bytes(), StandardCharsets.UTF_8).strip();
    }

    String tail() {
      String text = text();
      return text.length() > TAIL ? text.substring(text.length() - TAIL) : text;
    }
  }

  /**
   * Runs a call of a method (EX-D5, EX-D6): the process gets its stdin from a thread of its own, which closes the stream,
   * and its stdout and stderr are read in threads of their own. A call that passes {@code timeoutSeconds} or
   * {@code maxOutputBytes} is ended with its whole process tree, after {@code beforeKill} has run.
   *
   * @param program the resolved program
   * @param args the arguments, which do not hold the program
   * @param env the whole environment of the program
   * @param dir the working directory
   * @param stdin the bytes written to stdin, or null for none
   * @param timeoutSeconds the time limit, or 0 for none
   * @param maxOutputBytes the limit of the bytes of stdout and stderr together, or 0 for none
   * @param beforeKill run before the kill of a timeout or a passed limit (the {@code timeoutStop} command), or null
   * @return the output
   * @throws IOException when the process cannot be launched
   * @throws InterruptedException when the thread is interrupted while it waits
   */
  static Output execute(Path program, List<String> args, Map<String, String> env, Path dir, byte[] stdin,
    long timeoutSeconds, long maxOutputBytes, Runnable beforeKill)
    throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(program.toString());
    for (String a : args)
      command.add(argument(a));
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.directory(dir.toFile());
    builder.environment().clear();
    builder.environment().putAll(env);
    Process process = builder.start();
    AtomicLong total = new AtomicLong();
    AtomicBoolean over = new AtomicBoolean();
    Drain out = new Drain(process.getInputStream(), true, total, maxOutputBytes, over);
    Drain err = new Drain(process.getErrorStream(), true, total, maxOutputBytes, over);
    Thread outThread = thread(out, "tengri-process-stdout");
    Thread errThread = thread(err, "tengri-process-stderr");
    thread(() -> {
      try (OutputStream o = process.getOutputStream()) {
        if (stdin != null) o.write(stdin);
      }
      catch (IOException ex) {
        // the program did not read all its input, or ended
      }
    }, "tengri-process-stdin");
    boolean timedOut = false;
    long deadline = timeoutSeconds > 0 ? System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds) : Long.MAX_VALUE;
    try {
      while (!process.waitFor(25, TimeUnit.MILLISECONDS)) {
        if (over.get()) break;
        if (System.nanoTime() - deadline >= 0) {
          timedOut = true;
          break;
        }
      }
    }
    catch (InterruptedException ex) {
      kill(process);
      throw ex;
    }
    boolean ended = !process.isAlive();
    if (!ended) {
      if (beforeKill != null) beforeKill.run();
      kill(process);
    }
    outThread.join(5000);
    errThread.join(5000);
    boolean limitPassed = over.get();
    return new Output(ended ? process.exitValue() : -1, out.bytes(), err.text(), err.tail(), timedOut, limitPassed);
  }

  private static Thread thread(Runnable runnable, String name) {
    Thread t = new Thread(runnable, name);
    t.setDaemon(true);
    t.start();
    return t;
  }

  private static void drain(InputStream in, StringBuilder tail) {
    byte[] buffer = new byte[2048];
    try {
      int n;
      while ((n = in.read(buffer)) >= 0) {
        synchronized (tail) {
          tail.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
          if (tail.length() > TAIL) tail.delete(0, tail.length() - TAIL);
        }
      }
    }
    catch (IOException ex) {
      // the process ended or was killed; what was read is enough
    }
  }

  /** Deletes a folder and what it holds, ignoring what cannot be deleted. */
  static void deleteTree(Path dir) {
    try (var walk = Files.walk(dir)) {
      walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
        try {
          Files.deleteIfExists(p);
        }
        catch (IOException ex) {
          // left behind
        }
      });
    }
    catch (IOException ex) {
      // left behind
    }
  }
}
