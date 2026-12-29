package com.diamondq.tengri;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The proxy that the in-JVM shims put around the plugin object of an interface that carries
 * {@link TengriReturnsPlugin} (JH-D31 point 3, EO-D25).
 *
 * <p>
 * The proxy intercepts the marked methods: those that return the plugin interface itself, or an {@link Optional} of it.
 * It hands what such a method returns to a {@link Returned}, and gives the caller what that gives back, which is the
 * plugin object of the child instance (EO-D25) or of the instance that the host already knows (EO-D26). Every other
 * method goes through to the real object. A call on an instance that has been stopped raises an
 * {@link IllegalStateException}, which is the error that Java has for an object that is gone (EO-D25 point 4).
 */
public final class TengriProxy {

  /**
   * What the shim does with a plugin that a marked method returned.
   */
  @FunctionalInterface
  public interface Returned {

    /**
     * @param method the name of the method in the schema (the value of {@link TengriMethod}, or the Java name)
     * @param plugin the plugin object that the method returned, never null
     * @return the plugin object that the caller of the method gets
     */
    Object returned(String method, Object plugin);
  }

  private TengriProxy() {
  }

  /**
   * @param pluginInterface a plugin interface
   * @return whether it carries {@link TengriReturnsPlugin}
   */
  public static boolean isMarked(Class<?> pluginInterface) {
    return pluginInterface != null && pluginInterface.isInterface()
      && pluginInterface.isAnnotationPresent(TengriReturnsPlugin.class);
  }

  /**
   * Puts the proxy around a plugin object of a marked interface.
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface, which carries {@link TengriReturnsPlugin}
   * @param target the real plugin object
   * @param alive tells whether the instance still runs; a call raises an {@link IllegalStateException} when it does not
   * @param handler what the shim does with a plugin that a marked method returns
   * @return the proxy, which implements the plugin interface
   * @throws TengriInvalidCallException when an argument is null, or the interface is not marked
   */
  public static <T> T wrap(Class<T> pluginInterface, T target, BooleanSupplier alive, Returned handler) {
    return wrap(pluginInterface, target, alive, handler, false);
  }

  /**
   * Puts the proxy around a plugin object, and checks the tag of an {@code any} in each call when asked (JH-D35 point 2).
   * An in-JVM shim that serves a direct call asks for the check, and the interface then needs no mark when it has an
   * {@code any}; a shim that writes and reads the envelope does not, because it checks there.
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface, which carries {@link TengriReturnsPlugin} or, with {@code checkAny},
   *        has an {@code any} in a parameter or result
   * @param target the real plugin object
   * @param alive tells whether the instance still runs; a call raises an {@link IllegalStateException} when it does not
   * @param handler what the shim does with a plugin that a marked method returns
   * @param checkAny whether a call checks the tag of its {@code any} arguments and result
   * @return the proxy, which implements the plugin interface
   * @throws TengriInvalidCallException when an argument is null, or the interface is neither marked nor (with
   *         {@code checkAny}) has an {@code any}
   */
  public static <T> T wrap(Class<T> pluginInterface, T target, BooleanSupplier alive, Returned handler,
    boolean checkAny) {
    if (pluginInterface == null || target == null || alive == null || handler == null) {
      throw new TengriInvalidCallException("The plugin interface, the object, alive and the handler are required");
    }
    if (!isMarked(pluginInterface) && !(checkAny && AnyCallCheck.hasAny(pluginInterface))) {
      throw new TengriInvalidCallException(pluginInterface.getName() + " is not marked with @TengriReturnsPlugin");
    }
    Handler invocation = new Handler(pluginInterface, target, alive, handler, checkAny);
    return pluginInterface.cast(Proxy.newProxyInstance(pluginInterface.getClassLoader(),
      new Class<?>[] { pluginInterface }, invocation));
  }

  /**
   * @param object a plugin object, which may be a proxy of this class
   * @return the real object that the proxy wraps, or the object itself when it is not such a proxy
   */
  public static Object unwrap(Object object) {
    if (object != null && Proxy.isProxyClass(object.getClass())
      && Proxy.getInvocationHandler(object) instanceof Handler handler) {
      return handler.target;
    }
    return object;
  }

  /** The invocation handler of one proxy. */
  private static final class Handler
    implements InvocationHandler {

    private final Class<?> pluginInterface;

    private final Object target;

    private final BooleanSupplier alive;

    private final Returned returned;

    /** Whether the interface carries {@link TengriReturnsPlugin}, so that a returned plugin is handed over. */
    private final boolean marked;

    /** Whether a method of the interface has an any, so that a call is checked (JH-D35). */
    private final boolean checksAny;

    Handler(Class<?> pluginInterface, Object target, BooleanSupplier alive, Returned returned, boolean checkAny) {
      this.marked = isMarked(pluginInterface);
      this.checksAny = checkAny && AnyCallCheck.hasAny(pluginInterface);
      this.pluginInterface = pluginInterface;
      this.target = target;
      this.alive = alive;
      this.returned = returned;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      if (method.getDeclaringClass() == Object.class) {
        return switch (method.getName()) {
          case "equals" -> proxy == args[0];
          case "hashCode" -> System.identityHashCode(proxy);
          default -> "TengriProxy[" + target + "]";
        };
      }
      if (!alive.getAsBoolean()) {
        throw new IllegalStateException("The plugin instance of " + pluginInterface.getName() + " has been stopped");
      }
      if (checksAny) {
        // JH-D35 point 2: the tag of an any is checked on a direct call, as a remote shim does it
        AnyCallCheck.arguments(method, args);
      }
      Object result;
      try {
        result = method.invoke(target, args);
      }
      catch (InvocationTargetException e) {
        throw e.getCause();
      }
      if (checksAny) {
        AnyCallCheck.result(method, result);
      }
      if (result == null || !marked) {
        return result;
      }
      String name = methodName(method);
      if (method.getReturnType() == pluginInterface) {
        return returned.returned(name, result);
      }
      if (method.getReturnType() == Optional.class && returnsOptionalOfInterface(method)
        && result instanceof Optional<?> optional && optional.isPresent()) {
        return Optional.of(returned.returned(name, optional.get()));
      }
      return result;
    }

    private boolean returnsOptionalOfInterface(Method method) {
      return method.getGenericReturnType() instanceof ParameterizedType parameterized
        && parameterized.getActualTypeArguments().length == 1
        && sameClass(parameterized.getActualTypeArguments()[0]);
    }

    private boolean sameClass(Type type) {
      return type == pluginInterface;
    }

    private static String methodName(Method method) {
      TengriMethod annotation = method.getAnnotation(TengriMethod.class);
      return annotation == null ? method.getName() : annotation.value();
    }
  }
}
