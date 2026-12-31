package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.integration.DeclaredRig.Spec;
import com.diamondq.tengri.shim.ConfigInvalidException;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Rows 1, 2, 5, 6, 7, 8 and 12 of the matrix of P-C23 ("Direction on the tests") for the declared way of use (JT-D11,
 * EO-D42, ES-D37): the consumer is a component of a JAR whose manifest declares a config entry of kind {@code instance},
 * which the host fills before it starts the consumer. The provider is in the JAR shim or in the embedded shim, and the
 * rows of ownership use a maker in either shim.
 */
class DeclaredWayTest {

  static Stream<Arguments> pairs() {
    return Stream.of(Arguments.of("jar", "jar"), Arguments.of("embedded", "jar"), Arguments.of("jar", "embedded"),
      Arguments.of("embedded", "embedded"));
  }

  /** Runs a call on its own thread and tells which thread it is. */
  private static final class Caller<R> {

    final AtomicReference<Thread> thread = new AtomicReference<>();

    final Future<R> result;

    Caller(ExecutorService executor, Callable<R> call) {
      result = executor.submit(() -> {
        thread.set(Thread.currentThread());
        return call.call();
      });
    }

    /** Waits until the thread of the call waits with a timeout, as the wait for another caller's start does. */
    void awaitWaiting() throws InterruptedException {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while (System.nanoTime() < end) {
        Thread t = thread.get();
        if (t != null && t.getState() == Thread.State.TIMED_WAITING) {
          return;
        }
        Thread.sleep(10);
      }
      throw new AssertionError("The caller does not wait");
    }
  }

  private static InstanceEntry<Consumer> start(DeclaredRig rig, String id) {
    return rig.consumers().acquire(DeclaredRig.componentOf(id), StartPolicy.ALWAYS).orElseThrow();
  }

  private static InstanceEntry<Maker> newMaker(DeclaredRig rig, String shim) {
    return rig.makers().acquire(DeclaredRig.componentOf(shim + "-maker"), StartPolicy.ALWAYS).orElseThrow();
  }

  // ---- row 1: find and call ----

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_eo_d42_row_1_the_host_fills_the_entry_and_the_consumer_calls_the_provider(String shim,
    @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(shim), null))) {
      InstanceEntry<Consumer> consumer = start(rig, "c1");
      InstanceEntry<Greeter> provider = rig.greeters().find(DeclaredRig.originOf(shim)).get(0);
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf(shim)).size(), "the host started the provider");
      assertEquals(provider.ref().instanceId(), consumer.instance().dependencyId());
      assertEquals(shim.equals("jar") ? "uses from the jar" : "uses from the host", consumer.instance().use());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_es_d37_row_1_a_shared_entry_takes_the_running_instance_and_a_not_shared_one_makes_a_new_one(String shim,
    @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("shared", DeclaredRig.originOf(shim), true),
      Spec.of("own", DeclaredRig.originOf(shim), false), Spec.of("absent", DeclaredRig.originOf(shim), null))) {
      InstanceEntry<Greeter> running = rig.greeters().acquire(DeclaredRig.originOf(shim), StartPolicy.ALWAYS).orElseThrow();
      assertEquals(running.ref().instanceId(), start(rig, "shared").instance().dependencyId());
      assertEquals(running.ref().instanceId(), start(rig, "absent").instance().dependencyId());
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf(shim)).size());
      String own = start(rig, "own").instance().dependencyId();
      assertNotEquals(running.ref().instanceId(), own);
      assertEquals(2, rig.greeters().find(DeclaredRig.originOf(shim)).size());
    }
  }

  // ---- row 2: none matches ----

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_eo_d42_row_2_a_missing_provider_is_config_invalid_and_names_the_entry(String shim, @TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf("nobody-" + shim), null))) {
      TengriException failure = assertThrows(TengriException.class, () -> start(rig, "c1"));
      ConfigInvalidException invalid = null;
      for (Throwable each = failure; each != null; each = each.getCause()) {
        if (each instanceof ConfigInvalidException found) {
          invalid = found;
        }
      }
      assertTrue(invalid != null, "a ConfigInvalid is in the causes: " + chainOf(failure));
      assertEquals("dep", invalid.entry());
      assertTrue(rig.consumers().find("").isEmpty(), "the consumer did not start");
      assertTrue(rig.greeters().find("").isEmpty());
    }
  }

  // ---- row 5: two threads ----

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_eo_d42_row_5_two_consumers_that_start_at_once_share_one_provider(String shim, @TempDir Path folder)
    throws Exception {
    String slow = "slow-" + shim;
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(slow), null),
      Spec.of("c2", DeclaredRig.originOf(slow), null))) {
      ExecutorService executor = Executors.newFixedThreadPool(2);
      try {
        Caller<InstanceEntry<Consumer>> first = new Caller<>(executor, () -> start(rig, "c1"));
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        Caller<InstanceEntry<Consumer>> second = new Caller<>(executor, () -> start(rig, "c2"));
        second.awaitWaiting();
        Gate.release.countDown();
        InstanceEntry<Consumer> a = first.result.get(10, TimeUnit.SECONDS);
        InstanceEntry<Consumer> b = second.result.get(10, TimeUnit.SECONDS);
        assertEquals(a.instance().dependencyId(), b.instance().dependencyId());
        assertEquals(1, Gate.CONSTRUCTED.get(), "one constructor ran");
        assertEquals(1, rig.greeters().find(DeclaredRig.originOf(slow)).size());
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  // ---- row 12: a slow provider and the limit ----

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_jh_d52_row_12_a_slow_provider_of_a_declared_entry_does_not_block_find(String shim, @TempDir Path folder)
    throws Exception {
    String slow = "slow-" + shim;
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(slow), null))) {
      ExecutorService executor = Executors.newFixedThreadPool(1);
      try {
        Caller<InstanceEntry<Consumer>> start = new Caller<>(executor, () -> start(rig, "c1"));
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
          assertTrue(rig.greeters().find("").isEmpty(), "a reserved instance is not listed");
          assertTrue(rig.consumers().find("").isEmpty());
          assertTrue(rig.greeters().acquire(DeclaredRig.originOf(slow), StartPolicy.NEVER).isEmpty());
        });
        Gate.release.countDown();
        assertEquals("uses slow", start.result.get(10, TimeUnit.SECONDS).instance().use());
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_eo_d40_row_12_the_wait_of_a_declared_entry_for_another_start_ends_at_the_limit(String shim,
    @TempDir Path folder) throws Exception {
    String slow = "slow-" + shim;
    try (DeclaredRig rig = new DeclaredRig(folder, Duration.ofMillis(400), Spec.of("c1", DeclaredRig.originOf(slow), null),
      Spec.of("c2", DeclaredRig.originOf(slow), null))) {
      ExecutorService executor = Executors.newFixedThreadPool(1);
      try {
        Caller<InstanceEntry<Consumer>> first = new Caller<>(executor, () -> start(rig, "c1"));
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        long began = System.nanoTime();
        TengriException failure = assertThrows(TengriException.class, () -> start(rig, "c2"));
        long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
        assertTrue(took >= 350 && took < 5000, "the wait ended at the limit, after " + took + " ms");
        assertTrue(chainOf(failure).contains("did not finish within"), chainOf(failure));
        assertTrue(rig.consumers().find("").isEmpty(), "the second consumer did not start");
        Gate.release.countDown();
        first.result.get(10, TimeUnit.SECONDS);
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  // ---- row 8: a declared cycle ----

  @org.junit.jupiter.api.Test
  void jt_d11_eo_d40_row_8_a_declared_cycle_is_a_failure_that_names_the_chain(@TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.ofConsumer("a", DeclaredRig.componentOf("b")),
      Spec.ofConsumer("b", DeclaredRig.componentOf("a")))) {
      TengriException failure = assertThrows(TengriException.class, () -> start(rig, "a"));
      assertTrue(chainOf(failure).contains("jar:a -> jar:b -> jar:a"), chainOf(failure));
      assertTrue(rig.consumers().find("").isEmpty(), "neither consumer is left");
      // no reservation is left either: the same request fails in the same way
      TengriException again = assertThrows(TengriException.class, () -> start(rig, "b"));
      assertTrue(chainOf(again).contains("jar:b -> jar:a -> jar:b"), chainOf(again));
    }
  }

  // ---- row 6: ownership ----

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jt_d11_eo_d41_row_6_a_consumer_cannot_stop_or_reconfigure_the_provider_that_the_host_started(String shim,
    @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(shim), null))) {
      Consumer consumer = start(rig, "c1").instance();
      assertThrows(TengriInvalidCallException.class, consumer::stopDependency);
      assertThrows(TengriInvalidCallException.class, consumer::reconfigureDependency);
      assertThrows(TengriInvalidCallException.class, consumer::handOverDependency);
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf(shim)).size(), "the provider still runs");
      assertEquals("uses " + (shim.equals("jar") ? "from the jar" : "from the host"), consumer.use());
      rig.greeters().stop(rig.greeters().find(DeclaredRig.originOf(shim)).get(0));
      assertTrue(rig.greeters().find(DeclaredRig.originOf(shim)).isEmpty(), "the host stops it");
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void jt_d11_eo_d41_row_6_a_consumer_cannot_stop_a_provider_that_another_handle_made(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(greeter), null))) {
      Maker creator = newMaker(rig, maker).instance();
      Greeter made = creator.make(DeclaredRig.originOf(greeter));
      InstanceEntry<Consumer> consumer = start(rig, "c1");
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf(greeter)).size(), "the consumer took the one that was made");
      assertThrows(TengriInvalidCallException.class, () -> consumer.instance().stopDependency());
      assertThrows(TengriInvalidCallException.class, () -> consumer.instance().reconfigureDependency());
      // the stop of the consumer does not stop the provider, and the creator may stop it
      rig.consumers().stop(consumer);
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf(greeter)).size());
      creator.reconfigure(made);
      creator.stop(made);
      assertTrue(rig.greeters().find(DeclaredRig.originOf(greeter)).isEmpty());
    }
  }

  // ---- row 7: a hand-over ----

  @ParameterizedTest
  @MethodSource("pairs")
  void jt_d11_eo_d41_row_7_a_consumer_stops_and_reconfigures_a_provider_that_was_handed_over(String maker,
    String greeter, @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(greeter), null))) {
      Maker creator = newMaker(rig, maker).instance();
      creator.makeAndHandOver(DeclaredRig.originOf(greeter));
      Consumer holder = start(rig, "c1").instance();
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf(greeter)).size(), "the holder took the handed over one");
      holder.reconfigureDependency();
      holder.stopDependency();
      assertTrue(rig.greeters().find(DeclaredRig.originOf(greeter)).isEmpty(), "the holder stopped it");
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void jt_d11_eo_d41_row_7_a_hand_over_after_the_fact_lets_a_consumer_stop_the_provider(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf(greeter), null))) {
      Maker creator = newMaker(rig, maker).instance();
      Greeter kept = creator.make(DeclaredRig.originOf(greeter));
      Consumer holder = start(rig, "c1").instance();
      assertThrows(TengriInvalidCallException.class, holder::stopDependency);
      creator.handOver(kept);
      holder.stopDependency();
      assertTrue(rig.greeters().find(DeclaredRig.originOf(greeter)).isEmpty());
    }
  }

  /** The messages of an error and of its causes, joined: EO-D39 point 3 wraps the first failure in one error. */
  private static String chainOf(Throwable error) {
    StringBuilder result = new StringBuilder();
    for (Throwable each = error; each != null; each = each.getCause()) {
      result.append(each.getMessage()).append(" / ");
    }
    return result.toString();
  }
}
