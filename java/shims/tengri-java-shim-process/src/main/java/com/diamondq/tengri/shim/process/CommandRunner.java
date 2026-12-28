package com.diamondq.tengri.shim.process;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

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
   * The environment of a child (EX-D2 point 2): the entries that a process cannot start without, and the host's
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

  static boolean isWindows() {
    return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
  }

  /**
   * Runs a command.
   *
   * @param program the resolved program
   * @param args the arguments, which do not hold the program
   * @param env the whole environment of the child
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
    command.addAll(args);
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
    process.descendants().forEach(ProcessHandle::destroyForcibly);
    process.destroyForcibly();
    process.waitFor(5, TimeUnit.SECONDS);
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
