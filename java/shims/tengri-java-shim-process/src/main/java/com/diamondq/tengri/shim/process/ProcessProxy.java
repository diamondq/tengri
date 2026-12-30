package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.AnyCallCheck;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Optional;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.lang.reflect.Proxy;
import com.diamondq.tengri.TengriProxy;
import java.util.regex.Matcher;

/**
 * The proxy that {@code resolve} returns for a contract (JX-D3 point 2): a call of a method runs one process by
 * the binding of the method, with its arguments (EX-D5), environment, working directory, stdin and result (EX-D6). The
 * parameters are named by their Java names, so the contract is compiled with {@code -parameters} (as in JP-D8).
 */
final class ProcessProxy
  implements InvocationHandler {

  private static final Logger LOG = Logger.getLogger(ProcessProxy.class.getName());

  /** How long the {@code timeoutStop} command may run, in seconds. */
  private static final long STOP_SECONDS = 10;

  private final String mComponentId;

  private final Class<?> mInterface;

  /** Whether a method of the contract has an any, so that a call is checked (JH-D35 point 2). */
  private final boolean mChecksAny;

  private final Map<?, ?> mMethods;

  /** The {@code report} entry of the binding (EX-D15), or null when there is none. */
  private final Map<?, ?> mReport;

  private final String mInstanceId;

  private final Supplier<ProcessShim.Effective> mState;

  /** The handle of a child, which {@code {handle}} stands for in its commands (EX-D11), or null for a component. */
  private final String mHandle;

  /** The {@code release} command of a child (EX-D11 point 3), or null. */
  private final Map<?, ?> mRelease;

  private final AtomicBoolean mReleased = new AtomicBoolean();

  /**
   * @param componentId the component id
   * @param iface the Java interface of the component
   * @param binding the {@code binding} map of the component file
   * @param instanceId the instance id, for {@code {instanceId}}
   * @param state gives the effective config of the instance at the time of a call, and raises
   *   {@link ProcessShimFailureException} when the instance is stopped
   */
  ProcessProxy(String componentId, Class<?> iface, Map<?, ?> binding, String instanceId,
    Supplier<ProcessShim.Effective> state) {
    this(componentId, iface, binding, instanceId, state, null, null);
  }

  private ProcessProxy(String componentId, Class<?> iface, Map<?, ?> binding, String instanceId,
    Supplier<ProcessShim.Effective> state, String handle, Map<?, ?> release) {
    mHandle = handle;
    mRelease = release;
    mComponentId = componentId;
    mInterface = iface;
    mChecksAny = AnyCallCheck.hasAny(iface);
    mMethods = binding.get("methods") instanceof Map<?, ?> m ? m : Map.of();
    mReport = binding.get("report") instanceof Map<?, ?> r ? r : null;
    mInstanceId = instanceId;
    mState = state;
  }

  /**
   * @param binding a {@code binding} map, the nested binding of a child, or the binding of a service
   * @return whether the binding has a {@code report} entry (EX-D15), so that its proxy implements
   *   {@link TengriCapabilityReporter}
   */
  static boolean hasReport(Map<?, ?> binding) {
    // EX-D16: a report beside a service is ignored, so a service binding never has one
    return binding.get("report") instanceof Map<?, ?> && !(binding.get("service") instanceof Map<?, ?>);
  }

  /**
   * Makes the proxy of a binding. It implements {@link TengriCapabilityReporter} when the binding has a {@code report}
   * (EX-D15 point 1), which is how the shim asks for the reported values (EO-D33).
   */
  static Object newProxy(Class<?> iface, Map<?, ?> binding, InvocationHandler handler, boolean closeable) {
    List<Class<?>> contracts = new ArrayList<>();
    contracts.add(iface);
    if (closeable && !AutoCloseable.class.isAssignableFrom(iface)) contracts.add(AutoCloseable.class);
    if (hasReport(binding)) contracts.add(TengriCapabilityReporter.class);
    return Proxy.newProxyInstance(iface.getClassLoader(), contracts.toArray(new Class<?>[0]), handler);
  }

  /**
   * Runs the {@code release} command of a child (EX-D11 point 3), once. A failure is logged, because the child is gone
   * for the caller in any case. A component, which has no handle, and a binding with no {@code release} run nothing.
   */
  private void release() {
    if (mHandle == null || !mReleased.compareAndSet(false, true) || mRelease == null) return;
    Path temp = null;
    try {
      ProcessShim.Effective state = mState.get();
      Map<String, Object> params = new HashMap<>();
      params.put("handle", mHandle);
      boolean ownCwd = mRelease.get("cwd") instanceof String;
      if ((!ownCwd && state.workDir() == null) || mentions(mRelease, "{tempDir}")) temp = tempDir();
      Scope scope = new Scope("release", params, state.values(), temp, UUID.randomUUID().toString(), mInstanceId);
      Path cwd = cwd(mRelease, state, temp, scope);
      scope.mCwd = cwd;
      List<String> argv = args(mRelease, scope);
      Map<String, String> env = env(mRelease, state, scope);
      byte[] stdin = stdin("release", mRelease.get("stdin"), scope);
      long timeout = number(mRelease.get("timeoutSeconds"));
      CommandRunner.Output out = CommandRunner.execute(state.program(), argv, env, cwd, stdin, timeout > 0 ? timeout
        : STOP_SECONDS, number(mRelease.get("maxOutputBytes")), null);
      if (out.timedOut() || out.limitPassed() || !okCodes(mRelease.get("exitCodes")).contains(out.exitCode())) LOG.log(
        Level.WARNING, "The release of the handle of {0} failed with the exit code {1}: {2}", new Object[] {mComponentId,
          out.exitCode(), out.stderrTail()});
    }
    catch (IOException | RuntimeException ex) {
      LOG.log(Level.WARNING, "The handle of " + mComponentId + " was not released: " + ex);
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      LOG.log(Level.WARNING, "The release of the handle of " + mComponentId + " was interrupted");
    }
    finally {
      if (temp != null) CommandRunner.deleteTree(temp);
    }
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args)
    throws Throwable {
    if (method.getDeclaringClass() == Object.class) {
      return switch (method.getName()) {
        case "toString" -> "ProcessComponent[" + mComponentId + ", " + mInterface.getSimpleName() + "]";
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> proxy == args[0];
        default -> throw new UnsupportedOperationException(method.getName());
      };
    }
    if (mHandle != null && method.getDeclaringClass() == AutoCloseable.class && method.getName().equals("close")) {
      release();
      return null;
    }
    // EX-D15: the report entry is a command in the form of a method, with the parameter described
    boolean reporting = method.getDeclaringClass() == TengriCapabilityReporter.class;
    Map<?, ?> binding;
    Map<String, Object> params;
    Type resultType;
    String callName;
    if (reporting) {
      if (mReport == null) throw new TengriException("The binding of the component '" + mComponentId
        + "' has no report");
      binding = mReport;
      callName = "report";
      if (args == null || args[0] == null) throw new TengriException("The report of the component '" + mComponentId
        + "' has no described values");
      params = new HashMap<>();
      params.put("described", args[0]);
      resultType = args[0].getClass();
    }
    else {
      String schemaName = BindingCheck.schemaName(method);
      if (!(mMethods.get(schemaName) instanceof Map<?, ?> found)) throw new TengriException(
        "The binding of the component '" + mComponentId + "' has no method '" + schemaName + "'");
      binding = found;
      callName = method.getName();
      // JH-D35 point 2: the tag of an any is checked before the envelope is written, as a direct call is
      if (mChecksAny) AnyCallCheck.arguments(method, args);
      params = parameters(method, args);
      resultType = method.getGenericReturnType();
    }
    // EX-D11: {handle} is the handle of the child in its commands
    if (mHandle != null) params.put("handle", mHandle);
    ProcessShim.Effective state = mState.get();
    Path temp = null;
    try {
      boolean ownCwd = binding.get("cwd") instanceof String;
      if ((!ownCwd && state.workDir() == null) || mentions(binding, "{tempDir}")) temp = tempDir();
      Scope scope = new Scope(callName, params, state.values(), temp, UUID.randomUUID().toString(), mInstanceId);
      Path cwd = cwd(binding, state, temp, scope);
      scope.mCwd = cwd;
      List<String> argv = args(binding, scope);
      Map<String, String> env = env(binding, state, scope);
      byte[] stdin = stdin(callName, binding.get("stdin"), scope);
      long timeout = number(binding.get("timeoutSeconds"));
      long limit = number(binding.get("maxOutputBytes"));
      Runnable beforeKill = null;
      if (binding.get("timeoutStop") instanceof List<?> stop) {
        List<String> stopArgs = new ArrayList<>();
        for (Object a : stop)
          stopArgs.add(scope.substitute((String) a));
        beforeKill = () -> stop(state, stopArgs, env, cwd);
      }
      CommandRunner.Output out;
      try {
        out = CommandRunner.execute(state.program(), argv, env, cwd, stdin, timeout, limit, beforeKill);
      }
      catch (IOException ex) {
        throw new ProcessShimFailureException("The program of '" + callName + "' could not be launched: " + ex
          .getMessage(), ex);
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new ProcessShimFailureException("The call of '" + callName + "' was interrupted", ex);
      }
      if (out.timedOut()) throw new ProcessShimFailureException("The call of '" + callName
        + "' did not end in " + timeout + " seconds, and its process tree was killed", null, out.stderrTail());
      if (out.limitPassed()) throw new ProcessShimFailureException("The call of '" + callName
        + "' passed maxOutputBytes of " + limit + ", and its process tree was killed", null, out.stderrTail());
      Set<Integer> ok = okCodes(binding.get("exitCodes"));
      Map<?, ?> exitCodes = binding.get("exitCodes") instanceof Map<?, ?> m ? m : Map.of();
      Map<?, ?> stderr = binding.get("stderr") instanceof Map<?, ?> m ? m : Map.of();
      String policy = stderr.get("policy") instanceof String s ? s : "ignore";
      if (!ok.contains(out.exitCode())) {
        // EX-D7 point 3: a pattern is checked after a failure, and it wins over errors
        String name = null;
        String path = null;
        if (policy.equals("patterns") && stderr.get("patterns") instanceof List<?> patterns) {
          for (Object p : patterns) {
            Map<?, ?> entry = (Map<?, ?>) p;
            if (BindingCheck.portablePattern((String) entry.get("match")).matcher(out.stderr()).find()) {
              name = (String) entry.get("error");
              path = entry.get("message") instanceof String m ? m : null;
              break;
            }
          }
        }
        if (name == null && exitCodes.get("errors") instanceof Map<?, ?> errors) {
          Object mapped = errors.get(out.exitCode());
          if (mapped instanceof Map<?, ?> object) {
            name = String.valueOf(object.get("error"));
            path = object.get("message") instanceof String m ? m : null;
          }
          else if (mapped != null) name = String.valueOf(mapped);
        }
        if (name != null) throw declared(method, name, path, out);
        throw new ProcessShimFailureException("The program of '" + callName + "' exited with " + out
          .exitCode(), out.exitCode(), out.stderrTail());
      }
      if (!out.stderr().isEmpty()) {
        if (policy.equals("error-if-nonempty")) throw declared(method, (String) stderr.get("error"), stderr
          .get("message") instanceof String m ? m : null, out);
        if (policy.equals("ignore")) LOG.log(Level.FINE, "The program of ''{0}'' ended well and wrote to stderr: {1}",
          new Object[] {callName, out.stderrTail()});
      }
      Object answer = result(method, resultType, binding.get("result"), out, scope, cwd, temp);
      // JH-D35 point 2: the envelope was checked against its tags as it was read; a missing any is left to check here
      if (mChecksAny && !reporting) AnyCallCheck.resultRead(method, answer);
      return answer;
    }
    finally {
      if (temp != null) CommandRunner.deleteTree(temp);
    }
  }

  /**
   * Makes the declared error of an exit code, a pattern or an {@code error-if-nonempty} (JX-D7): the generated class
   * {@code <package of the contract><name>Exception}, made by the constructor whose last parameters
   * are a message and a cause (JX-D10): the fields from JSON on stderr (null or zero otherwise), stderr or the text at
   * the {@code message} path as the message, and a {@link ProcessShimFailureException} with the exit code and stderr as
   * its cause.
   *
   * @return the exception to throw: the generated one, or a {@link ProcessShimFailureException} when it cannot be made
   */
  private Throwable declared(Method method, String name, String messagePath, CommandRunner.Output out) {
    ProcessShimFailureException cause = new ProcessShimFailureException(out.exitCode(), out.stderr());
    String className = errorClassName(method, name);
    try {
      Class<?> c = Class.forName(className, true, mInterface.getClassLoader());
      if (!Throwable.class.isAssignableFrom(c)) throw new IllegalArgumentException(className + " is not an exception");
      boolean allowed = RuntimeException.class.isAssignableFrom(c) || Error.class.isAssignableFrom(c);
      for (Class<?> t : method.getExceptionTypes())
        if (t.isAssignableFrom(c)) allowed = true;
      if (!allowed) throw new IllegalArgumentException("the method '" + method.getName() + "' does not declare "
        + className);
      // the constructor whose last parameter is a Throwable (JH-D28 point 6): the fields, a message, the cause
      Constructor<?> constructor = null;
      for (Constructor<?> candidate : c.getConstructors()) {
        int n = candidate.getParameterCount();
        if (n >= 2 && candidate.getParameterTypes()[n - 1] == Throwable.class && candidate
          .getParameterTypes()[n - 2] == String.class) constructor = candidate;
      }
      if (constructor == null) throw new IllegalArgumentException(className + " has no public constructor with a "
        + "message and a cause");
      Parameter[] parameters = constructor.getParameters();
      Object json = null;
      try {
        json = Json.parse(out.stderr());
      }
      catch (RuntimeException ex) {
        // stderr is not JSON: the fields are null or zero
      }
      Object[] values = new Object[parameters.length];
      int fields = parameters.length - 2;
      for (int i = 0; i < fields; i++) {
        if (!parameters[i].isNamePresent()) throw new IllegalArgumentException(className + " was not compiled with "
          + "-parameters");
        Object field = json instanceof Map<?, ?> map ? map.get(parameters[i].getName()) : null;
        try {
          values[i] = Values.fromJson(field, constructor.getGenericParameterTypes()[i], mInterface);
        }
        catch (IllegalArgumentException ex) {
          values[i] = Values.fromJson(null, constructor.getParameterTypes()[i]);
        }
      }
      // the message of EX-D10 point 2: stderr, or the text at the path; null (the declared message) when the path does
      // not lead to text
      values[fields] = messagePath == null ? out.stderr() : textAt(json, messagePath);
      values[fields + 1] = cause;
      return (Throwable) constructor.newInstance(values);
    }
    catch (InvocationTargetException ex) {
      return new ProcessShimFailureException("The error '" + name + "' cannot be made: " + ex.getCause(), out
        .exitCode(), out.stderrTail());
    }
    catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
      return new ProcessShimFailureException("The error '" + name + "' cannot be made: " + ex, out.exitCode(), out
        .stderrTail());
    }
  }

  /**
   * The name of the class of an error named in {@code exitCodes.errors} or in a {@code stderr} pattern, resolved against
   * the contract and not against the file (EX-D18, JH-D45 point 4). The name is bare ({@code NotFound}) or
   * {@code Contract.Name}. The generated method lists the class of every error that it lists, each in the package of the
   * contract that declares it, so the class is found among the exception types of the method by its simple name
   * {@code <Name>Exception} (a qualified name also by the last segment of the package, which is the contract name in
   * lower case). A member of the family of a listed error (ES-D16) is not listed, and is looked for in the package of
   * each listed error and of the contract.
   *
   * @return the class name; with no match, the name in the package of the contract, which then cannot be loaded
   */
  private String errorClassName(Method method, String name) {
    int dot = name.lastIndexOf('.');
    String contract = dot < 0 ? null : name.substring(0, dot).toLowerCase(java.util.Locale.ROOT);
    String simple = (dot < 0 ? name : name.substring(dot + 1)) + "Exception";
    List<String> packages = new ArrayList<>();
    for (Class<?> t : method.getExceptionTypes()) {
      if (!matchesContract(t.getPackageName(), contract)) continue;
      if (t.getSimpleName().equals(simple)) return t.getName();
      packages.add(t.getPackageName());
    }
    if (contract == null || matchesContract(mInterface.getPackageName(), contract))
      packages.add(mInterface.getPackageName());
    for (String p : packages) {
      try {
        Class.forName(p + "." + simple, false, mInterface.getClassLoader());
        return p + "." + simple;
      }
      catch (ClassNotFoundException | LinkageError ex) {
        // not in this package
      }
    }
    return mInterface.getPackageName() + "." + simple;
  }

  private static boolean matchesContract(String packageName, String contractLower) {
    return contractLower == null || packageName.equals(contractLower) || packageName.endsWith("." + contractLower);
  }

  /** The text at a dotted path of a JSON value, or null when the path does not lead to text (EX-D10 point 2). */
  private static String textAt(Object json, String path) {
    Object tree = json;
    for (String step : path.split("\\.")) {
      if (!(tree instanceof Map<?, ?> map)) return null;
      tree = map.get(step);
    }
    return tree instanceof String s ? s : null;
  }

  // ---- the parameters and the placeholders ----

  /**
   * The parameters by their Java names (JP-D8 point 1). A parameter whose type holds an {@code any} is already the JSON
   * with its envelopes (JX-D9 point 3), and an {@code Optional} is its value, or null when it is empty (JX-D9 point 1).
   */
  private Map<String, Object> parameters(Method method, Object[] args) {
    Map<String, Object> values = new HashMap<>();
    Parameter[] parameters = method.getParameters();
    for (int i = 0; i < parameters.length; i++) {
      if (!parameters[i].isNamePresent()) throw new TengriInvalidCallException("The contract "
        + method.getDeclaringClass().getName() + " was not compiled with -parameters, so the parameter " + i
        + " of the method '" + method.getName() + "' has no name");
      Object value = args == null ? null : args[i];
      Type type = method.getGenericParameterTypes()[i];
      if (value != null && Values.holdsAny(type)) value = Values.toJson(value, type, mInterface, parameters[i]
        .getName());
      if (value instanceof Optional<?> o) value = o.orElse(null);
      values.put(parameters[i].getName(), value);
    }
    return values;
  }

  /** The values that a call fills a placeholder with (EX-D5 point 2). */
  private static final class Scope {

    private final String mMethod;

    private final Map<String, Object> mParams;

    private final Map<String, String> mConfig;

    private final Path mTemp;

    private final String mCallId;

    private final String mInstanceId;

    /** The working directory, once it is known; a file reference parameter that is relative resolves against it. */
    Path mCwd;

    Scope(String method, Map<String, Object> params, Map<String, String> config, Path temp, String callId,
      String instanceId) {
      mMethod = method;
      mParams = params;
      mConfig = config;
      mTemp = temp;
      mCallId = callId;
      mInstanceId = instanceId;
    }

    /** Whether a parameter is present: not null (EX-D5 point 1), and for a flag, true. */
    boolean present(String name) {
      if (!mParams.containsKey(name)) throw new TengriException("The binding of the method '" + mMethod
        + "' names '" + name + "', which is no parameter");
      Object v = mParams.get(name);
      return v != null && !Boolean.FALSE.equals(v);
    }

    Object param(String name) {
      if (!mParams.containsKey(name)) throw new TengriException("The binding of the method '" + mMethod
        + "' has the placeholder '{" + name + "}', which is no parameter");
      return mParams.get(name);
    }

    /** Whether a text names a parameter that is absent. */
    boolean hasAbsent(String text) {
      Matcher m = BindingCheck.PLACEHOLDER.matcher(text);
      while (m.find()) {
        String name = m.group(1);
        if (BindingCheck.isConfig(name) || BindingCheck.isAllocated(name)) continue;
        if (param(name) == null) return true;
      }
      return false;
    }

    /** Fills the placeholders of a text; it never splits the text (EX-D5 point 2). */
    String substitute(String text) {
      Matcher m = BindingCheck.PLACEHOLDER.matcher(text);
      StringBuilder out = new StringBuilder();
      while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(value(m.group(1))));
      m.appendTail(out);
      return out.toString();
    }

    private String value(String name) {
      if (name.equals("callId")) return mCallId;
      if (name.equals("instanceId")) return mInstanceId;
      if (name.equals("tempDir")) {
        if (mTemp == null) throw new TengriException("There is no {tempDir} in this call");
        return mTemp.toString();
      }
      if (BindingCheck.isConfig(name)) {
        String key = name.substring("config.".length());
        String v = mConfig.get(key);
        if (v == null) throw new ProcessShimFailureException("The config entry '" + key + "' of the binding of '"
          + mMethod + "' has no value", null, "");
        return v;
      }
      Object v = param(name);
      if (v == null) throw new TengriInvalidCallException("The parameter '" + name + "' of the method '" + mMethod
        + "' is absent, but the binding uses it outside a group");
      if (v instanceof Path p) return mCwd == null ? p.toString() : mCwd.resolve(p).toString();
      return Values.text(v, name);
    }
  }

  static boolean mentions(Object node, String needle) {
    if (node instanceof String s) return s.contains(needle);
    if (node instanceof Map<?, ?> map) {
      for (Object v : map.values())
        if (mentions(v, needle)) return true;
    }
    else if (node instanceof List<?> list) {
      for (Object v : list)
        if (mentions(v, needle)) return true;
    }
    return false;
  }

  private static long number(Object value) {
    return value instanceof Number n ? n.longValue() : 0;
  }

  // ---- the working directory (EX-D2 point 3), the arguments and the environment (EX-D5) ----

  private static Path tempDir() {
    try {
      return Files.createTempDirectory("tengri-call-").toRealPath();
    }
    catch (IOException ex) {
      throw new ProcessShimFailureException("A temporary directory for the call could not be made: " + ex.getMessage(),
        ex);
    }
  }

  /**
   * The working directory: the {@code cwd} of the method, else the {@code workDir} of the instance, else the fresh
   * temporary directory of the call. The host's working directory is never used (EX-D2 point 3).
   */
  private static Path cwd(Map<?, ?> binding, ProcessShim.Effective state, Path temp, Scope scope) {
    Path cwd;
    if (binding.get("cwd") instanceof String text) {
      String value = scope.substitute(text);
      try {
        cwd = Path.of(value);
      }
      catch (InvalidPathException ex) {
        throw new ProcessShimFailureException("The cwd '" + value + "' is not a valid path", ex);
      }
      if (!cwd.isAbsolute()) throw new ProcessShimFailureException("The cwd '" + value + "' is not an absolute path",
        null, "");
    }
    else if (state.workDir() != null) cwd = state.workDir();
    else cwd = temp;
    if (!Files.isDirectory(cwd)) throw new ProcessShimFailureException("The working directory '" + cwd
      + "' is not a folder", null, "");
    return cwd;
  }

  private static List<String> args(Map<?, ?> binding, Scope scope) {
    List<String> out = new ArrayList<>();
    if (!(binding.get("args") instanceof List<?> items)) return out;
    for (Object item : items) {
      if (item instanceof String text) out.add(scope.substitute(text));
      else if (item instanceof Map<?, ?> group) {
        boolean when = group.containsKey("when");
        String name = String.valueOf(group.get(when ? "when" : "unless")).trim();
        if (scope.present(name) != when) continue;
        for (Object a : (List<?>) group.get("args"))
          out.add(scope.substitute((String) a));
      }
    }
    return out;
  }

  /** The minimal environment (EX-D2 point 2) and the entries of {@code env}; an entry of an absent parameter is left out. */
  private static Map<String, String> env(Map<?, ?> binding, ProcessShim.Effective state, Scope scope) {
    Map<String, String> env = new LinkedHashMap<>(CommandRunner.minimalEnvironment(state.inheritPath()));
    if (binding.get("env") instanceof Map<?, ?> map) {
      for (Map.Entry<?, ?> e : map.entrySet()) {
        String value = (String) e.getValue();
        if (scope.hasAbsent(value)) continue;
        env.put((String) e.getKey(), scope.substitute(value));
      }
    }
    return env;
  }

  private static void stop(ProcessShim.Effective state, List<String> args, Map<String, String> env, Path cwd) {
    try {
      CommandRunner.run(state.program(), args, env, cwd, STOP_SECONDS);
    }
    catch (IOException ex) {
      // the stop command could not run; the process tree is killed anyway
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private static Set<Integer> okCodes(Object exitCodes) {
    Set<Integer> ok = new LinkedHashSet<>();
    if (exitCodes instanceof Map<?, ?> m && m.get("ok") instanceof List<?> list) {
      for (Object c : list)
        ok.add((Integer) c);
    }
    else ok.add(0);
    return ok;
  }

  // ---- stdin (EX-D6 point 1) ----

  private static byte[] stdin(String name, Object stdin, Scope scope) {
    if (!(stdin instanceof Map<?, ?> map)) return null;
    String encoding = map.get("encoding") == null ? "none" : (String) map.get("encoding");
    switch (encoding) {
      case "bytes" -> {
        Object v = scope.param(((String) map.get("param")).trim());
        if (v == null) return new byte[0];
        if (!(v instanceof byte[] b)) throw new TengriInvalidCallException("The stdin of '" + name
          + "' is bytes, but the parameter is a " + v.getClass().getSimpleName());
        return b;
      }
      case "text" -> {
        Object v = scope.param(((String) map.get("param")).trim());
        if (v == null) return new byte[0];
        if (!(v instanceof String s)) throw new TengriInvalidCallException("The stdin of '" + name
          + "' is text, but the parameter is a " + v.getClass().getSimpleName());
        return s.getBytes(StandardCharsets.UTF_8);
      }
      case "json" -> {
        Object tree;
        if (map.get("param") instanceof String pName) tree = Values.toJson(scope.param(pName.trim()), pName.trim());
        else tree = jsonValue(map.get("fields"), scope);
        return Json.write(tree).getBytes(StandardCharsets.UTF_8);
      }
      default -> {
        return null;
      }
    }
  }

  /**
   * A JSON value of the {@code fields} of a stdin (EX-D6 point 1, EH-D3 point 3): a text that is exactly one placeholder
   * of a parameter keeps the type of the parameter, and its field is left out when the parameter is absent; any other
   * text is a text with its placeholders filled.
   */
  private static Object jsonValue(Object node, Scope scope) {
    if (node instanceof Map<?, ?> map) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : map.entrySet()) {
        if (wholeParameter(e.getValue()) != null && scope.param(wholeParameter(e.getValue())) == null) continue;
        out.put(String.valueOf(e.getKey()), jsonValue(e.getValue(), scope));
      }
      return out;
    }
    if (node instanceof List<?> list) {
      List<Object> out = new ArrayList<>();
      for (Object item : list)
        out.add(jsonValue(item, scope));
      return out;
    }
    if (node instanceof String text) {
      String name = wholeParameter(text);
      if (name != null) return Values.toJson(scope.param(name), name);
      return scope.substitute(text);
    }
    return node;
  }

  /** The parameter that a text is exactly one placeholder of, or null. */
  private static String wholeParameter(Object value) {
    if (!(value instanceof String text)) return null;
    Matcher m = BindingCheck.PLACEHOLDER.matcher(text);
    if (!m.matches()) return null;
    String name = m.group(1);
    return BindingCheck.isConfig(name) || BindingCheck.isAllocated(name) ? null : name;
  }

  // ---- the result (EX-D6 points 2 and 3) ----

  private Object result(Method method, Type type, Object resultBinding, CommandRunner.Output out, Scope scope, Path cwd, Path temp) {
    String encoding = "none";
    if (resultBinding instanceof Map<?, ?> r) encoding = (String) r.get("encoding");
    if (encoding.equals("none")) {
      // an Optional result with nothing to give is empty (JX-D9 point 1)
      if (method.getReturnType() == Optional.class) return Optional.empty();
      if (method.getReturnType().isPrimitive() && method.getReturnType() != void.class) throw new TengriException(
        "The method '" + method.getName() + "' returns " + method.getReturnType().getName() + " but its result is none");
      return null;
    }
    Map<?, ?> r = (Map<?, ?>) resultBinding;
    if (encoding.equals("handle")) return handle(method, r, out);
    if (method.getReturnType() == void.class) return null;
    if (!encoding.equals("file")) return convert(method, type, encoding, out.stdout(), (String) r.get("path"), out);
    Path file = fileOf(method, scope.substitute((String) r.get("path")), cwd, temp, out);
    byte[] data;
    try {
      data = Files.readAllBytes(file);
    }
    catch (IOException ex) {
      throw new ProcessShimFailureException("The file '" + file + "' of the result of '" + method.getName()
        + "' could not be read: " + ex.getMessage(), null, out.stderrTail());
    }
    return convert(method, type, (String) r.get("as"), data, null, out);
  }

  /**
   * Reads the handle of a method whose result is a component (EX-D11 points 1 and 2) and makes the child that its commands
   * run for. The proxy of the contract that wraps the instance (JH-D31) makes it an instance (EO-D25).
   */
  private Object handle(Method method, Map<?, ?> resultBinding, CommandRunner.Output out) {
    String name = BindingCheck.schemaName(method);
    if (!TengriProxy.isMarked(mInterface)) throw new TengriException("The method '" + name + "' returns a handle, but "
      + mInterface.getName() + " is not marked with @ReturnsInstance");
    boolean optional = method.getReturnType() == Optional.class;
    Type type = method.getGenericReturnType();
    if (optional && type instanceof ParameterizedType p) type = p.getActualTypeArguments()[0];
    if (type != mInterface) throw mismatch(method, "handle");
    Object nested = resultBinding.get("methods");
    if (nested != null && !(nested instanceof Map<?, ?>)) throw new TengriException("The nested methods of the method '"
      + name + "' are not a map");
    Object release = resultBinding.get("release");
    if (release != null && !(release instanceof Map<?, ?>)) throw new TengriException("The release of the method '"
      + name + "' is not a map");
    String handle;
    if (resultBinding.get("path") instanceof String path) {
      Object tree;
      try {
        tree = Json.parse(new String(out.stdout(), StandardCharsets.UTF_8));
        for (String step : path.split("\\.")) {
          if (tree == null) break;
          if (!(tree instanceof Map<?, ?> map)) throw new IllegalArgumentException("the JSON has no '" + path + "'");
          tree = map.get(step);
        }
      }
      catch (IllegalArgumentException ex) {
        throw new ProcessShimFailureException("The output of '" + name + "' has no handle: " + ex.getMessage(), null, out
          .stderrTail());
      }
      if (tree instanceof String s) handle = s;
      else if (tree instanceof Long || tree instanceof Boolean) handle = tree.toString();
      else if (tree instanceof Double d) handle = d == Math.rint(d) && !Double.isInfinite(d) ? Long.toString(d
        .longValue()) : d.toString();
      else handle = null;
    }
    else handle = new String(out.stdout(), StandardCharsets.UTF_8).trim();
    if (handle == null || handle.isBlank()) {
      if (optional) return Optional.empty();
      throw new ProcessShimFailureException("The output of '" + name + "' gives no handle", null, out.stderrTail());
    }
    // EX-D15 point 3: the nested binding may have its own report, beside the nested methods and the release
    Map<String, Object> nestedBinding = new LinkedHashMap<>();
    nestedBinding.put("methods", nested == null ? Map.of() : nested);
    if (resultBinding.get("report") != null) nestedBinding.put("report", resultBinding.get("report"));
    ProcessProxy child = new ProcessProxy(mComponentId + "/" + name, mInterface, nestedBinding, mInstanceId, mState,
      handle, (Map<?, ?>) release);
    Object object = newProxy(mInterface, nestedBinding, child, true);
    return optional ? Optional.of(object) : object;
  }

  /**
   * The file that a {@code file} result names (EX-D6 point 3): a relative path resolves against the working directory,
   * and the file must be inside {@code {tempDir}} or the working directory, by its path and by its real path.
   */
  private static Path fileOf(Method method, String text, Path cwd, Path temp, CommandRunner.Output out) {
    Path lexical;
    try {
      Path p = Path.of(text);
      lexical = (p.isAbsolute() ? p : cwd.resolve(p)).normalize();
    }
    catch (InvalidPathException ex) {
      throw new ProcessShimFailureException("The path '" + text + "' of the file result of '" + method.getName()
        + "' is not a valid path", ex);
    }
    List<Path> roots = new ArrayList<>();
    roots.add(cwd.normalize());
    if (temp != null) roots.add(temp.normalize());
    if (!inside(lexical, roots)) throw new ProcessShimFailureException("The file '" + lexical + "' of the result of '"
      + method.getName() + "' is outside {tempDir} and the working directory", null, out.stderrTail());
    if (!Files.isRegularFile(lexical)) throw new ProcessShimFailureException("The program did not write the file '"
      + lexical + "' of the result of '" + method.getName() + "'", null, out.stderrTail());
    try {
      Path real = lexical.toRealPath();
      List<Path> realRoots = new ArrayList<>();
      for (Path root : roots)
        realRoots.add(root.toRealPath());
      if (!inside(real, realRoots)) throw new ProcessShimFailureException("The file '" + lexical + "' of the result of '"
        + method.getName() + "' leads out of {tempDir} and the working directory through a link", null, out
          .stderrTail());
      return real;
    }
    catch (IOException ex) {
      throw new ProcessShimFailureException("The file '" + lexical + "' of the result of '" + method.getName()
        + "' could not be checked: " + ex.getMessage(), null, out.stderrTail());
    }
  }

  private static boolean inside(Path path, List<Path> roots) {
    for (Path root : roots)
      if (path.startsWith(root)) return true;
    return false;
  }

  private Object convert(Method method, Type type, String encoding, byte[] data, String path, CommandRunner.Output out) {
    Class<?> returnType = method.getReturnType();
    // an Optional<T> result holds the T that the encoding gives (JX-D9 point 1)
    boolean optional = returnType == Optional.class;
    if (optional && method.getGenericReturnType() instanceof ParameterizedType p && p
      .getActualTypeArguments()[0] instanceof Class<?> inner) returnType = inner;
    switch (encoding) {
      case "text" -> {
        if (returnType != String.class) throw mismatch(method, "text");
        String text = new String(data, StandardCharsets.UTF_8);
        return optional ? Optional.of(text) : text;
      }
      case "bytes" -> {
        if (returnType != byte[].class) throw mismatch(method, "bytes");
        return optional ? Optional.of(data) : data;
      }
      case "json" -> {
        try {
          Object tree = Json.parse(new String(data, StandardCharsets.UTF_8));
          if (path != null) {
            for (String step : path.split("\\.")) {
              if (!(tree instanceof Map<?, ?> map)) throw new IllegalArgumentException("the JSON has no '" + path + "'");
              tree = map.get(step);
            }
          }
          return Values.fromJson(tree, type, mInterface);
        }
        catch (IllegalArgumentException ex) {
          throw new ProcessShimFailureException("The output of '" + method.getName() + "' does not fit " + type
            .getTypeName() + ": " + ex.getMessage(), null, out.stderrTail());
        }
      }
      default -> throw new TengriException("The result of the method '" + method.getName() + "' has the encoding '"
        + encoding + "', which is not supported");
    }
  }

  private static TengriException mismatch(Method method, String encoding) {
    return new TengriException("The method '" + method.getName() + "' returns " + method.getGenericReturnType()
      .getTypeName() + ", which a result of " + encoding + " does not fit");
  }
}
