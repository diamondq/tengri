package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriMethod;
import com.diamondq.tengri.shim.AuthenticationFailedException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The proxy that {@code resolve} returns for a plugin interface (JP-D4 point 2): a call of a method is the request that
 * the binding describes for it (EH-D3), and the response is the result or the error (EH-D4, JP-D8, JP-D9, JP-D10).
 */
final class HttpProxy
  implements InvocationHandler {

  private final String mPluginId;

  private final Class<?> mInterface;

  private final Map<?, ?> mMethods;

  private final Supplier<HttpTransport> mTransport;

  /**
   * @param pluginId the plugin id
   * @param iface the Java interface of the plugin
   * @param binding the {@code binding} map of the plugin file
   * @param transport gives the transport of the instance at the time of a call, and raises
   *   {@link HttpShimUnavailableException} when the instance is stopped
   */
  HttpProxy(String pluginId, Class<?> iface, Map<?, ?> binding, Supplier<HttpTransport> transport) {
    mPluginId = pluginId;
    mInterface = iface;
    mMethods = binding.get("methods") instanceof Map<?, ?> m ? m : Map.of();
    mTransport = transport;
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args)
    throws Throwable {
    if (method.getDeclaringClass() == Object.class) {
      return switch (method.getName()) {
        case "toString" -> "HttpPlugin[" + mPluginId + ", " + mInterface.getSimpleName() + "]";
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> proxy == args[0];
        default -> throw new UnsupportedOperationException(method.getName());
      };
    }
    String schemaName = schemaName(method);
    if (!(mMethods.get(schemaName) instanceof Map<?, ?> binding)) throw new TengriException(
      "The binding of the plugin '" + mPluginId + "' has no method '" + schemaName + "'");
    if (!(binding.get("request") instanceof Map<?, ?> request)) throw new TengriException("The binding of the method '"
      + schemaName + "' has no request");
    Map<String, Object> values = parameters(method, args);
    HttpTransport transport = mTransport.get();
    HttpRequest httpRequest = transport.request(request, new BindingRequest.Scope() {

      @Override
      public String config(String name) {
        return transport.config(name);
      }

      @Override
      public boolean hasParam(String name) {
        return values.containsKey(name);
      }

      @Override
      public Object param(String name) {
        return values.get(name);
      }
    });
    HttpResponse<byte[]> response = transport.send(httpRequest);
    Map<?, ?> responseBinding = binding.get("response") instanceof Map<?, ?> r ? r : Map.of();
    return answer(method, responseBinding, response);
  }

  /** The name of a method in the schema: its {@code @TengriMethod}, or its Java name (JP-D15 point 4, JH-D30). */
  private static String schemaName(Method method) {
    TengriMethod annotation = method.getAnnotation(TengriMethod.class);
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
      if (!parameters[i].isNamePresent()) throw new TengriInvalidCallException("The interface "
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

  private Object answer(Method method, Map<?, ?> binding, HttpResponse<byte[]> response)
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
    if (ok.contains((long) status)) return result(method, binding.get("result"), response, body);
    String error = errorName(binding.get("errors"), status);
    if (error != null) throw declared(method, error, status, body);
    if (status == 401 || status == 403) throw new AuthenticationFailedException(mPluginId);
    throw new HttpFailureException("The server answered the status " + status + " to '" + method.getName() + "'",
      status, body);
  }

  private static String errorName(Object errors, int status) {
    if (!(errors instanceof Map<?, ?> map)) return null;
    for (Map.Entry<?, ?> e : map.entrySet())
      if (String.valueOf(e.getKey()).equals(String.valueOf(status))) return String.valueOf(e.getValue());
    return null;
  }

  /**
   * Makes the declared error of a status (JP-D10 point 1).
   *
   * @return the exception to throw: the generated one, or an {@link HttpFailureException} when it cannot be made
   */
  private Throwable declared(Method method, String name, int status, String body) {
    HttpFailureException cause = new HttpFailureException(body, status, body);
    String className = mInterface.getPackageName() + "." + name + "Exception";
    try {
      Class<?> c = Class.forName(className, true, mInterface.getClassLoader());
      if (!Throwable.class.isAssignableFrom(c)) throw new IllegalArgumentException(className + " is not an exception");
      boolean allowed = RuntimeException.class.isAssignableFrom(c) || Error.class.isAssignableFrom(c);
      for (Class<?> t : method.getExceptionTypes())
        if (t.isAssignableFrom(c)) allowed = true;
      if (!allowed) throw new IllegalArgumentException("the method '" + method.getName() + "' does not declare "
        + className);
      Constructor<?>[] constructors = c.getConstructors();
      if (constructors.length != 1) throw new IllegalArgumentException(className + " has no single public constructor");
      Parameter[] parameters = constructors[0].getParameters();
      Object json = null;
      try {
        json = Json.parse(body);
      }
      catch (IllegalArgumentException ex) {
        // the body is not JSON: the fields are null or zero
      }
      Object[] values = new Object[parameters.length];
      for (int i = 0; i < parameters.length; i++) {
        if (!parameters[i].isNamePresent()) throw new IllegalArgumentException(className + " was not compiled with "
          + "-parameters");
        Object field = json instanceof Map<?, ?> map ? map.get(parameters[i].getName()) : null;
        Type type = constructors[0].getGenericParameterTypes()[i];
        try {
          values[i] = Values.fromJson(field, type, mInterface);
        }
        catch (IllegalArgumentException ex) {
          values[i] = Values.fromJson(null, constructors[0].getParameterTypes()[i]);
        }
      }
      Throwable error = (Throwable) constructors[0].newInstance(values);
      error.initCause(cause);
      return error;
    }
    catch (InvocationTargetException ex) {
      return new HttpFailureException("The error '" + name + "' cannot be made: " + ex.getCause(), status, body);
    }
    catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
      return new HttpFailureException("The error '" + name + "' cannot be made: " + ex, status, body);
    }
  }

  private Object result(Method method, Object resultBinding, HttpResponse<byte[]> response, String body) {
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
      default -> throw new TengriException("The result of the method '" + method.getName() + "' has the encoding '"
        + encoding + "', which is not supported");
    }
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
