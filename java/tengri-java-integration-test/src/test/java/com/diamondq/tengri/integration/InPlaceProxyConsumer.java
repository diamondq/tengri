package com.diamondq.tengri.integration;

import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.ComponentConfig;

/** A {@link ProxyConsumer} that takes a new config in place, so that {@code attach} is not called again (JH-D51 point 3). */
public class InPlaceProxyConsumer
  extends ProxyConsumer
  implements TengriReconfigurable {

  /**
   * @param config the config, with the entry {@code dep}
   */
  public InPlaceProxyConsumer(ComponentConfig config) {
    super(config);
  }

  @Override
  public void reconfigure(ComponentConfig config) {
  }
}
