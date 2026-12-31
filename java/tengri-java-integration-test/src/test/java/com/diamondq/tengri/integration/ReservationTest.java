package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.shim.ComponentConfig;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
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
 * Rows 5, 8 and 12 of the matrix of P-C23 ("Direction on the tests") for the imperative way of use: two callers of
 * {@code IF_NONE} get one instance, a slow start or a slow {@code close()} does not block a {@code find}, the wait for
 * the start of another caller ends at the limit, and the cycles (EO-D40, JH-D52, JH-D57). The declared way of use is
 * in {@code DeclaredWayTest}.
 */
class ReservationTest {

  private static final Duration LONG = Duration.ofSeconds(20);

  static Stream<Arguments> pairs() {
    return Stream.of(Arguments.of("jar", "jar"), Arguments.of("embedded", "jar"), Arguments.of("jar", "embedded"),
      Arguments.of("embedded", "embedded"));
  }

  /** Runs a call on its own thread and tells which thread it is. */
  private static final class Caller<R> {

    final AtomicReference<Thread> thread = new AtomicReference<>();

    final Future<R> result;

    Caller(ExecutorService executor, java.util.concurrent.Callable<R> call) {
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

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void eo_d40_two_callers_of_if_none_get_one_instance(String shim, @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      ExecutorService executor = Executors.newFixedThreadPool(2);
      try {
        String filter = ReservationRig.filterOf("slow-" + shim);
        Caller<Optional<InstanceEntry<Greeter>>> first =
          new Caller<>(executor, () -> rig.greeters().acquire(filter, StartPolicy.IF_NONE));
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        Caller<Optional<InstanceEntry<Greeter>>> second =
          new Caller<>(executor, () -> rig.greeters().acquire(filter, StartPolicy.IF_NONE));
        second.awaitWaiting();
        Gate.release.countDown();
        InstanceEntry<Greeter> a = first.result.get(10, TimeUnit.SECONDS).orElseThrow();
        InstanceEntry<Greeter> b = second.result.get(10, TimeUnit.SECONDS).orElseThrow();
        assertEquals(a.ref().instanceId(), b.ref().instanceId());
        assertEquals(1, Gate.CONSTRUCTED.get(), "one constructor ran");
        assertEquals(1, rig.greeters().find(filter).size());
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void eo_d40_a_slow_start_does_not_block_find_and_its_instance_is_not_listed_before_it_returns(String shim,
    @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      ExecutorService executor = Executors.newFixedThreadPool(1);
      try {
        String filter = ReservationRig.filterOf("slow-" + shim);
        Caller<Optional<InstanceEntry<Greeter>>> start =
          new Caller<>(executor, () -> rig.greeters().acquire(filter, StartPolicy.ALWAYS));
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        // jh_d52 point 1: no lock of the shim is held while the constructor runs
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
          assertTrue(rig.greeters().find(filter).isEmpty(), "a reserved instance is not listed");
          assertTrue(rig.greeters().find("").isEmpty());
          assertFalse(rig.greeters().acquire(filter, StartPolicy.NEVER).isPresent());
        });
        Gate.release.countDown();
        start.result.get(10, TimeUnit.SECONDS).orElseThrow();
        assertEquals(1, rig.greeters().find(filter).size());
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jh_d52_a_slow_close_and_a_slow_reconfigure_do_not_block_find(String shim, @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      ExecutorService executor = Executors.newFixedThreadPool(2);
      try {
        String filter = ReservationRig.filterOf("slow-" + shim);
        Gate.release.countDown();
        InstanceEntry<Greeter> entry = rig.greeters().acquire(filter, StartPolicy.ALWAYS).orElseThrow();
        // the reconfigure makes a new object: its constructor runs outside the lock
        Gate.reset();
        // the close() of the old object passes in this step
        Gate.closeRelease.countDown();
        Caller<Boolean> reconfigure = new Caller<>(executor, () -> {
          rig.greeters().reconfigure(entry, new ComponentConfig(Map.of()));
          return true;
        });
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
          assertEquals(1, rig.greeters().find(filter).size());
        });
        Gate.release.countDown();
        assertTrue(reconfigure.result.get(10, TimeUnit.SECONDS));
        // the stop closes the object: its close() runs outside the lock
        Gate.closeEntered = new java.util.concurrent.CountDownLatch(1);
        Gate.closeRelease = new java.util.concurrent.CountDownLatch(1);
        Caller<Boolean> stop = new Caller<>(executor, () -> {
          rig.greeters().stop(entry);
          return true;
        });
        assertTrue(Gate.closeEntered.await(10, TimeUnit.SECONDS));
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
          rig.greeters().find(filter);
        });
        Gate.closeRelease.countDown();
        assertTrue(stop.result.get(10, TimeUnit.SECONDS));
        assertTrue(rig.greeters().find(filter).isEmpty());
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void eo_d40_the_wait_for_another_start_ends_at_the_limit(String shim, @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, Duration.ofMillis(400))) {
      ExecutorService executor = Executors.newFixedThreadPool(1);
      try {
        String filter = ReservationRig.filterOf("slow-" + shim);
        Caller<Optional<InstanceEntry<Greeter>>> start =
          new Caller<>(executor, () -> rig.greeters().acquire(filter, StartPolicy.IF_NONE));
        assertTrue(Gate.entered.await(10, TimeUnit.SECONDS));
        long began = System.nanoTime();
        TengriException failure =
          assertThrows(TengriException.class, () -> rig.greeters().acquire(filter, StartPolicy.IF_NONE));
        long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
        assertTrue(took >= 350 && took < 5000, "the wait ended at the limit, after " + took + " ms");
        assertTrue(chainOf(failure).contains("did not finish within"), chainOf(failure));
        Gate.release.countDown();
        start.result.get(10, TimeUnit.SECONDS).orElseThrow();
      }
      finally {
        executor.shutdownNow();
      }
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d40_a_cycle_in_a_start_is_a_failure_that_names_the_chain(String first, String second, @TempDir Path folder)
    throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      String a = "cyc-" + first + "-1";
      String b = "cyc-" + second + "-2";
      ComponentConfig config =
        new ComponentConfig(Map.of("wants", ReservationRig.filterOf(b) + ";" + ReservationRig.filterOf(a)));
      assertThrows(TengriException.class,
        () -> rig.greeters().acquire(ReservationRig.filterOf(a), StartPolicy.ALWAYS, config));
      // the component that asked for the first one again got the failure of the cycle, which names the chain
      String chain = first + ":" + a + " -> " + second + ":" + b + " -> " + first + ":" + a;
      assertTrue(chainOf(Cyc.FAILURES.get(0)).contains(chain), chainOf(Cyc.FAILURES.get(0)));
      assertTrue(rig.greeters().find("").isEmpty(), "no instance of the failed starts is left");
      // no reservation is left either: a start of the same component works now
      assertThrows(TengriException.class,
        () -> rig.greeters().acquire(ReservationRig.filterOf(a), StartPolicy.ALWAYS, config));
      assertTrue(rig.greeters().acquire(ReservationRig.filterOf(a), StartPolicy.ALWAYS).isPresent());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void eo_d40_always_of_the_component_itself_in_its_own_start_is_refused(String shim, @TempDir Path folder)
    throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      String a = "cyc-" + shim + "-1";
      ComponentConfig config =
        new ComponentConfig(Map.of("wants", ReservationRig.filterOf(a), "policy", "ALWAYS"));
      assertThrows(TengriException.class,
        () -> rig.greeters().acquire(ReservationRig.filterOf(a), StartPolicy.ALWAYS, config));
      String chain = shim + ":" + a + " -> " + shim + ":" + a;
      assertTrue(chainOf(Cyc.FAILURES.get(0)).contains(chain), chainOf(Cyc.FAILURES.get(0)));
      assertTrue(rig.greeters().find("").isEmpty());
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d40_a_lazy_cycle_works(String first, String second, @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      String a = "lazy-" + first + "-1";
      String b = "lazy-" + second + "-2";
      ComponentFinder<Greeter> greeters = rig.greeters();
      InstanceEntry<Greeter> lazyA = greeters.acquire(ReservationRig.filterOf(a), StartPolicy.ALWAYS,
        new ComponentConfig(Map.of("name", "a", "wants", ReservationRig.filterOf(b)))).orElseThrow();
      greeters.acquire(ReservationRig.filterOf(b), StartPolicy.ALWAYS,
        new ComponentConfig(Map.of("name", "b", "wants", ReservationRig.filterOf(a)))).orElseThrow();
      assertEquals("a>b>a>end", lazyA.instance().greet());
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
