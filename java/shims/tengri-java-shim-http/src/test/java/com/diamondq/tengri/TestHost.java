package com.diamondq.tengri;

import com.diamondq.tengri.shim.ShimConfig;

/**
 * Makes a Tengri object whose only shim is the one that a test gives, so that the host knows its instances
 * (EO-D34, JH-D49 point 1). It sits in this package because {@code shimForTest} is internal to the core API tests.
 */
public final class TestHost {

  private TestHost() {
  }

  /**
   * @param name the name of the shim
   * @param shim the shim, which the host attaches and configures
   * @param config the config of the shim
   * @return the Tengri object
   */
  public static Tengri host(String name, JavaShim shim, ShimConfig config) {
    return TengriImpl.builder().shimForTest(name, shim, config).build();
  }
}
