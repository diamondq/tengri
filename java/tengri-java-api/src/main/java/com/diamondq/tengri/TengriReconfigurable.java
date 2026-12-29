package com.diamondq.tengri;

import com.diamondq.tengri.shim.PluginConfig;

/**
 * A plugin object that can take a new config in place (JH-D42 point 1).
 *
 * <p>
 * A plugin object may implement this interface next to its plugin interface. {@code reconfigure} of the instance then
 * checks and fills the config (JH-D18, EO-D19) and calls {@link #reconfigure(PluginConfig)} on the object, with no swap
 * and no wait: the object handles its own concurrent calls, and stays consistent when the method throws (JH-D42 points 2
 * and 5). The shim asks {@code capabilities} and stops the children afterwards. A plugin object that does not implement
 * it is replaced by a new object that its constructor or factory makes with the new config (JH-D42 point 3).
 *
 * <p>
 * The interface is not a plugin interface and has no schema. The caller of the plugin never sees it: the stable proxy
 * (JH-D41) implements the plugin interface only, and the shim asks the real object behind it ({@link TengriProxy#unwrap}).
 */
public interface TengriReconfigurable {

  /**
   * Takes the new config. The config has been checked and filled by the host.
   *
   * @param config the new config
   * @throws Exception when the object cannot take it; the instance then keeps its old config (JH-D42 point 5)
   */
  void reconfigure(PluginConfig config) throws Exception;
}
