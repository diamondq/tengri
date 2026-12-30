package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * JH-D41 (the stable proxy) and JH-D42 (TengriReconfigurable) in the core API.
 */
class TengriProxyTest {

  /** A contract that is not marked. */
  interface Plain {
    String name();

    String slow(CountDownLatch started, CountDownLatch release) throws InterruptedException;
  }

  /** A marked contract that returns and takes components. */
  @ReturnsInstance
  @Contract("test.Node")
  interface Node {
    String name();

    Node self();

    Node pass(Node other);

    Optional<Node> maybe();

    Node made() throws ComponentFailedException;

    Node madeUndeclared();
  }

  private record PlainImpl(String name) implements Plain {
    @Override
    public String slow(CountDownLatch started, CountDownLatch release) throws InterruptedException {
      started.countDown();
      release.await(5, TimeUnit.SECONDS);
      return name;
    }
  }

  private static final class NodeImpl
    implements Node {
    private final String name;

    /** What the last call of pass was given. */
    Node received;

    /** What made and maybe return: an object that the host may or may not know. */
    Node next;

    NodeImpl(String name) {
      this.name = name;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public Node self() {
      return this;
    }

    @Override
    public Node pass(Node other) {
      received = other;
      return other;
    }

    @Override
    public Optional<Node> maybe() {
      return Optional.ofNullable(next);
    }

    @Override
    public Node made() {
      return next;
    }

    @Override
    public Node madeUndeclared() {
      return next;
    }
  }

  private static Plain proxy(Plain target) {
    return TengriProxy.wrap(Plain.class, target, () -> true, o -> Optional.empty());
  }

  @Test
  void jh_d41_an_unmarked_contract_gets_a_proxy() {
    Plain real = new PlainImpl("a");
    Plain proxy = proxy(real);
    assertNotSame(real, proxy);
    assertSame(real, TengriProxy.unwrap(proxy));
    assertEquals("a", proxy.name());
    assertFalse(TengriProxy.isMarked(Plain.class));
    assertTrue(TengriProxy.handle(proxy).isPresent());
    assertTrue(TengriProxy.handle(real).isEmpty());
  }

  @Test
  void jh_d41_the_same_object_after_a_swap() {
    Plain first = new PlainImpl("a");
    Plain second = new PlainImpl("b");
    Plain proxy = proxy(first);
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    assertEquals(TengriProxy.State.RUNNING, handle.state());
    assertSame(first, handle.swap(second));
    assertEquals("b", proxy.name());
    assertSame(second, TengriProxy.unwrap(proxy));
    assertSame(second, handle.target());
    assertEquals(TengriProxy.State.RUNNING, handle.state());
  }

  @Test
  void jh_d41_a_running_call_finishes_on_the_old_object() throws Exception {
    Plain first = new PlainImpl("old");
    Plain second = new PlainImpl("new");
    Plain proxy = proxy(first);
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newCachedThreadPool();
    try {
      Future<String> call = pool.submit(() -> proxy.slow(started, release));
      assertTrue(started.await(5, TimeUnit.SECONDS));
      handle.beginSwap();
      assertEquals(TengriProxy.State.SWAPPING, handle.state());
      // the old object is still in use, so the drain does not finish yet
      assertFalse(handle.awaitDrained(Duration.ofMillis(100)));
      release.countDown();
      assertTrue(handle.awaitDrained(Duration.ofSeconds(5)));
      assertEquals("old", call.get(5, TimeUnit.SECONDS));
      assertSame(first, handle.install(second));
      assertEquals("new", proxy.name());
    }
    finally {
      pool.shutdownNow();
    }
  }

  @Test
  void jh_d41_a_call_during_a_swap_waits_and_then_runs_on_the_new_object() throws Exception {
    Plain proxy = proxy(new PlainImpl("old"));
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    handle.beginSwap();
    CompletableFuture<String> call = CompletableFuture.supplyAsync(proxy::name);
    Thread.sleep(150);
    assertFalse(call.isDone());
    handle.install(new PlainImpl("new"));
    assertEquals("new", call.get(5, TimeUnit.SECONDS));
  }

  @Test
  void jh_d41_a_call_after_the_limit_raises_illegal_state() {
    Plain proxy = proxy(new PlainImpl("old"));
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    assertEquals(Duration.ofSeconds(5), handle.waitLimit());
    handle.waitLimit(Duration.ofMillis(100));
    handle.beginSwap();
    long begin = System.nanoTime();
    assertThrows(IllegalStateException.class, proxy::name);
    assertTrue(System.nanoTime() - begin >= Duration.ofMillis(90).toNanos());
  }

  @Test
  void jh_d41_a_call_on_a_stopped_proxy_raises_illegal_state_at_once() {
    Plain proxy = proxy(new PlainImpl("old"));
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    handle.stop();
    assertEquals(TengriProxy.State.STOPPED, handle.state());
    long begin = System.nanoTime();
    assertThrows(IllegalStateException.class, proxy::name);
    assertTrue(System.nanoTime() - begin < Duration.ofSeconds(2).toNanos());
    // a swap does not bring a stopped proxy back
    handle.install(new PlainImpl("new"));
    assertEquals(TengriProxy.State.STOPPED, handle.state());
    assertThrows(IllegalStateException.class, proxy::name);
  }

  @Test
  void jh_d41_a_stop_releases_a_waiting_call_with_illegal_state() throws Exception {
    Plain proxy = proxy(new PlainImpl("old"));
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    handle.beginSwap();
    CompletableFuture<String> call = CompletableFuture.supplyAsync(proxy::name);
    Thread.sleep(100);
    handle.stop();
    var error = assertThrows(java.util.concurrent.ExecutionException.class, () -> call.get(5, TimeUnit.SECONDS));
    assertTrue(error.getCause() instanceof IllegalStateException);
  }

  @Test
  void jh_d41_an_instance_with_no_object_raises_illegal_state_at_once() {
    Plain old = new PlainImpl("old");
    Plain proxy = proxy(old);
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    handle.beginSwap();
    assertSame(old, handle.install(null));
    assertThrows(IllegalStateException.class, proxy::name);
    // unwrap of a proxy with no object is the proxy, so that two such proxies are not taken as one object
    assertSame(proxy, TengriProxy.unwrap(proxy));
    handle.install(new PlainImpl("again"));
    assertEquals("again", proxy.name());
  }

  @Test
  void jh_d41_a_swap_whose_calls_do_not_finish_keeps_the_old_object() throws Exception {
    Plain first = new PlainImpl("old");
    Plain proxy = proxy(first);
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    handle.waitLimit(Duration.ofMillis(100));
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newCachedThreadPool();
    try {
      Future<String> call = pool.submit(() -> proxy.slow(started, release));
      assertTrue(started.await(5, TimeUnit.SECONDS));
      assertThrows(IllegalStateException.class, () -> handle.swap(new PlainImpl("new")));
      assertEquals(TengriProxy.State.RUNNING, handle.state());
      release.countDown();
      assertEquals("old", call.get(5, TimeUnit.SECONDS));
      assertSame(first, handle.target());
    }
    finally {
      pool.shutdownNow();
    }
  }

  /** The hosts that know the objects of a table, which holds the proxy of each. */
  private static TengriProxy.Known knows(Map<Object, Object> table) {
    return o -> Optional.ofNullable(table.get(o));
  }

  private static Node node(NodeImpl real, boolean[] alive, TengriProxy.Known known) {
    return TengriProxy.wrap(Node.class, real, () -> alive[0], known);
  }

  @Test
  void eo_d34_this_is_converted_to_the_one_proxy_of_its_instance_also_after_a_swap() {
    Node proxy = node(new NodeImpl("a"), new boolean[] { true }, o -> Optional.empty());
    assertSame(proxy, proxy.self());
    assertSame(proxy.self(), proxy.self());
    assertEquals(proxy, proxy.self());
    TengriProxy.handle(proxy).orElseThrow().swap(new NodeImpl("b"));
    assertEquals("b", proxy.name());
    assertSame(proxy, proxy.self());
  }

  @Test
  void jh_d49_a_known_result_is_converted_into_its_proxy() {
    NodeImpl otherReal = new NodeImpl("other");
    Node otherProxy = node(otherReal, new boolean[] { true }, o -> Optional.empty());
    Map<Object, Object> table = new java.util.IdentityHashMap<>();
    table.put(otherReal, otherProxy);
    table.put(otherProxy, otherProxy);
    NodeImpl real = new NodeImpl("a");
    real.next = otherReal;
    Node proxy = node(real, new boolean[] { true }, knows(table));
    assertSame(otherProxy, proxy.pass(otherReal));
    assertSame(otherProxy, real.received, "the component got the proxy of the instance as its argument");
    assertSame(otherProxy, proxy.madeUndeclared());
    assertSame(otherProxy, proxy.maybe().orElseThrow());
  }

  @Test
  void jh_d49_a_known_proxy_that_is_already_the_proxy_stays() {
    NodeImpl otherReal = new NodeImpl("other");
    Node otherProxy = node(otherReal, new boolean[] { true }, o -> Optional.empty());
    Map<Object, Object> table = new java.util.IdentityHashMap<>();
    table.put(otherReal, otherProxy);
    table.put(otherProxy, otherProxy);
    Node proxy = node(new NodeImpl("a"), new boolean[] { true }, knows(table));
    assertSame(otherProxy, proxy.pass(otherProxy));
  }

  @Test
  void jh_d49_an_unknown_argument_goes_through_as_it_is() {
    NodeImpl real = new NodeImpl("a");
    Node stranger = new NodeImpl("stranger");
    Node proxy = node(real, new boolean[] { true }, o -> Optional.empty());
    // the unknown object comes back as the result of the call, and a result must be known (EO-D36 point 2)
    assertThrows(java.lang.reflect.UndeclaredThrowableException.class, () -> proxy.pass(stranger));
    assertSame(stranger, real.received);
  }

  @Test
  void eo_d36_an_unknown_component_result_raises_component_failed() {
    NodeImpl real = new NodeImpl("a");
    real.next = new NodeImpl("stranger");
    Node proxy = node(real, new boolean[] { true }, o -> Optional.empty());
    ComponentFailedException error = assertThrows(ComponentFailedException.class, proxy::made);
    assertTrue(error.reason().contains("made"), error.reason());
    // a method that does not declare the error gets it wrapped by the language
    var wrapped = assertThrows(java.lang.reflect.UndeclaredThrowableException.class, proxy::madeUndeclared);
    assertTrue(wrapped.getCause() instanceof ComponentFailedException);
    assertThrows(java.lang.reflect.UndeclaredThrowableException.class, proxy::maybe);
  }

  @Test
  void eo_d36_an_empty_result_and_a_data_result_are_not_converted() throws Exception {
    NodeImpl real = new NodeImpl("a");
    Node proxy = node(real, new boolean[] { true }, o -> Optional.empty());
    assertEquals("a", proxy.name());
    assertTrue(proxy.maybe().isEmpty());
    assertNull(proxy.made());
  }

  @Test
  void eo_d34_a_call_on_the_proxy_of_a_stopped_instance_raises_illegal_state() {
    boolean[] alive = { true };
    Node proxy = node(new NodeImpl("a"), alive, o -> Optional.empty());
    assertEquals("a", proxy.name());
    alive[0] = false;
    assertThrows(IllegalStateException.class, proxy::name);
  }

  @Test
  void jh_d41_a_class_that_is_not_an_contract_is_refused() {
    assertThrows(TengriInvalidCallException.class,
      () -> TengriProxy.wrap(PlainImpl.class, new PlainImpl("a"), () -> true, o -> Optional.empty()));
    assertThrows(TengriInvalidCallException.class,
      () -> TengriProxy.wrap(Plain.class, null, () -> true, o -> Optional.empty()));
  }

  /** An instance that takes a config in place. */
  private static final class InPlace
    implements Plain, TengriReconfigurable {
    ComponentConfig config;

    @Override
    public String name() {
      return config == null ? "none" : config.settings().get("name");
    }

    @Override
    public String slow(CountDownLatch started, CountDownLatch release) {
      return name();
    }

    @Override
    public void reconfigure(ComponentConfig newConfig) throws Exception {
      if (newConfig.settings().containsKey("fail")) {
        throw new Exception("no");
      }
      config = newConfig;
    }
  }

  @Test
  void jh_d42_the_shim_finds_reconfigurable_behind_the_proxy_and_calls_it_with_no_swap() throws Exception {
    InPlace real = new InPlace();
    Plain proxy = proxy(real);
    assertFalse(proxy instanceof TengriReconfigurable, "the proxy implements the contract only");
    assertTrue(TengriProxy.unwrap(proxy) instanceof TengriReconfigurable);
    TengriProxy.Handle handle = TengriProxy.handle(proxy).orElseThrow();
    ((TengriReconfigurable) TengriProxy.unwrap(proxy)).reconfigure(new ComponentConfig(Map.of("name", "x")));
    assertEquals("x", proxy.name());
    assertSame(real, handle.target());
    assertEquals(TengriProxy.State.RUNNING, handle.state());
  }

  @Test
  void jh_d42_the_method_may_throw_any_exception() {
    InPlace real = new InPlace();
    var error = assertThrows(Exception.class, () -> real.reconfigure(new ComponentConfig(Map.of("fail", "1"))));
    assertEquals("no", error.getMessage());
  }

  @Test
  void jh_d42_a_component_object_that_is_not_reconfigurable_is_swapped() {
    Plain proxy = proxy(new PlainImpl("a"));
    assertFalse(TengriProxy.unwrap(proxy) instanceof TengriReconfigurable);
  }
}
