package com.diamondq.tengri.integration;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.test.ComponentConformanceTest;
import java.util.List;
import java.util.Map;

/**
 * The conformance test of a {@link Worker} that runs as an embedded component (JH-D67): it declares a required entry
 * {@code name} and an optional {@code instance} entry {@code dep} for a {@link Greeter}. The subclasses of the tests change
 * the component or the host to break a rule. The name does not end in {@code Test}, so that only the concrete tests run.
 */
abstract class WorkerConformance
  extends ComponentConformanceTest<Worker> {

  static final String GREETER_ID = "com.diamondq.tengri.test.Greeter";

  @Override
  protected Class<Worker> contract() {
    return Worker.class;
  }

  @Override
  protected Worker create(ComponentConfig config) {
    return new ConformantWorker(config);
  }

  @Override
  protected ComponentConfig validConfig() {
    return new ComponentConfig(Map.of("name", "one"));
  }

  @Override
  protected void call(Worker instance) {
    instance.work(false);
  }

  @Override
  protected List<ConfigEntryDescription> entries() {
    return List.of(new ConfigEntryDescription("name", "The name", ConfigEntryKind.text, true, false, null, null, null, null),
      new ConfigEntryDescription("dep", "A provider", ConfigEntryKind.instance, false, false, null, GREETER_ID, null,
        null));
  }

  @Override
  protected RunningCall<Worker> runningCall() {
    ConformantWorker.reset();
    java.util.concurrent.CountDownLatch entered = ConformantWorker.entered;
    java.util.concurrent.CountDownLatch release = ConformantWorker.release;
    return new RunningCall<>() {

      @Override
      public void call(Worker instance) {
        instance.work(true);
      }

      @Override
      public boolean awaitStarted(long timeoutMillis) throws InterruptedException {
        return entered.await(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
      }

      @Override
      public void release() {
        release.countDown();
      }
    };
  }

  @Override
  protected Dependency dependency() {
    return new Dependency("dep", Greeter.class, EmbeddedComponent.of("provider", Greeter.class, null, null, false, true,
      config -> new Greeter() {

        @Override
        public String greet() {
          return "provided";
        }
      }));
  }
}
