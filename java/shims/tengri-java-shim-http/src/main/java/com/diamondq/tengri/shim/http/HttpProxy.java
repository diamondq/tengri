package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.AnyCallCheck;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.ContractMethod;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.AuthenticationFailedException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The proxy that {@code resolve} returns for a contract (JP-D4 point 2): a call of a method is the request that
 * the binding describes for it (EH-D3), and the response is the result or the error (EH-D4, JP-D8, JP-D9, JP-D10).
 */
final class HttpProxy
  implements InvocationHandler {

  private static final Logger LOG = Logger.getLogger(HttpProxy.class.getName());

  private final String mComponentId;

  private final Class<?> mInterface;

  private final Map<?, ?> mMethods;

  /** The {@code report} entry of the binding (EH-D10), or null when there is none. */
  private final Map<?, ?> mReport;

  private final Supplier<HttpTransport> mTransport;

  /** The handle of a child, which {@code {handle}} stands for in its requests (EH-D8), or null for a component. */
  private final String mHandle;

  /** The {@code release} of the nested binding of a child (EH-D8 point 3), or null. */
  private final Map<?, ?> mRelease;

  /** The transport that issued the handle of a child, to which its {@code release} goes (EO-D28), or null. */
  private final HttpTransport mIssuer;

  /** Whether a method of the contract has an any, so that a call is checked (JH-D35 point 2). */
  private final boolean mChecksAny;

  private final AtomicBoolean mReleased = new AtomicBoolean();

  /**
   * @param componentId the component id
   * @param iface the Java interface of the component
   * @param binding the {@code binding} map of the component file
   * @param transport gives the transport of the instance at the time of a call, and raises
   *   {@link HttpShimUnavailableException} when the instance is stopped
   */
  HttpProxy(String componentId, Class<?> iface, Map<?, ?> binding, Supplier<HttpTransport> transport) {
    this(componentId, iface, binding, transport, null, null, null);
  }

  private HttpProxy(String componentId, Class<?> iface, Map<?, ?> binding, Supplier<HttpTransport> transport, String handle,
    Map<?, ?> release, HttpTransport issuer) {
    mIssuer = issuer;
    mComponentId = componentId;
    mInterface = iface;
    mChecksAny = AnyCallCheck.hasAny(iface);
    mMethods = binding.get("methods") instanceof Map<?, ?> m ? m : Map.of();
    mReport = binding.get("report") instanceof Map<?, ?> r ? r : null;
    mTransport = transport;
    mHandle = handle;
    mRelease = release;
  }

  /**
   * @param binding a {@code binding} map, or the nested binding of a child
   * @return whether the binding has a {@code report} entry (EH-D10), so that its proxy implements
   *   {@link TengriCapabilityReporter}
   */
  static boolean hasReport(Map<?, ?> binding) {
    return binding.get("report") instanceof Map<?, ?>;
  }

  /**
   * Makes the proxy of a binding. It implements {@link TengriCapabilityReporter} when the binding has a {@code report}
   * (EH-D10 point 1), which is how the shim asks for the reported values (EO-D33).
   */
  static Object newProxy(Class<?> iface, Map<?, ?> binding, InvocationHandler handler, boolean closeable) {
    List<Class<?>> contracts = new java.util.ArrayList<>();
    contracts.add(iface);
    if (closeable && !AutoCloseable.class.isAssignableFrom(iface)) contracts.add(AutoCloseable.class);
    if (hasReport(binding)) contracts.add(TengriCapabilityReporter.class);
    return Proxy.newProxyInstance(iface.getClassLoader(), contracts.toArray(new Class<?>[0]), handler);
  }

  /**
   * Sends the {@code report} request (EH-D10 point 2) with the described values as the parameter {@code described}, and
   * reads the answer as the typed record of the described values. No result gives null, and the described values stand.
   */
  private Object report(Object described) {
    Map<?, ?> request = (Map<?, ?>) mReport.get("request");
    if (request == null) throw new TengriException("The report of the component '" + mComponentId + "' has no request");
    HttpTransport transport = mTransport.get();
    HttpRequest httpRequest = transport.request(request, new HandleScope(transport, described == null ? Map.of()
      : Map.of("described", described)));
    HttpResponse<byte[]> response = transport.send(httpRequest);
    int status = response.statusCode();
    String body = new String(response.body(), StandardCharsets.UTF_8);
    Map<?, ?> responseBinding = mReport.get("response") instanceof Map<?, ?> r ? r : Map.of();
    Set<Long> ok;
    try {
      ok = responseBinding.containsKey("ok") ? HttpTransport.statuses(responseBinding.get("ok")) : Set.of(200L);
    }
    catch (IllegalArgumentException ex) {
      throw new TengriException("The report of the component '" + mComponentId + "' is malformed: " + ex.getMessage());
    }
    if (!ok.contains((long) status)) {
      if (status == 401 || status == 403) throw new AuthenticationFailedException(mComponentId);
      throw new HttpFailureException("The server answered the status " + status + " to the report", status, body);
    }
    Object resultBinding = responseBinding.get("result");
    if (resultBinding == null) return null;
    if (!(resultBinding instanceof Map<?, ?> result) || !(result.get("encoding") instanceof String encoding))
      throw new TengriException("The result of the report of the component '" + mComponentId + "' has no encoding");
    if (encoding.equals("none")) return null;
    if (!encoding.equals("json")) throw new TengriException("The result of the report of the component '"
      + mComponentId + "' has the encoding '" + encoding + "', which is not json");
    if (described == null) throw new TengriException("The report of the component '" + mComponentId
      + "' has no described values");
    try {
      Object tree = Json.parse(body);
      if (result.get("path") instanceof String path) {
        for (String step : path.split("\\.")) {
          if (tree == null) break;
          if (!(tree instanceof Map<?, ?> map)) throw new IllegalArgumentException("the JSON has no '" + path + "'");
          tree = map.get(step);
        }
      }
      return tree == null ? null : Values.fromJson(tree, described.getClass(), mInterface);
    }
    catch (IllegalArgumentException ex) {
      throw new HttpFailureException("The answer to the report does not fit " + described.getClass().getName() + ": "
        + ex.getMessage(), status, body);
    }
  }

  /**
   * Sends the {@code release} request of a child (EH-D8 point 3), once. A failure is logged, because the child is gone
   * for the caller in any case. A component, which has no handle, and a binding with no {@code release} send nothing.
   */
  private void release() {
    if (mHandle == null || !mReleased.compareAndSet(false, true) || mRelease == null) return;
    try {
      Map<?, ?> request = (Map<?, ?>) mRelease.get("request");
      // the release goes to the transport that issued the handle; with a stopped instance it still raises as before
      HttpTransport current = mTransport.get();
      HttpTransport transport = mIssuer == null ? current : mIssuer;
      HttpRequest httpRequest = transport.request(request, new HandleScope(transport, Map.of()));
      HttpResponse<byte[]> response = transport.send(httpRequest);
      int status = response.statusCode();
      boolean ok = mRelease.containsKey("ok") ? HttpTransport.statuses(mRelease.get("ok")).contains((long) status)
        : status >= 200 && status < 300;
      if (!ok) LOG.log(Level.WARNING, "The release of the handle of {0} got the status {1}", new Object[] {mComponentId,
        status});
    }
    catch (RuntimeException ex) {
      LOG.log(Level.WARNING, "The handle of " + mComponentId + " was not released: " + ex);
    }
  }

  /** The values of a request of a child: the config of the instance, the handle and the parameters of the method. */
  private final class HandleScope
    implements BindingRequest.Scope {

    private final HttpTransport mScopeTransport;

    private final Map<String, Object> mValues;

    HandleScope(HttpTransport transport, Map<String, Object> values) {
      mScopeTransport = transport;
      mValues = values;
    }

    @Override
    public String config(String name) {
      return mScopeTransport.config(name);
    }

    @Override
    public boolean hasParam(String name) {
      return (mHandle != null && name.equals("handle")) || mValues.containsKey(name);
    }

    @Override
    public Object param(String name) {
      return mHandle != null && name.equals("handle") ? mHandle : mValues.get(name);
    }
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args)
    throws Throwable {
    if (method.getDeclaringClass() == Object.class) {
      return switch (method.getName()) {
        case "toString" -> "HttpComponent[" + mComponentId + ", " + mInterface.getSimpleName() + "]";
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> proxy == args[0];
        default -> throw new UnsupportedOperationException(method.getName());
      };
    }
    if (method.getDeclaringClass() == TengriCapabilityReporter.class) {
      if (mReport == null) throw new TengriException("The binding of the component '" + mComponentId
        + "' has no report");
      return report(args[0]);
    }
    if (mHandle != null && method.getDeclaringClass() == AutoCloseable.class && method.getName().equals("close")) {
      release();
      return null;
    }
    String schemaName = schemaName(method);
    if (!(mMethods.get(schemaName) instanceof Map<?, ?> binding)) throw new TengriException(
      "The binding of the component '" + mComponentId + "' has no method '" + schemaName + "'");
    if (!(binding.get("request") instanceof Map<?, ?> request)) throw new TengriException("The binding of the method '"
      + schemaName + "' has no request");
    // JH-D35 point 2: the tag of an any is checked before the envelope is written, as a direct call is
    if (mChecksAny) AnyCallCheck.arguments(method, args);
    Map<String, Object> values = parameters(method, args);
    HttpTransport transport = mTransport.get();
    HttpRequest httpRequest = transport.request(request, new HandleScope(transport, values));
    HttpResponse<byte[]> response = transport.send(httpRequest);
    Map<?, ?> responseBinding = binding.get("response") instanceof Map<?, ?> r ? r : Map.of();
    Object answer = answer(method, responseBinding, response, transport);
    // JH-D35 point 2: the envelope was checked against its tags as it was read; a missing any is left to check here
    if (mChecksAny) AnyCallCheck.resultRead(method, answer);
    return answer;
  }

  /** The name of a method in the schema: its {@code @ContractMethod}, or its Java name (JP-D15 point 4, JH-D30). */
  private static String schemaName(Method method) {
    ContractMethod annotation = method.getAnnotation(ContractMethod.class);
    return annotation == null ? method.getName() : annotation.value();
  }

  /**
   * The parameters by their Java names (JP-D8 point 1). A parameter whose type holds an {@code any} is already the JSON
   * with its envelopes (JP-D15 point 3).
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
      values.put(parameters[i].getName(), value);
    }
    return values;
  }

  private Object answer(Method method, Map<?, ?> binding, HttpResponse<byte[]> response, HttpTransport transport)
    throws Throwable {
    int status = response.statusCode();
    String body = new String(response.body(), StandardCharsets.UTF_8);
    Set<Long> ok;
    try {
      ok = binding.containsKey("ok") ? HttpTransport.statuses(binding.get("ok")) : Set.of(200L);
    }
    catch (IllegalArgumentException ex) {
      throw new TengriException("The binding of the method '" + method.getName() + "' is malformed: " + ex
        .getMessage());
    }
    if (ok.contains((long) status)) return result(method, binding, response, body, transport);
    Object entry = errorEntry(method, binding.get("errors"), status);
    if (entry != null) {
      String name = entry instanceof Map<?, ?> m ? String.valueOf(m.get("error")) : String.valueOf(entry);
      Object path = entry instanceof Map<?, ?> m ? m.get("message") : null;
      throw declared(method, name, path == null ? null : String.valueOf(path), status, body);
    }
    if (status == 401 || status == 403) throw new AuthenticationFailedException(mComponentId);
    throw new HttpFailureException("The server answered the status " + status + " to '" + method.getName() + "'",
      status, body);
  }

  /**
   * The entry of {@code errors} for a status: a bare error name or an object {@code {error, message}} (EH-D7 point 1).
   */
  private static Object errorEntry(Method method, Object errors, int status) {
    if (!(errors instanceof Map<?, ?> map)) return null;
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!String.valueOf(e.getKey()).equals(String.valueOf(status))) continue;
      Object value = e.getValue();
      if (value instanceof Map<?, ?> m && !(m.get("error") instanceof String)) throw new TengriException(
        "The error of the status " + status + " of the method '" + method.getName() + "' has no error name");
      return value;
    }
    return null;
  }

  /** The text at a dotted path of a JSON value, or null when the path does not lead to text (EH-D7 point 2). */
  private static String textAt(Object json, String path) {
    Object tree = json;
    for (String step : path.split("\\.")) {
      if (!(tree instanceof Map<?, ?> map)) return null;
      tree = map.get(step);
    }
    return tree instanceof String s ? s : null;
  }

  /**
   * The name of the class of an error named in {@code errors}, resolved against the contract and not against the file
   * (EH-D11, JH-D45 point 4, JP-D10 point 1). The name is bare ({@code NotFound}) or {@code Contract.Name}. The generated
   * method lists the class of every error that it lists, each in the package of the contract that declares it, so the
   * class is found among the exception types of the method by its simple name {@code <Name>Exception} (a qualified name
   * also by the last segment of the package, which is the contract name in lower case). A member of the family of a listed
   * error (ES-D16) is not listed, and is looked for in the package of each listed error and of the contract.
   *
   * @return the class name; with no match, the name in the package of the contract, which then cannot be loaded
   */
  private String errorClassName(Method method, String name) {
    int dot = name.lastIndexOf('.');
    String contract = dot < 0 ? null : name.substring(0, dot).toLowerCase(Locale.ROOT);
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

  /**
   * Makes the declared error of a status (JP-D10 point 1, JP-D16): by the constructor whose last parameter is a
   * {@code Throwable}, with the fields from the body, the message (the body as text, or the text at the message path,
   * or the declared message) and the HTTP failure as the cause.
   *
   * @return the exception to throw: the generated one, or an {@link HttpFailureException} when it cannot be made
   */
  private Throwable declared(Method method, String name, String messagePath, int status, String body) {
    HttpFailureException cause = new HttpFailureException(body, status, body);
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
        json = Json.parse(body);
      }
      catch (IllegalArgumentException ex) {
        // the body is not JSON: the fields are null or zero
      }
      Object[] values = new Object[parameters.length];
      int fields = parameters.length - 2;
      for (int i = 0; i < fields; i++) {
        if (!parameters[i].isNamePresent()) throw new IllegalArgumentException(className + " was not compiled with "
          + "-parameters");
        Object field = json instanceof Map<?, ?> map ? map.get(parameters[i].getName()) : null;
        Type type = constructor.getGenericParameterTypes()[i];
        try {
          values[i] = Values.fromJson(field, type, mInterface);
        }
        catch (IllegalArgumentException ex) {
          values[i] = Values.fromJson(null, constructor.getParameterTypes()[i]);
        }
      }
      // the message of EH-D7 point 2: the body, or the text at the path; null (the declared message) when the path
      // does not lead to text
      values[fields] = messagePath == null ? body : textAt(json, messagePath);
      values[fields + 1] = cause;
      return (Throwable) constructor.newInstance(values);
    }
    catch (InvocationTargetException ex) {
      return new HttpFailureException("The error '" + name + "' cannot be made: " + ex.getCause(), status, body);
    }
    catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
      return new HttpFailureException("The error '" + name + "' cannot be made: " + ex, status, body);
    }
  }

  private Object result(Method method, Map<?, ?> responseBinding, HttpResponse<byte[]> response, String body,
    HttpTransport transport) {
    Object resultBinding = responseBinding.get("result");
    String encoding = "none";
    if (resultBinding != null) {
      if (!(resultBinding instanceof Map<?, ?> r) || !(r.get("encoding") instanceof String e)) throw new TengriException(
        "The result of the method '" + method.getName() + "' has no encoding");
      encoding = e;
    }
    Class<?> returnType = method.getReturnType();
    // an Optional<T> result holds the T that the encoding gives, and is empty when there is none (JP-D15 point 1)
    boolean optional = returnType == Optional.class;
    if (optional && method.getGenericReturnType() instanceof ParameterizedType p && p
      .getActualTypeArguments()[0] instanceof Class<?> inner) returnType = inner;
    switch (encoding) {
      case "none" -> {
        if (optional) return Optional.empty();
        if (returnType.isPrimitive() && returnType != void.class) throw new TengriException("The method '" + method
          .getName() + "' returns " + returnType.getName() + " but its result is none");
        return null;
      }
      case "text" -> {
        if (returnType == void.class) return null;
        if (returnType != String.class) throw mismatch(method, "text");
        return optional ? Optional.of(body) : body;
      }
      case "bytes" -> {
        if (returnType == void.class) return null;
        if (returnType != byte[].class) throw mismatch(method, "bytes");
        return optional ? Optional.of(response.body()) : response.body();
      }
      case "json" -> {
        if (returnType == void.class) return null;
        return json(method, (Map<?, ?>) resultBinding, response, body);
      }
      case "handle" -> {
        return handle(method, (Map<?, ?>) resultBinding, responseBinding, response, body, transport);
      }
      default -> throw new TengriException("The result of the method '" + method.getName() + "' has the encoding '"
        + encoding + "', which is not supported");
    }
  }

  /**
   * Reads the handle of a method whose result is a component (EH-D8 points 1 and 2) and makes the child that its calls go
   * to. The proxy of the contract that wraps the instance (JH-D31) makes it an instance (EO-D25).
   */
  private Object handle(Method method, Map<?, ?> resultBinding, Map<?, ?> responseBinding, HttpResponse<byte[]> response,
    String body, HttpTransport issuer) {
    String name = schemaName(method);
    if (!TengriProxy.isMarked(mInterface)) throw new TengriException("The method '" + name + "' returns a handle, but "
      + mInterface.getName() + " is not marked with @ReturnsInstance");
    boolean optional = method.getReturnType() == Optional.class;
    Type type = method.getGenericReturnType();
    if (optional && type instanceof ParameterizedType p) type = p.getActualTypeArguments()[0];
    if (type != mInterface) throw mismatch(method, "handle");
    if (!(resultBinding.get("path") instanceof String path) || path.isBlank()) throw new TengriException(
      "The result of the method '" + name + "' has the encoding handle and no path");
    Object nested = responseBinding.get("binding");
    if (nested != null && !(nested instanceof Map<?, ?>)) throw new TengriException("The nested binding of the method '"
      + name + "' is not a map");
    Map<?, ?> nestedBinding = nested == null ? Map.of() : (Map<?, ?>) nested;
    if (nestedBinding.get("methods") != null && !(nestedBinding.get("methods") instanceof Map<?, ?>))
      throw new TengriException("The nested methods of the method '" + name + "' are not a map");
    Object release = nestedBinding.get("release");
    if (release != null && !(release instanceof Map<?, ?>)) throw new TengriException("The release of the method '"
      + name + "' is not a map");
    int status = response.statusCode();
    Object tree;
    try {
      tree = Json.parse(body);
      for (String step : path.split("\\.")) {
        if (tree == null) break;
        if (!(tree instanceof Map<?, ?> map)) throw new IllegalArgumentException("the JSON has no '" + path + "'");
        tree = map.get(step);
      }
    }
    catch (IllegalArgumentException ex) {
      throw new HttpFailureException("The answer to '" + method.getName() + "' has no handle: " + ex.getMessage(),
        status, body);
    }
    String handle;
    if (tree instanceof String s) handle = s;
    else if (tree instanceof Long || tree instanceof Boolean) handle = tree.toString();
    else if (tree instanceof Double d) handle = d == Math.rint(d) && !Double.isInfinite(d) ? Long.toString(d.longValue())
      : d.toString();
    else handle = null;
    if (handle == null || handle.isBlank()) {
      if (tree == null && optional) return Optional.empty();
      throw new HttpFailureException("The answer to '" + method.getName() + "' gives no handle at '" + path + "'",
        status, body);
    }
    HttpProxy child = new HttpProxy(mComponentId + "/" + name, mInterface, nestedBinding, mTransport, handle,
      (Map<?, ?>) release, issuer);
    Object object = newProxy(mInterface, nestedBinding, child, true);
    return optional ? Optional.of(object) : object;
  }

  private static TengriException mismatch(Method method, String encoding) {
    return new TengriException("The method '" + method.getName() + "' returns " + method.getGenericReturnType()
      .getTypeName() + ", which a result of " + encoding + " does not fit");
  }

  private Object json(Method method, Map<?, ?> resultBinding, HttpResponse<byte[]> response, String body) {
    int status = response.statusCode();
    Object tree;
    try {
      tree = Json.parse(body);
      if (resultBinding.get("path") instanceof String path) {
        for (String step : path.split("\\.")) {
          if (!(tree instanceof Map<?, ?> map)) throw new IllegalArgumentException("the JSON has no '" + path + "'");
          tree = map.get(step);
        }
      }
      if (resultBinding.get("headers") instanceof Map<?, ?> headers) {
        Map<Object, Object> merged = new java.util.LinkedHashMap<>();
        if (tree instanceof Map<?, ?> map) merged.putAll(map);
        else if (tree != null) throw new IllegalArgumentException("the JSON is not an object, so it cannot take headers");
        for (Map.Entry<?, ?> e : headers.entrySet()) {
          List<String> values = response.headers().allValues(String.valueOf(e.getValue()));
          Class<?> record = method.getReturnType();
          if (record == Optional.class && method.getGenericReturnType() instanceof ParameterizedType p && p
            .getActualTypeArguments()[0] instanceof Class<?> inner) record = inner;
          if (!values.isEmpty()) merged.put(String.valueOf(e.getKey()), Values.fromHeader(record, String.valueOf(e
            .getKey()), values.get(0)));
        }
        tree = merged;
      }
      return Values.fromJson(tree, method.getGenericReturnType(), mInterface);
    }
    catch (IllegalArgumentException ex) {
      throw new HttpFailureException("The answer to '" + method.getName() + "' does not fit " + method
        .getGenericReturnType().getTypeName() + ": " + ex.getMessage(), status, body);
    }
  }
}
