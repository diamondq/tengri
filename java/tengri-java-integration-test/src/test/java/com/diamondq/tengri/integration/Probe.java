package com.diamondq.tengri.integration;

import java.util.ArrayList;
import java.util.List;

/**
 * Records the thread context class loader that component code sees (JH-D55 point 4). Public, because a component JAR
 * of a test reaches it through the host class path.
 */
public final class Probe {

  /** The loaders that were seen, in order. */
  public static final List<ClassLoader> SEEN = new ArrayList<>();

  private Probe() {
  }

  /** Records the context class loader of the calling thread. */
  public static synchronized void see() {
    SEEN.add(Thread.currentThread().getContextClassLoader());
  }

  /** Forgets what was seen. */
  public static synchronized void reset() {
    SEEN.clear();
  }
}
