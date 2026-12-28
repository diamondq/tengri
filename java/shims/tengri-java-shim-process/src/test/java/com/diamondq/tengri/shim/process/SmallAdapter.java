package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.shim.PluginConfig;

/**
 * An adapter class for the tests (JX-D3 point 2): a public constructor with the {@link PluginConfig} of the instance.
 */
@TengriInterface("Tool")
public class SmallAdapter {

  private final PluginConfig mConfig;

  /**
   * @param config the effective config of the instance
   */
  public SmallAdapter(PluginConfig config) {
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
