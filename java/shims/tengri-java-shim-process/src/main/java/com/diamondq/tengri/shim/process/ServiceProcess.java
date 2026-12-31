package com.diamondq.tengri.shim.process;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One process of a service binding (EX-D4, EX-D8, JX-D4, JX-D8): the launch with the allocated ports, the {@code ready}
 * check, the {@code exports}, the ring buffer of the last 200 lines of stdout and stderr, the restart by the
 * {@code restartPolicy} and the stop, which ends the whole process tree. Several instances may use one process; the
 * shim counts them in {@link #users}.
 */
final class ServiceProcess {

  /** The lines of stdout and stderr that the process keeps (JX-D4). */
  static final int RING_LINES = 200;

  /** The most characters of the output that a failure shows: the tail. */
  static final int TAIL_CHARS = 4000;

  static final long DEFAULT_READY_TIMEOUT_SECONDS = 60;

  static final long DEFAULT_READY_INTERVAL_MILLIS = 250;

  static final long DEFAULT_GRACE_SECONDS = 10;

  private static final long DEFAULT_HEALTH_TIMEOUT_SECONDS = 10;

  /** The key under which the shim shares this process, and whether it may be shared. */
  final String key;

  final boolean shared;

  /** The number of instances that use the process; the shim changes it under its own lock. */
  int users;

  private final String mComponentId;

  private final Map<?, ?> mService;

  private final ProcessShim.Effective mEffective;

  private final String mInstanceId;

  private final Object mLaunchLock = new Object();

  private final Deque<String> mRing = new ArrayDeque<>();

  private final Set<ProcessHandle> mTree = ConcurrentHashMap.newKeySet();

  private volatile Process mProcess;

  private volatile boolean mStopped;

  private volatile boolean mPatternSeen;

  private volatile Map<String, String> mExports = Map.of();

  private Map<String, String> mPorts = Map.of();

  private Map<String, String> mFound = Map.of();

  private Path mTemp;

  private Path mCwd;

  private Map<String, String> mEnv = Map.of();

  private List<Thread> mReaders = List.of();

  private Pattern mStdoutPattern;

  /**
   * @param componentId the component id
   * @param binding the {@code binding} map of the component file
   * @param effective the effective config of the instance that starts the process
   * @param instanceId the instance id for {@code {instanceId}}: that of the first user
   * @param key the key that the shim shares it under
   * @param shared whether other instances may use it
   */
  ServiceProcess(String componentId, Map<?, ?> binding, ProcessShim.Effective effective, String instanceId,
    String key, boolean shared) {
    mComponentId = componentId;
    mService = (Map<?, ?>) binding.get("service");
    mEffective = effective;
    mInstanceId = instanceId;
    this.key = key;
    this.shared = shared;
  }

  /**
   * Launches the process and waits for the {@code ready} check (EX-D8 point 2).
   *
   * @throws ProcessShimFailureException when it cannot be launched, is not ready in time or exits first; nothing of
   *   the process is left
   */
  void start() {
    synchronized (mLaunchLock) {
      launch();
    }
  }

  /**
   * The exports with their placeholders filled (EX-D8 point 4). A process that exited fails the call with the tail of
   * its output, unless the {@code restartPolicy} is {@code on-failure} and the exit code is not zero: then it is
   * launched again (EX-D8 point 5).
   *
   * @return the exports
   * @throws ProcessShimFailureException when the process is not running
   */
  Map<String, String> endpoints() {
    synchronized (mLaunchLock) {
      if (mStopped) throw new ProcessShimFailureException("The service of the component '" + mComponentId + "' is stopped",
        null, "");
      Process p = mProcess;
      if (p != null && p.isAlive()) {
        refreshTree();
        return mExports;
      }
      Integer code = p == null ? null : p.exitValue();
      String tail = tail();
      if (p != null && "on-failure".equals(mService.get("restartPolicy")) && code != 0) {
        killTree();
        cleanup();
        launch();
        return mExports;
      }
      throw new ProcessShimFailureException("The service process of the component '" + mComponentId + "' exited"
        + (code == null ? "" : " with " + code), code, tail);
    }
  }

  boolean alive() {
    Process p = mProcess;
    return p != null && p.isAlive();
  }

  /** The process id, or -1 when there is none. */
  long pid() {
    Process p = mProcess;
    return p == null ? -1 : p.pid();
  }

  /** The last lines of stdout and stderr, at most {@link #TAIL_CHARS} characters. */
  String tail() {
    String text;
    synchronized (mRing) {
      text = String.join("\n", mRing).strip();
    }
    return text.length() > TAIL_CHARS ? text.substring(text.length() - TAIL_CHARS) : text;
  }

  /** The number of lines in the ring buffer. */
  int bufferedLines() {
    synchronized (mRing) {
      return mRing.size();
    }
  }

  // ---- the launch ----

  private void launch() {
    mStopped = false;
    mPatternSeen = false;
    synchronized (mRing) {
      mRing.clear();
    }
    Map<?, ?> launch = (Map<?, ?>) mService.get("launch");
    try {
      allocatePorts();
      boolean ownCwd = launch.get("cwd") instanceof String;
      if ((!ownCwd && mEffective.workDir() == null) || ProcessProxy.mentions(mService, "{tempDir}"))
        mTemp = Files.createTempDirectory("tengri-service-").toRealPath();
      mCwd = cwd(launch);
      List<String> args = new ArrayList<>();
      if (launch.get("args") instanceof List<?> items)
        for (Object item : items)
          args.add(substitute((String) item));
      Map<String, String> env = new LinkedHashMap<>(CommandRunner.minimalEnvironment(mEffective.inheritPath()));
      if (launch.get("env") instanceof Map<?, ?> map)
        for (Map.Entry<?, ?> e : map.entrySet())
          env.put((String) e.getKey(), substitute((String) e.getValue()));
      mEnv = env;
      mFound = Map.of();
      mStdoutPattern = null;
      if (mService.get("ready") instanceof Map<?, ?> ready && ready.get("stdout") instanceof Map<?, ?> stdout)
        mStdoutPattern = BindingCheck.portablePattern((String) stdout.get("pattern"));
      List<String> command = new ArrayList<>();
      command.add(mEffective.program().toString());
      for (String a : args)
        command.add(CommandRunner.argument(a));
      ProcessBuilder builder = new ProcessBuilder(command);
      builder.directory(mCwd.toFile());
      builder.environment().clear();
      builder.environment().putAll(env);
      Process process;
      try {
        process = builder.start();
      }
      catch (IOException ex) {
        throw new ProcessShimFailureException("The service of the component '" + mComponentId + "' could not be launched: "
          + ex.getMessage(), ex);
      }
      mProcess = process;
      process.getOutputStream().close();
      mReaders = List.of(reader(process.getInputStream(), "stdout"), reader(process.getErrorStream(), "stderr"));
      refreshTree();
      waitReady();
      discover();
      Map<String, String> exports = new LinkedHashMap<>();
      if (mService.get("exports") instanceof Map<?, ?> map)
        for (Map.Entry<?, ?> e : map.entrySet())
          exports.put((String) e.getKey(), substitute((String) e.getValue()));
      mExports = Map.copyOf(exports);
    }
    catch (IOException ex) {
      killTree();
      cleanup();
      throw new ProcessShimFailureException("The service of the component '" + mComponentId + "' could not be launched: "
        + ex.getMessage(), ex);
    }
    catch (ProcessShimFailureException | InvalidPathException ex) {
      killTree();
      cleanup();
      throw ex instanceof ProcessShimFailureException f ? f : new ProcessShimFailureException(ex.getMessage(), ex);
    }
  }

  private Path cwd(Map<?, ?> launch) {
    Path cwd;
    if (launch.get("cwd") instanceof String text) {
      String value = substitute(text);
      cwd = Path.of(value);
      if (!cwd.isAbsolute()) throw new ProcessShimFailureException("The cwd '" + value + "' of the service is not an "
        + "absolute path", null, "");
    }
    else if (mEffective.workDir() != null) cwd = mEffective.workDir();
    else cwd = mTemp;
    if (!Files.isDirectory(cwd)) throw new ProcessShimFailureException("The working directory '" + cwd
      + "' of the service is not a folder", null, "");
    return cwd;
  }

  private void allocatePorts() throws IOException {
    Map<String, String> ports = new LinkedHashMap<>();
    if (mService.get("ports") instanceof List<?> names) {
      for (Object name : names)
        ports.put((String) name, Integer.toString(freePort()));
    }
    else ports.put("", Integer.toString(freePort()));
    mPorts = ports;
  }

  /** A free local port (EX-D8 point 4, JX-D8 point 2): one is bound and released just before the launch. */
  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }

  private static final Pattern START_PLACEHOLDER = BindingCheck.PLACEHOLDER;

  /** Fills the placeholders of a text (EX-D5 point 2, EX-D8 point 4). */
  private String substitute(String text) {
    Matcher m = START_PLACEHOLDER.matcher(text);
    StringBuilder out = new StringBuilder();
    while (m.find())
      m.appendReplacement(out, Matcher.quoteReplacement(value(m.group(1))));
    m.appendTail(out);
    return out.toString();
  }

  private String value(String name) {
    if (name.equals("instanceId")) return mInstanceId;
    if (name.equals("tempDir")) {
      if (mTemp == null) throw new ProcessShimFailureException("There is no {tempDir} for the service", null, "");
      return mTemp.toString();
    }
    if (name.equals("port")) return mPorts.values().iterator().next();
    if (name.startsWith("port.")) {
      String v = mPorts.get(name.substring("port.".length()));
      if (v == null) throw new ProcessShimFailureException("The service has no port '" + name + "'", null, "");
      return v;
    }
    if (name.startsWith("found.")) {
      String v = mFound.get(name.substring("found.".length()));
      if (v == null) throw new ProcessShimFailureException("The service has no discovered value '" + name + "'", null, "");
      return v;
    }
    if (BindingCheck.isConfig(name)) {
      String v = mEffective.values().get(name.substring("config.".length()));
      if (v == null) throw new ProcessShimFailureException("The config entry '" + name.substring("config.".length())
        + "' of the service has no value", null, "");
      return v;
    }
    throw new ProcessShimFailureException("The service has the placeholder '{" + name + "}', which it cannot fill", null,
      "");
  }

  private Thread reader(InputStream in, String name) {
    Thread t = new Thread(() -> {
      try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
        String line;
        while ((line = reader.readLine()) != null) {
          synchronized (mRing) {
            mRing.addLast(line);
            while (mRing.size() > RING_LINES)
              mRing.removeFirst();
          }
          Pattern pattern = mStdoutPattern;
          if (pattern != null && pattern.matcher(line).find()) mPatternSeen = true;
        }
      }
      catch (IOException ex) {
        // the process ended or was killed; what was read is enough
      }
    }, "tengri-service-" + name);
    t.setDaemon(true);
    t.start();
    return t;
  }

  // ---- ready (EX-D8 point 2) ----

  private void waitReady() {
    if (!(mService.get("ready") instanceof Map<?, ?> ready)) return;
    long timeout = number(ready.get("timeoutSeconds"), DEFAULT_READY_TIMEOUT_SECONDS);
    long interval = number(ready.get("intervalMillis"), DEFAULT_READY_INTERVAL_MILLIS);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeout);
    Process process = mProcess;
    try {
      while (true) {
        if (!process.isAlive()) {
          joinReaders();
          throw new ProcessShimFailureException("The service process of the component '" + mComponentId + "' exited with "
            + process.exitValue() + " before it was ready", process.exitValue(), tail());
        }
        if (probe(ready)) return;
        if (System.nanoTime() - deadline >= 0) throw new ProcessShimFailureException("The service of the component '"
          + mComponentId + "' was not ready in " + timeout + " seconds", null, tail());
        process.waitFor(interval, TimeUnit.MILLISECONDS);
      }
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new ProcessShimFailureException("The start of the service of the component '" + mComponentId
        + "' was interrupted", ex);
    }
  }

  // ---- discover (EX-D21, EX-D22) ----

  static final long DEFAULT_DISCOVER_TIMEOUT_SECONDS = 10;

  /**
   * Runs the {@code discover} command after the {@code ready} check and keeps its values for {@code {found.<name>}}
   * (EX-D22 points 1, 3 and 4). A non-zero exit, a timeout or a value that is not found fails the start.
   */
  private void discover() {
    if (!(mService.get("discover") instanceof Map<?, ?> discover)) return;
    List<String> args = new ArrayList<>();
    for (Object a : (List<?>) discover.get("args"))
      args.add(substitute((String) a));
    Map<String, String> env = new LinkedHashMap<>(CommandRunner.minimalEnvironment(mEffective.inheritPath()));
    if (discover.get("env") instanceof Map<?, ?> map)
      for (Map.Entry<?, ?> e : map.entrySet())
        env.put((String) e.getKey(), substitute((String) e.getValue()));
    Path cwd = mCwd;
    if (discover.get("cwd") instanceof String text) {
      String value = substitute(text);
      try {
        cwd = Path.of(value);
      }
      catch (InvalidPathException ex) {
        throw new ProcessShimFailureException("The cwd '" + value + "' of the discover command is not a valid path", ex);
      }
      if (!cwd.isAbsolute()) throw new ProcessShimFailureException("The cwd '" + value + "' of the discover command is "
        + "not an absolute path", null, "");
      if (!Files.isDirectory(cwd)) throw new ProcessShimFailureException("The working directory '" + cwd
        + "' of the discover command is not a folder", null, "");
    }
    long timeout = number(discover.get("timeoutSeconds"), DEFAULT_DISCOVER_TIMEOUT_SECONDS);
    CommandRunner.Output out;
    try {
      out = CommandRunner.execute(mEffective.program(), args, env, cwd, null, timeout, 0, null);
    }
    catch (IOException ex) {
      throw new ProcessShimFailureException("The discover command of the service of the component '" + mComponentId
        + "' could not be launched: " + ex.getMessage(), ex);
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new ProcessShimFailureException("The start of the service of the component '" + mComponentId
        + "' was interrupted", ex);
    }
    String stdout = new String(out.stdout(), StandardCharsets.UTF_8);
    String tail = (stdout.strip() + "\n" + out.stderrTail()).strip();
    if (tail.length() > TAIL_CHARS) tail = tail.substring(tail.length() - TAIL_CHARS);
    if (out.timedOut()) throw new ProcessShimFailureException("The discover command of the service of the component '"
      + mComponentId + "' did not end in " + timeout + " seconds", null, tail);
    if (out.exitCode() != 0) throw new ProcessShimFailureException("The discover command of the service of the component '"
      + mComponentId + "' exited with " + out.exitCode(), out.exitCode(), tail);
    Map<String, String> found = new LinkedHashMap<>();
    Object json = null;
    boolean jsonRead = false;
    for (Map.Entry<?, ?> e : ((Map<?, ?>) discover.get("values")).entrySet()) {
      String name = (String) e.getKey();
      Map<?, ?> how = (Map<?, ?>) e.getValue();
      String value;
      if (how.get("match") instanceof String regex) {
        Matcher m = BindingCheck.portablePattern(regex).matcher(stdout);
        value = m.find() ? m.group(1) : null;
      }
      else {
        if (!jsonRead) {
          jsonRead = true;
          try {
            json = Json.parse(stdout.strip());
          }
          catch (IllegalArgumentException ex) {
            json = null;
          }
        }
        value = at(json, (String) how.get("path"));
      }
      if (value == null) throw new ProcessShimFailureException("The discover command of the service of the component '"
        + mComponentId + "' gave no value for '" + name + "'", null, tail);
      found.put(name, value);
    }
    mFound = Map.copyOf(found);
  }

  /** The text, number or boolean at a dotted path of a JSON value, or null (EX-D22 point 1). */
  private static String at(Object json, String path) {
    Object tree = json;
    for (String step : path.split("\\.")) {
      if (!(tree instanceof Map<?, ?> map)) return null;
      tree = map.get(step);
    }
    return tree instanceof String || tree instanceof Number || tree instanceof Boolean ? String.valueOf(tree) : null;
  }

  private static long number(Object value, long fallback) {
    return value instanceof Number n ? n.longValue() : fallback;
  }

  private boolean probe(Map<?, ?> ready)
    throws InterruptedException {
    if (ready.get("stdout") instanceof Map<?, ?>) return mPatternSeen;
    if (ready.get("tcp") instanceof Map<?, ?> tcp) {
      int port;
      try {
        port = Integer.parseInt(substitute((String) tcp.get("port")).trim());
      }
      catch (NumberFormatException ex) {
        throw new ProcessShimFailureException("The ready tcp port of the service is not a port number", null, "");
      }
      try (Socket socket = new Socket()) {
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000);
        return true;
      }
      catch (IOException ex) {
        return false;
      }
    }
    if (ready.get("http") instanceof Map<?, ?> http) {
      Set<Integer> ok = Set.of();
      List<Integer> codes = new ArrayList<>();
      if (http.get("ok") instanceof List<?> list)
        for (Object c : list)
          codes.add((Integer) c);
      else codes.add(200);
      ok = Set.copyOf(codes);
      HttpURLConnection connection = null;
      try {
        connection = (HttpURLConnection) URI.create(substitute((String) http.get("url"))).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(2000);
        connection.setReadTimeout(2000);
        return ok.contains(connection.getResponseCode());
      }
      catch (IOException | IllegalArgumentException ex) {
        return false;
      }
      finally {
        if (connection != null) connection.disconnect();
      }
    }
    Map<?, ?> health = (Map<?, ?>) ready.get("health");
    List<String> args = new ArrayList<>();
    for (Object a : (List<?>) health.get("args"))
      args.add(substitute((String) a));
    Set<Integer> ok = new java.util.HashSet<>();
    if (health.get("ok") instanceof List<?> list)
      for (Object c : list)
        ok.add((Integer) c);
    else ok.add(0);
    try {
      CommandRunner.Result result = CommandRunner.run(mEffective.program(), args, mEnv, mCwd, number(health.get(
        "timeoutSeconds"), DEFAULT_HEALTH_TIMEOUT_SECONDS));
      return !result.timedOut() && ok.contains(result.exitCode());
    }
    catch (IOException ex) {
      return false;
    }
  }

  // ---- the end of the process (EX-D8 points 3 and 5, JX-D4) ----

  /** Remembers the descendants of the process: once the process exits they cannot be found any more. */
  private void refreshTree() {
    Process p = mProcess;
    if (p != null && p.isAlive()) p.descendants().forEach(mTree::add);
  }

  private void joinReaders() {
    for (Thread t : mReaders) {
      try {
        t.join(2000);
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  /** Ends the process and every process under it at once. */
  private void killTree() {
    Process p = mProcess;
    if (p == null) return;
    refreshTree();
    mTree.forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
    try {
      p.waitFor(5, TimeUnit.SECONDS);
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private void cleanup() {
    joinReaders();
    mTree.clear();
    Path temp = mTemp;
    mTemp = null;
    if (temp != null) CommandRunner.deleteTree(temp);
  }

  /**
   * Stops the process: the {@code stop} command with the resolved program, a wait of {@code graceSeconds}, then a
   * graceful and a forced end of the whole process tree (EX-D8 point 3); with no {@code stop} it goes straight to the
   * tree. The service is left stopped, and nothing of it is left running.
   */
  void stop() {
    mStopped = true;
    Process p = mProcess;
    if (p == null) return;
    refreshTree();
    if (p.isAlive() && mService.get("stop") instanceof Map<?, ?> stop) {
      long grace = number(stop.get("graceSeconds"), DEFAULT_GRACE_SECONDS);
      try {
        List<String> args = new ArrayList<>();
        for (Object a : (List<?>) stop.get("args"))
          args.add(substitute((String) a));
        CommandRunner.run(mEffective.program(), args, mEnv, mCwd, grace);
        p.waitFor(grace, TimeUnit.SECONDS);
      }
      catch (IOException | RuntimeException ex) {
        // the stop command could not run; the process tree is ended anyway
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
    refreshTree();
    for (ProcessHandle h : mTree)
      h.destroy();
    p.destroy();
    try {
      p.waitFor(2, TimeUnit.SECONDS);
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
    killTree();
    cleanup();
  }
}
