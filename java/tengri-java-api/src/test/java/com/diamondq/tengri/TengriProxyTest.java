package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import java.time.Duration;
import java.util.Map;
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

  /** A marked contract. */
  @ReturnsInstance
  interface Node {
    String name();

    Node self();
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
  }

  private static Plain proxy(Plain target) {
    return TengriProxy.wrap(Plain.class, target, () -> true, (m, p) -> p);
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

  @Test
  void jh_d41_a_component_that_returns_itself_after_a_swap_is_not_made_a_child() {
    InstanceRef[] instance = { new InstanceRef("i1", new ComponentRef("p", "com.diamondq.tengri.test.Node"), Map.of(), null) };
    InstanceChildren children = new InstanceChildren(() -> null, () -> "child");
    Node first = new NodeImpl("a");
    Node proxy = children.wrap(Node.class, first, () -> instance[0]);
    assertSame(proxy, proxy.self());
    Node second = new NodeImpl("b");
    TengriProxy.handle(proxy).orElseThrow().swap(second);
    assertEquals("b", proxy.name());
    assertSame(proxy, proxy.self());
    assertTrue(children.running().isEmpty());
  }

  @Test
  void jh_d41_a_stopped_instance_raises_illegal_state() {
    InstanceRef[] instance = { new InstanceRef("i1", new ComponentRef("p", "com.diamondq.tengri.test.Node"), Map.of(), null) };
    InstanceChildren children = new InstanceChildren(() -> null, () -> "child");
    Node proxy = children.wrap(Node.class, new NodeImpl("a"), () -> instance[0]);
    assertEquals("a", proxy.name());
    instance[0] = null;
    assertThrows(IllegalStateException.class, proxy::name);
  }

  @Test
  void jh_d41_a_class_that_is_not_an_contract_is_refused() {
    assertThrows(TengriInvalidCallException.class,
      () -> TengriProxy.wrap(PlainImpl.class, new PlainImpl("a"), () -> true, (m, p) -> p));
    assertThrows(TengriInvalidCallException.class, () -> TengriProxy.wrap(Plain.class, null, () -> true, (m, p) -> p));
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
