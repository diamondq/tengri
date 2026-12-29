package com.diamondq.tengri.shim.http;

/**
 * An adapter class with no constructor that takes the {@code ComponentConfig}, so the shim cannot make it (JP-D7 point 3).
 */
public final class NoConfigAdapter
  extends DirectAdapter {

  /** Makes the adapter with no config. */
  public NoConfigAdapter() {
    super(null);
  }
}
