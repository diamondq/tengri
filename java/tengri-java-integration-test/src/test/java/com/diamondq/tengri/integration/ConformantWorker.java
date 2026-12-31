package com.diamondq.tengri.integration;

import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.shim.ComponentConfig;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A component that obeys every rule of the conformance test (JH-D67): it closes while a call runs, and stops nothing that
 * it did not start. The jar tests make a subclass in a component JAR and the embedded tests use it as it is, so that both
 * shims run the same code. The bad components of the tests extend it and break one rule.
 */
public class ConformantWorker
  implements Worker, TengriHandleAware, AutoCloseable {

  /** Counted down when a blocking call is inside the component. */
  public static volatile CountDownLatch entered = new CountDownLatch(1);

  /** A blocking call waits for it. */
  public static volatile CountDownLatch release = new CountDownLatch(1);

  /** The calls that are inside the component now. */
  protected final AtomicInteger inFlight = new AtomicInteger();

  /** The handle that the object was given. */
  protected volatile TengriHandle handle;

  /**
   * @param config the config, which is not used
   */
  public ConformantWorker(ComponentConfig config) {
  }

  /** Makes new latches. */
  public static void reset() {
    entered = new CountDownLatch(1);
    release = new CountDownLatch(1);
  }

  @Override
  public void attach(TengriHandle handle) {
    this.handle = handle;
  }

  @Override
  public String work(boolean block) {
    inFlight.incrementAndGet();
    try {
      if (block) {
        entered.countDown();
        await(release);
      }
      return "worked";
    }
    finally {
      inFlight.decrementAndGet();
    }
  }

  @Override
  public void close() {
  }

  /**
   * @param latch the latch to wait for, for 20 seconds at most
   */
  protected static void await(CountDownLatch latch) {
    try {
      latch.await(20, TimeUnit.SECONDS);
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
