package com.diamondq.tengri;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import com.diamondq.tengri.shim.ComponentFailedException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * The stable proxy that the in-JVM shims put around the instance of every instance (JH-D41, EO-D34).
 *
 * <p>
 * The proxy implements the contract only (JH-D41 point 1). It is never replaced: a {@link Handle} swaps the real object
 * behind it, so the instance that a caller holds stays the same after a {@code restart} or a {@code reconfigure}
 * (JH-D41 point 2). At each call it converts an argument or a result of a component type (an interface that carries
 * {@link Contract}, or an {@link Optional} of one as a result) that the host knows, {@code this} included, into the proxy
 * of its instance (EO-D34 point 3, JH-D49 point 1). A result of a component type that the host does not know raises a
 * {@link ComponentFailedException} (EO-D36 point 2); when the method does not declare it, the caller gets it wrapped in an
 * {@link java.lang.reflect.UndeclaredThrowableException}. The proxy makes no instance of a result (EO-D35 point 1).
 *
 * <p>
 * The proxy is running, swapping or stopped ({@link State}, JH-D41 point 3). A call that has begun when a swap starts
 * finishes on the object it began on (point 4). A call on a swapping proxy waits until the new object is in place, and
 * raises an {@link IllegalStateException} when the wait passes the limit, 5 seconds unless the host sets another (point
 * 5). A call on a stopped proxy, or on one with no object, raises an {@link IllegalStateException} at once (point 6,
 * EO-D34 point 4).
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
   * How the proxy finds the proxy of an instance that the host knows (EO-D34 point 3, JH-D49 point 1).
   */
  @FunctionalInterface
  public interface Known {

    /**
     * @param component an object that crosses the proxy, never null
     * @return the proxy of the instance of that object when the host knows it, or empty when the host does not know it
     */
    Optional<Object> proxyOf(Object component);
  }

  /**
   * @param host gives the Tengri object that holds the shim, or null before the shim has been attached (then nothing
   *        is known)
   * @return a {@link Known} that asks {@link Tengri#knownInstance(Object)} of the object that the supplier gives
   */
  public static Known known(java.util.function.Supplier<Tengri> host) {
    if (host == null) {
      throw new TengriInvalidCallException("The host supplier is required");
    }
    return component -> {
      Tengri tengri = host.get();
      return tengri == null ? Optional.empty() : tengri.knownInstance(component).map(InstanceEntry::instance);
    };
  }

  /**
   * What a shim uses to swap the target of one proxy and to set its state (JH-D41 point 3). A shim gets it with
   * {@link TengriProxy#handle}.
   *
   * <p>
   * A swap of a {@code reconfigure} goes in steps: {@link #beginSwap()}, {@link #awaitDrained()}, the shim closes the
   * old object (which it gets from {@link #target()}) and makes the new one, then {@link #install(Object)}.
   * {@link #swap(Object)} does the steps that need no work in between. A {@code restart} does not wait (EO-D44): the
   * shim calls {@link #beginSwap()} and closes the old object at once, with the calls still running on it, and does not
   * call {@link #awaitDrained()}. A thread that is itself running a call of the proxy must not wait for the drain.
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
     * leaves the proxy with no object: a call raises {@link IllegalStateException} at once. It does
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
            throw new IllegalStateException("The instance of " + what + " has been stopped");
          }
          if (state == State.RUNNING) {
            Object current = target;
            if (current == null) {
              throw new IllegalStateException("The instance of " + what + " has no object");
            }
            running++;
            return current;
          }
          if (nanos <= 0) {
            throw new IllegalStateException(
              "The instance of " + what + " is being replaced, and did not become ready within " + waitLimit);
          }
          try {
            nanos = changed.awaitNanos(nanos);
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The wait on the instance of " + what + " was interrupted", e);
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
   * @param componentContract a contract
   * @return whether it carries {@link ReturnsInstance}
   */
  public static boolean isMarked(Class<?> componentContract) {
    return componentContract != null && componentContract.isInterface()
      && componentContract.isAnnotationPresent(ReturnsInstance.class);
  }

  /**
   * Puts the proxy around an instance. Every contract gets one, marked or not (JH-D41 point 1).
   *
   * @param <T> the contract
   * @param componentContract the contract
   * @param target the real instance
   * @param alive tells whether the instance still runs; a call raises an {@link IllegalStateException} when it does not
   * @param known finds the proxy of an instance that the host knows
   * @return the proxy, which implements the contract
   * @throws TengriInvalidCallException when an argument is null, or the class is not a contract
   */
  public static <T> T wrap(Class<T> componentContract, T target, BooleanSupplier alive, Known known) {
    return wrap(componentContract, target, alive, known, false);
  }

  /**
   * Puts the proxy around an instance, and checks the tag of an {@code any} in each call when asked (JH-D35 point 2).
   * An in-JVM shim that serves a direct call asks for the check; a shim that writes and reads the envelope does not,
   * because it checks there.
   *
   * @param <T> the contract
   * @param componentContract the contract
   * @param target the real instance
   * @param alive tells whether the instance still runs; a call raises an {@link IllegalStateException} when it does not
   * @param known finds the proxy of an instance that the host knows
   * @param checkAny whether a call checks the tag of its {@code any} arguments and result
   * @return the proxy, which implements the contract
   * @throws TengriInvalidCallException when an argument is null, or the class is not a contract
   */
  public static <T> T wrap(Class<T> componentContract, T target, BooleanSupplier alive, Known known,
    boolean checkAny) {
    if (componentContract == null || target == null || alive == null || known == null) {
      throw new TengriInvalidCallException("The contract, the object, alive and known are required");
    }
    if (!componentContract.isInterface()) {
      throw new TengriInvalidCallException(componentContract.getName() + " is not a contract");
    }
    Handler invocation = new Handler(componentContract, new Handle(target), alive, known, checkAny);
    return componentContract.cast(Proxy.newProxyInstance(componentContract.getClassLoader(),
      new Class<?>[] { componentContract }, invocation));
  }

  /**
   * @param object an instance, which may be a proxy of this class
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
   * @param object an instance, which may be a proxy of this class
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


  /**
   * @param type a declared type of a parameter or a result
   * @return whether it is a component: a contract that carries {@link Contract}
   */
  private static boolean isComponentType(Type type) {
    return type instanceof Class<?> type1 && type1.isInterface() && type1.isAnnotationPresent(Contract.class);
  }

  /**
   * @param type a declared type of a result
   * @return whether it is an {@link Optional} of a component
   */
  private static boolean isOptionalComponent(Type type) {
    return type instanceof ParameterizedType parameterized && parameterized.getRawType() == Optional.class
      && parameterized.getActualTypeArguments().length == 1 && isComponentType(parameterized.getActualTypeArguments()[0]);
  }

  /** The invocation handler of one proxy. */
  private static final class Handler
    implements InvocationHandler {

    private final Class<?> componentContract;

    private final Handle handle;

    private final BooleanSupplier alive;

    private final Known known;

    /** Whether a method of the contract has an any, so that a call is checked (JH-D35). */
    private final boolean checksAny;

    Handler(Class<?> componentContract, Handle handle, BooleanSupplier alive, Known known, boolean checkAny) {
      this.checksAny = checkAny && AnyCallCheck.hasAny(componentContract);
      this.componentContract = componentContract;
      this.handle = handle;
      this.alive = alive;
      this.known = known;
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
        throw new IllegalStateException("The instance of " + componentContract.getName() + " has been stopped");
      }
      Object current = handle.enter(componentContract.getName());
      Object result;
      try {
        Object[] converted = convertArguments(proxy, current, method, args);
        if (checksAny) {
          // JH-D35 point 2: the tag of an any is checked on a direct call, as a remote shim does it
          AnyCallCheck.arguments(method, converted);
        }
        try {
          result = method.invoke(current, converted);
        }
        catch (InvocationTargetException e) {
          throw e.getCause();
        }
        if (checksAny) {
          AnyCallCheck.result(method, result);
        }
        return convertResult(proxy, current, method, result);
      }
      finally {
        handle.leave();
      }
    }

    /**
     * EO-D34 point 3, JH-D49 point 1: an argument of a component type that the host knows, {@code this} included, is
     * replaced by the proxy of its instance. One that the host does not know goes through as it is.
     */
    private Object[] convertArguments(Object proxy, Object current, Method method, Object[] args) {
      if (args == null) {
        return null;
      }
      Class<?>[] types = method.getParameterTypes();
      Object[] result = args;
      for (int i = 0; i < args.length; i++) {
        if (args[i] == null || !isComponentType(types[i])) {
          continue;
        }
        Object replaced = proxyOf(proxy, current, args[i]);
        if (replaced != null && replaced != args[i]) {
          if (result == args) {
            result = args.clone();
          }
          result[i] = replaced;
        }
      }
      return result;
    }

    /**
     * EO-D34 point 3, EO-D36, JH-D49 point 1: a result of a component type (or an {@link Optional} of one) is the proxy
     * of an instance that the host knows, {@code this} included. Any other object raises {@link ComponentFailedException}.
     */
    private Object convertResult(Object proxy, Object current, Method method, Object result) throws Throwable {
      if (result == null) {
        return null;
      }
      Type type = method.getGenericReturnType();
      if (isComponentType(type)) {
        return componentResult(proxy, current, method, result);
      }
      if (isOptionalComponent(type) && result instanceof Optional<?> optional && optional.isPresent()) {
        return Optional.of(componentResult(proxy, current, method, optional.get()));
      }
      return result;
    }

    private Object componentResult(Object proxy, Object current, Method method, Object result) throws Throwable {
      Object replaced = proxyOf(proxy, current, result);
      if (replaced != null) {
        return replaced;
      }
      throw new ComponentFailedException(componentContract.getName(),
        "The method " + methodName(method) + " returned an object of " + result.getClass().getName()
          + ", which is not a component that the host knows");
    }

    /** The proxy of an instance that the host knows, or null when it does not know the object. */
    private Object proxyOf(Object proxy, Object current, Object object) {
      if (object == proxy || object == current) {
        return proxy;
      }
      return known.proxyOf(object).orElse(null);
    }

    private static String methodName(Method method) {
      ContractMethod annotation = method.getAnnotation(ContractMethod.class);
      return annotation == null ? method.getName() : annotation.value();
    }
  }
}
