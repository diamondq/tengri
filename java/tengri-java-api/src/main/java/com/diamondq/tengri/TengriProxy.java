package com.diamondq.tengri;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * The stable proxy that the in-JVM shims put around the plugin object of every instance (JH-D41, JH-D31 point 3,
 * EO-D25).
 *
 * <p>
 * The proxy implements the plugin interface only, whether or not it carries {@link TengriReturnsPlugin} (JH-D41 point 1).
 * It is never replaced: a {@link Handle} swaps the real object behind it, so the plugin object that a caller holds stays
 * the same after a {@code restart} or a {@code reconfigure} (JH-D41 point 2). It intercepts the marked methods: those that
 * return the plugin interface itself, or an {@link Optional} of it. It hands what such a method returns to a
 * {@link Returned}, and gives the caller what that gives back, which is the plugin object of the child instance (EO-D25)
 * or of the instance that the host already knows (EO-D26). Every other method goes through to the real object.
 *
 * <p>
 * The proxy is running, swapping or stopped ({@link State}, JH-D41 point 3). A call that has begun when a swap starts
 * finishes on the object it began on (point 4). A call on a swapping proxy waits until the new object is in place, and
 * raises an {@link IllegalStateException} when the wait passes the limit, 5 seconds unless the host sets another (point
 * 5). A call on a stopped proxy, or on one with no object, raises an {@link IllegalStateException} at once (point 6,
 * EO-D25 point 4).
 */
public final class TengriProxy {

  /** The limit of the wait of a call on a swapping proxy, unless the host sets another (JH-D41 point 5). */
  public static final Duration DEFAULT_WAIT_LIMIT = Duration.ofSeconds(5);

  /** The state of a proxy (JH-D41 point 3). */
  public enum State {
    /** Calls go to the current object. */
    RUNNING,
    /** The object behind the proxy is being replaced: a new call waits. */
    SWAPPING,
    /** The instance has stopped: a call raises {@link IllegalStateException} at once. */
    STOPPED
  }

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

  /**
   * What a shim uses to swap the target of one proxy and to set its state (JH-D41 point 3). A shim gets it with
   * {@link TengriProxy#handle}.
   *
   * <p>
   * A swap goes in steps: {@link #beginSwap()}, {@link #awaitDrained()}, the shim closes the old object (which it gets
   * from {@link #target()}) and makes the new one, then {@link #install(Object)}. {@link #swap(Object)} does the
   * steps that need no work in between. A thread that is itself running a call of the proxy must not wait for the
   * drain.
   */
  public static final class Handle {

    private final ReentrantLock lock = new ReentrantLock();

    private final Condition changed = lock.newCondition();

    private volatile Object target;

    private volatile State state = State.RUNNING;

    private volatile Duration waitLimit = DEFAULT_WAIT_LIMIT;

    /** The calls that run now. Guarded by the lock. */
    private int running;

    Handle(Object target) {
      this.target = target;
    }

    /**
     * @return the object that calls go to now, or null when the instance has no object
     */
    public Object target() {
      return target;
    }

    /**
     * @return the state of the proxy
     */
    public State state() {
      return state;
    }

    /**
     * @param limit how long a call on a swapping proxy waits before it raises {@link IllegalStateException}; the host
     *        sets it (JH-D41 point 5), and it is {@link #DEFAULT_WAIT_LIMIT} until then
     */
    public void waitLimit(Duration limit) {
      if (limit == null || limit.isNegative()) {
        throw new TengriInvalidCallException("The wait limit must not be negative");
      }
      this.waitLimit = limit;
    }

    /**
     * @return the limit of the wait of a call on a swapping proxy
     */
    public Duration waitLimit() {
      return waitLimit;
    }

    /**
     * Sets the proxy swapping: a call that begins from now on waits, and the calls that run go on. It does nothing on a
     * stopped proxy.
     */
    public void beginSwap() {
      lock.lock();
      try {
        if (state == State.RUNNING) {
          state = State.SWAPPING;
        }
      }
      finally {
        lock.unlock();
      }
    }

    /**
     * Waits until the calls that began before {@link #beginSwap()} have finished, so that the shim can close the old
     * object (JH-D41 point 4).
     *
     * @return the same as {@link #awaitDrained(Duration)} with the wait limit
     */
    public boolean awaitDrained() {
      return awaitDrained(waitLimit);
    }

    /**
     * @param limit how long to wait
     * @return whether no call runs now; false when the limit passed first or the thread was interrupted
     */
    public boolean awaitDrained(Duration limit) {
      long nanos = limit.toNanos();
      lock.lock();
      try {
        while (running > 0) {
          if (nanos <= 0) {
            return false;
          }
          nanos = changed.awaitNanos(nanos);
        }
        return true;
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
      finally {
        lock.unlock();
      }
    }

    /**
     * Puts the new object behind the proxy and sets it running, which lets the waiting calls go on. A null object
     * leaves the instance with no object (JH-D42 point 4): a call raises {@link IllegalStateException} at once. It does
     * nothing on a stopped proxy.
     *
     * @param newTarget the new real object, or null
     * @return the object that was behind the proxy, or null
     */
    public Object install(Object newTarget) {
      lock.lock();
      try {
        Object old = target;
        if (state == State.STOPPED) {
          return old;
        }
        target = newTarget;
        state = State.RUNNING;
        changed.signalAll();
        return old;
      }
      finally {
        lock.unlock();
      }
    }

    /**
     * Swaps the object: {@link #beginSwap()}, {@link #awaitDrained()} and {@link #install(Object)}. The caller closes the
     * returned object, which no call uses any more.
     *
     * @param newTarget the new real object
     * @return the old object
     * @throws IllegalStateException when the running calls do not finish within the wait limit (the proxy then goes back
     *         to running with the old object)
     */
    public Object swap(Object newTarget) {
      if (newTarget == null) {
        throw new TengriInvalidCallException("The new object is required");
      }
      beginSwap();
      if (!awaitDrained()) {
        install(target);
        throw new IllegalStateException("The running calls did not finish within " + waitLimit);
      }
      return install(newTarget);
    }

    /**
     * Sets the proxy stopped: a call raises {@link IllegalStateException} at once, and a call that waits is released
     * with that error. The object behind the proxy stays, for the shim to close.
     */
    public void stop() {
      lock.lock();
      try {
        state = State.STOPPED;
        changed.signalAll();
      }
      finally {
        lock.unlock();
      }
    }

    /**
     * Takes the object for one call: waits while the proxy swaps, and counts the call as running.
     */
    Object enter(String what) {
      lock.lock();
      try {
        long nanos = waitLimit.toNanos();
        while (true) {
          if (state == State.STOPPED) {
            throw new IllegalStateException("The plugin instance of " + what + " has been stopped");
          }
          if (state == State.RUNNING) {
            Object current = target;
            if (current == null) {
              throw new IllegalStateException("The plugin instance of " + what + " has no object");
            }
            running++;
            return current;
          }
          if (nanos <= 0) {
            throw new IllegalStateException(
              "The plugin instance of " + what + " is being replaced, and did not become ready within " + waitLimit);
          }
          try {
            nanos = changed.awaitNanos(nanos);
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The wait on the plugin instance of " + what + " was interrupted", e);
          }
        }
      }
      finally {
        lock.unlock();
      }
    }

    void leave() {
      lock.lock();
      try {
        running--;
        if (running == 0) {
          changed.signalAll();
        }
      }
      finally {
        lock.unlock();
      }
    }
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
   * Puts the proxy around a plugin object. Every plugin interface gets one, marked or not (JH-D41 point 1).
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface
   * @param target the real plugin object
   * @param alive tells whether the instance still runs; a call raises an {@link IllegalStateException} when it does not
   * @param handler what the shim does with a plugin that a marked method returns
   * @return the proxy, which implements the plugin interface
   * @throws TengriInvalidCallException when an argument is null, or the class is not an interface
   */
  public static <T> T wrap(Class<T> pluginInterface, T target, BooleanSupplier alive, Returned handler) {
    return wrap(pluginInterface, target, alive, handler, false);
  }

  /**
   * Puts the proxy around a plugin object, and checks the tag of an {@code any} in each call when asked (JH-D35 point 2).
   * An in-JVM shim that serves a direct call asks for the check; a shim that writes and reads the envelope does not,
   * because it checks there.
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface
   * @param target the real plugin object
   * @param alive tells whether the instance still runs; a call raises an {@link IllegalStateException} when it does not
   * @param handler what the shim does with a plugin that a marked method returns
   * @param checkAny whether a call checks the tag of its {@code any} arguments and result
   * @return the proxy, which implements the plugin interface
   * @throws TengriInvalidCallException when an argument is null, or the class is not an interface
   */
  public static <T> T wrap(Class<T> pluginInterface, T target, BooleanSupplier alive, Returned handler,
    boolean checkAny) {
    if (pluginInterface == null || target == null || alive == null || handler == null) {
      throw new TengriInvalidCallException("The plugin interface, the object, alive and the handler are required");
    }
    if (!pluginInterface.isInterface()) {
      throw new TengriInvalidCallException(pluginInterface.getName() + " is not an interface");
    }
    Handler invocation = new Handler(pluginInterface, new Handle(target), alive, handler, checkAny);
    return pluginInterface.cast(Proxy.newProxyInstance(pluginInterface.getClassLoader(),
      new Class<?>[] { pluginInterface }, invocation));
  }

  /**
   * @param object a plugin object, which may be a proxy of this class
   * @return the handle of the proxy, or empty when the object is not such a proxy
   */
  public static Optional<Handle> handle(Object object) {
    if (object != null && Proxy.isProxyClass(object.getClass())
      && Proxy.getInvocationHandler(object) instanceof Handler handler) {
      return Optional.of(handler.handle);
    }
    return Optional.empty();
  }

  /**
   * @param object a plugin object, which may be a proxy of this class
   * @return the real object that the proxy has now behind it, or the object itself when it is not such a proxy or has no
   *         object behind it. It reads the current target, so it differs after a swap.
   */
  public static Object unwrap(Object object) {
    if (object != null && Proxy.isProxyClass(object.getClass())
      && Proxy.getInvocationHandler(object) instanceof Handler handler) {
      Object current = handler.handle.target();
      return current == null ? object : current;
    }
    return object;
  }

  /** The invocation handler of one proxy. */
  private static final class Handler
    implements InvocationHandler {

    private final Class<?> pluginInterface;

    private final Handle handle;

    private final BooleanSupplier alive;

    private final Returned returned;

    /** Whether the interface carries {@link TengriReturnsPlugin}, so that a returned plugin is handed over. */
    private final boolean marked;

    /** Whether a method of the interface has an any, so that a call is checked (JH-D35). */
    private final boolean checksAny;

    Handler(Class<?> pluginInterface, Handle handle, BooleanSupplier alive, Returned returned, boolean checkAny) {
      this.marked = isMarked(pluginInterface);
      this.checksAny = checkAny && AnyCallCheck.hasAny(pluginInterface);
      this.pluginInterface = pluginInterface;
      this.handle = handle;
      this.alive = alive;
      this.returned = returned;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      if (method.getDeclaringClass() == Object.class) {
        return switch (method.getName()) {
          case "equals" -> proxy == args[0];
          case "hashCode" -> System.identityHashCode(proxy);
          default -> "TengriProxy[" + handle.target() + "]";
        };
      }
      if (!alive.getAsBoolean()) {
        throw new IllegalStateException("The plugin instance of " + pluginInterface.getName() + " has been stopped");
      }
      Object current = handle.enter(pluginInterface.getName());
      Object result;
      try {
        if (checksAny) {
          // JH-D35 point 2: the tag of an any is checked on a direct call, as a remote shim does it
          AnyCallCheck.arguments(method, args);
        }
        try {
          result = method.invoke(current, args);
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
        if (result == current) {
          // it returned the object it was called on: the caller gets the stable proxy (EO-D26 point 1)
          return proxy;
        }
        String name = methodName(method);
        if (method.getReturnType() == pluginInterface) {
          return returned.returned(name, result);
        }
        if (method.getReturnType() == Optional.class && returnsOptionalOfInterface(method)
          && result instanceof Optional<?> optional && optional.isPresent()) {
          return Optional.of(optional.get() == current ? proxy : returned.returned(name, optional.get()));
        }
        return result;
      }
      finally {
        handle.leave();
      }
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
