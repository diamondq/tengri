package com.diamondq.tengri.integration;

import com.diamondq.tengri.shim.ComponentConfig;

/**
 * A greeter whose constructor and {@code close()} wait on the {@link Gate} (JH-D52). The jar tests make a subclass in a
 * component JAR, and the embedded tests use it as it is.
 */
public class SlowGreeter
  implements Greeter, AutoCloseable {

  /**
   * @param config the config, which is not used
   */
  public SlowGreeter(ComponentConfig config) {
    Gate.passConstructor();
  }

  @Override
  public String greet() {
    return "slow";
  }

  @Override
  public void close() {
    Gate.passClose();
  }
}
