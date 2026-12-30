package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.shim.ComponentConfig;

/**
 * An adapter class for the tests (JX-D3 point 2): a public constructor with the {@link ComponentConfig} of the instance.
 */
@Contract("com.diamondq.tengri.test.Tool")
public class SmallAdapter {

  private final ComponentConfig mConfig;

  /**
   * @param config the effective config of the instance
   */
  public SmallAdapter(ComponentConfig config) {
    mConfig = config;
  }

  /**
   * @param value a value
   * @return the value and the {@code label} entry of the config
   */
  public String ids(String value) {
    return value + "/" + mConfig.settings().get("label");
  }
}
