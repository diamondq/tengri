package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.test.ComponentConformanceTest;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

/**
 * JH-D67: each check of the conformance test passes on a component that obeys the rule and fails on one that breaks it. The
 * checks are run by hand, one at a time, so that a skipped check counts as a failure here.
 */
class ConformanceChecksTest {

  private static final List<String> CHECKS = List.of("badConfigIsConfigInvalid", "proxyAndInstanceIdStayAcrossRestart",
    "proxyAndInstanceIdStayAcrossReconfigure", "restartWorksWithARunningCall", "failedRestartRemovesTheInstance",
    "callAfterStopFails", "handleStopsOnlyWhatItStarted", "dependencyGivesTheProxyOfADeclaredEntry");

  /** Runs one check on a component and gives what it threw, or null when it passed. */
  private static Throwable run(ComponentConformanceTest<?> test, String check) {
    try {
      ComponentConformanceTest.class.getMethod(check).invoke(test);
      return null;
    }
    catch (InvocationTargetException e) {
      return e.getCause();
    }
    catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void fails(ComponentConformanceTest<?> test, String check) {
    Throwable thrown = run(test, check);
    org.junit.jupiter.api.Assertions.assertNotNull(thrown, check + " must fail on the broken component");
    org.junit.jupiter.api.Assertions.assertFalse(thrown instanceof TestAbortedException,
      check + " was skipped, not failed: " + thrown.getMessage());
  }

  @Test
  void jh_d67_every_check_passes_on_a_component_that_obeys_the_rules() {
    for (String check : CHECKS) {
      Throwable thrown = run(new WorkerConformance() {
      }, check);
      org.junit.jupiter.api.Assertions.assertNull(thrown, check + " failed or was skipped: " + thrown);
    }
  }

  @Test
  void jh_d67_a_bad_config_that_the_host_accepts_fails_the_config_check() {
    // the component declares no entry, so the host cannot refuse the config
    fails(new WorkerConformance() {

      @Override
      protected List<com.diamondq.tengri.common.ConfigEntryDescription> entries() {
        return List.of();
      }
    }, "badConfigIsConfigInvalid");
  }

  private static Map<String, SpoofHost.Override> replacingTheProxy() {
    boolean[] touched = new boolean[1];
    Worker other = (Worker) Proxy.newProxyInstance(Worker.class.getClassLoader(), new Class<?>[] {Worker.class},
      (self, method, args) -> "other");
    Function<Object[], Object> touch = a -> {
      touched[0] = true;
      return null;
    };
    return Map.of("restart", (f, a) -> {
      f.restart((InstanceEntry<Object>) a[0]);
      return touch.apply(a);
    }, "reconfigure", (f, a) -> {
      f.reconfigure((InstanceEntry<Object>) a[0], (ComponentConfig) a[1]);
      return touch.apply(a);
    }, "find", (f, a) -> {
      List<InstanceEntry<Object>> found = f.find((String) a[0]);
      if (!touched[0]) return found;
      List<InstanceEntry<Object>> swapped = new ArrayList<>();
      for (InstanceEntry<Object> e : found)
        swapped.add(new InstanceEntry<>(e.ref(), other));
      return swapped;
    });
  }

  private static WorkerConformance spoofed(Map<String, SpoofHost.Override> overrides) {
    return new WorkerConformance() {

      @Override
      protected Tengri open(Function<ComponentConfig, Object> factory, List<EmbeddedComponent> extra) {
        return SpoofHost.over(super.open(factory, extra), Worker.class, overrides);
      }
    };
  }

  @Test
  void jh_d67_a_host_that_changes_the_proxy_fails_the_restart_and_reconfigure_checks() {
    fails(spoofed(replacingTheProxy()), "proxyAndInstanceIdStayAcrossRestart");
    fails(spoofed(replacingTheProxy()), "proxyAndInstanceIdStayAcrossReconfigure");
  }

  @Test
  void jh_d67_a_close_that_waits_for_a_running_call_fails_the_restart_with_a_running_call_check() {
    fails(new WorkerConformance() {

      @Override
      protected Worker create(ComponentConfig config) {
        return new ConformantWorker(config) {

          @Override
          public void close() {
            // breaks EO-D44 point 2: close() must work while a call runs
            for (int i = 0; i < 200 && inFlight.get() > 0; i++) {
              try {
                Thread.sleep(50);
              }
              catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
              }
            }
          }
        };
      }
    }, "restartWorksWithARunningCall");
  }

  @Test
  void jh_d67_a_failed_restart_that_leaves_the_instance_fails_the_failed_restart_check() {
    List<InstanceEntry<Object>> stale = new ArrayList<>();
    fails(spoofed(Map.of("restart", (f, a) -> {
      try {
        f.restart((InstanceEntry<Object>) a[0]);
      }
      catch (TengriException e) {
        stale.add((InstanceEntry<Object>) a[0]);
        throw e;
      }
      return null;
    }, "find", (f, a) -> {
      List<InstanceEntry<Object>> found = new ArrayList<>(f.find((String) a[0]));
      found.addAll(stale);
      return found;
    })), "failedRestartRemovesTheInstance");
  }

  @Test
  void jh_d67_a_host_that_keeps_a_stopped_proxy_working_fails_the_call_after_stop_check() {
    fails(spoofed(Map.of("stop", (f, a) -> null)), "callAfterStopFails");
  }

  @Test
  void jh_d67_a_component_that_stops_an_instance_it_did_not_start_fails_the_handle_check() {
    Tengri[] hostOf = new Tengri[1];
    fails(new WorkerConformance() {

      @Override
      protected Tengri open(Function<ComponentConfig, Object> factory, List<EmbeddedComponent> extra) {
        hostOf[0] = super.open(factory, extra);
        return hostOf[0];
      }

      @Override
      protected Worker create(ComponentConfig config) {
        return new ConformantWorker(config) {

          private boolean closing;

          @Override
          public void close() {
            // breaks EO-D41 point 1: it stops the instances of the host
            if (closing) return;
            closing = true;
            com.diamondq.tengri.ComponentFinder<Worker> finder = hostOf[0].finder(Worker.class);
            for (InstanceEntry<Worker> e : finder.find(""))
              assertDoesNotThrow(() -> finder.stop(e));
          }
        };
      }
    }, "handleStopsOnlyWhatItStarted");
  }

  @Test
  void jh_d67_a_dependency_that_the_component_does_not_declare_fails_the_dependency_check() {
    fails(new WorkerConformance() {

      @Override
      protected Dependency dependency() {
        Dependency good = super.dependency();
        return new Dependency("other-entry", good.contract(), good.provider());
      }
    }, "dependencyGivesTheProxyOfADeclaredEntry");
  }

  @Test
  void jh_d67_a_check_that_the_component_cannot_run_is_skipped_not_passed() {
    // a component with no running call and no dependency skips those checks: the run is not a pass
    WorkerConformance none = new WorkerConformance() {

      @Override
      protected RunningCall<Worker> runningCall() {
        return null;
      }

      @Override
      protected Dependency dependency() {
        return null;
      }
    };
    assertThrows(TestAbortedException.class, () -> {
      try {
        ComponentConformanceTest.class.getMethod("restartWorksWithARunningCall").invoke(none);
      }
      catch (InvocationTargetException e) {
        throw e.getCause();
      }
    });
    assertThrows(TestAbortedException.class, () -> {
      try {
        ComponentConformanceTest.class.getMethod("dependencyGivesTheProxyOfADeclaredEntry").invoke(none);
      }
      catch (InvocationTargetException e) {
        throw e.getCause();
      }
    });
  }
}
