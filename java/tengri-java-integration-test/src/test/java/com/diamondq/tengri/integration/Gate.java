package com.diamondq.tengri.integration;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The latches of the slow components of the tests (JH-D52): a constructor or a {@code close()} that stops until the test
 * releases it. The class is on the class path of the test, so a component JAR reaches it through its parent loader.
 */
public final class Gate {

  /** Counted down when a constructor has been entered. */
  public static volatile CountDownLatch entered = new CountDownLatch(1);

  /** The constructors wait for it. */
  public static volatile CountDownLatch release = new CountDownLatch(1);

  /** Counted down when a {@code close()} has been entered. */
  public static volatile CountDownLatch closeEntered = new CountDownLatch(1);

  /** The {@code close()} calls wait for it. */
  public static volatile CountDownLatch closeRelease = new CountDownLatch(1);

  /** The number of constructors that were entered. */
  public static final AtomicInteger CONSTRUCTED = new AtomicInteger();

  private Gate() {
  }

  /** Makes new latches and clears the count. */
  public static void reset() {
    entered = new CountDownLatch(1);
    release = new CountDownLatch(1);
    closeEntered = new CountDownLatch(1);
    closeRelease = new CountDownLatch(1);
    CONSTRUCTED.set(0);
  }

  /** The body of a slow constructor. */
  public static void passConstructor() {
    CONSTRUCTED.incrementAndGet();
    entered.countDown();
    await(release);
  }

  /** The body of a slow {@code close()}. */
  public static void passClose() {
    closeEntered.countDown();
    await(closeRelease);
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(20, TimeUnit.SECONDS);
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
