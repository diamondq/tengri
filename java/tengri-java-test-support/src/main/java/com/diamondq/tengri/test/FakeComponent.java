package com.diamondq.tengri.test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A scripted, recording fake of a component (JH-D67 point 2). {@link #of(Class)} makes a proxy over the generated
 * interface of any contract. Each method name has a scripted answer: a value ({@link #returns}), an error
 * ({@link #throwing}), or a block until the test releases it ({@link #blocking}). The fake records the calls that it
 * receives, and a method with no script fails the test (an {@link AssertionError}) with the method name. A method that
 * returns a component or an {@code Any} returns the value that the script gives; the fake makes no nested fake. A
 * script applies to every overload of the method name.
 *
 * @param <T> the contract interface
 */
public final class FakeComponent<T> {

  /**
   * A call that the fake received.
   *
   * @param method the method name
   * @param args the arguments, never null (empty for no arguments)
   */
  public record Call(String method, List<Object> args) {
  }

  /** A block on a method: calls wait until {@link #release()}. */
  public static final class Block {

    private final CountDownLatch entered = new CountDownLatch(1);

    private final CountDownLatch released = new CountDownLatch(1);

    private final Object value;

    private Block(Object value) {
      this.value = value;
    }

    /**
     * Waits until a call is blocked here.
     *
     * @param timeoutMillis the longest wait
     * @return true when a call is blocked
     * @throws InterruptedException when interrupted
     */
    public boolean awaitEntered(long timeoutMillis) throws InterruptedException {
      return entered.await(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    /** Lets the blocked calls, and every later call, go on and return the scripted value. */
    public void release() {
      released.countDown();
    }
  }

  private sealed interface Script permits Value, Error, Blocked {
  }

  private record Value(Object value) implements Script {
  }

  private record Error(Throwable error) implements Script {
  }

  private record Blocked(Block block) implements Script {
  }

  private final Class<T> contract;

  private final Map<String, Script> scripts = new ConcurrentHashMap<>();

  private final List<Call> calls = Collections.synchronizedList(new ArrayList<>());

  private final T proxy;

  private FakeComponent(Class<T> contract) {
    this.contract = contract;
    InvocationHandler handler = this::invoke;
    this.proxy = contract.cast(Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[] {contract}, handler));
  }

  /**
   * Makes a fake over a contract interface.
   *
   * @param contract the interface
   * @param <T> the interface type
   * @return the fake
   */
  public static <T> FakeComponent<T> of(Class<T> contract) {
    if (!contract.isInterface()) throw new IllegalArgumentException(contract.getName() + " is not an interface");
    return new FakeComponent<>(contract);
  }

  /**
   * The proxy to give to the code under test.
   *
   * @return the proxy
   */
  public T proxy() {
    return proxy;
  }

  /**
   * Scripts a value for a method name.
   *
   * @param method the method name
   * @param value the value to return (null for a void method or a null result)
   * @return this
   */
  public FakeComponent<T> returns(String method, Object value) {
    script(method, new Value(value));
    return this;
  }

  /**
   * Scripts an error for a method name.
   *
   * @param method the method name
   * @param error the error to throw
   * @return this
   */
  public FakeComponent<T> throwing(String method, Throwable error) {
    if (error == null) throw new IllegalArgumentException("error is null");
    script(method, new Error(error));
    return this;
  }

  /**
   * Scripts a block for a method name: a call waits until the returned block is released, then returns the value.
   *
   * @param method the method name
   * @param value the value to return after the release
   * @return the block, to release
   */
  public Block blocking(String method, Object value) {
    Block block = new Block(value);
    script(method, new Blocked(block));
    return block;
  }

  /**
   * The calls received so far, in order.
   *
   * @return a copy of the recorded calls
   */
  public List<Call> calls() {
    synchronized (calls) {
      return List.copyOf(calls);
    }
  }

  /**
   * The calls received so far to one method name.
   *
   * @param method the method name
   * @return the recorded calls to that method
   */
  public List<Call> calls(String method) {
    return calls().stream().filter(c -> c.method().equals(method)).toList();
  }

  private void script(String method, Script script) {
    if (method == null || method.isEmpty()) throw new IllegalArgumentException("method name is empty");
    boolean found = false;
    for (Method m : contract.getMethods())
      if (m.getName().equals(method)) found = true;
    if (!found) throw new IllegalArgumentException(contract.getName() + " has no method " + method);
    scripts.put(method, script);
  }

  private Object invoke(Object self, Method method, Object[] args) throws Throwable {
    String name = method.getName();
    if (method.getDeclaringClass() == Object.class) {
      return switch (name) {
        case "equals" -> self == args[0];
        case "hashCode" -> System.identityHashCode(self);
        default -> "FakeComponent(" + contract.getName() + ")";
      };
    }
    List<Object> argList = args == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(Arrays.asList(args)));
    calls.add(new Call(name, argList));
    Script script = scripts.get(name);
    if (script == null) throw new AssertionError("FakeComponent: no script for method " + name);
    Object result;
    switch (script) {
      case Error e -> throw e.error();
      case Value v -> result = v.value();
      case Blocked b -> {
        b.block().entered.countDown();
        b.block().released.await();
        result = b.block().value;
      }
    }
    Class<?> rt = method.getReturnType();
    if (rt == void.class) return null;
    if (result == null) {
      if (rt.isPrimitive()) throw new AssertionError("FakeComponent: null script value for primitive method " + name);
      return null;
    }
    if (!box(rt).isInstance(result))
      throw new AssertionError("FakeComponent: script value of " + result.getClass().getName() + " does not fit the "
        + rt.getName() + " of method " + name);
    return result;
  }

  private static Class<?> box(Class<?> type) {
    if (!type.isPrimitive()) return type;
    if (type == int.class) return Integer.class;
    if (type == long.class) return Long.class;
    if (type == boolean.class) return Boolean.class;
    if (type == double.class) return Double.class;
    if (type == float.class) return Float.class;
    if (type == short.class) return Short.class;
    if (type == byte.class) return Byte.class;
    return Character.class;
  }
}
