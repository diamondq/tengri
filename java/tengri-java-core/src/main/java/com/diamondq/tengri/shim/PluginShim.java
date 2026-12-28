package com.diamondq.tengri.shim;

/**
 * The interface PluginShim (ES-D7).
 */
@com.diamondq.tengri.TengriInterface("PluginShim")
public interface PluginShim {

  /**
   * The method describeShim.
   * @return the result
   */
  PluginShimConfigDescription describeShim();

  /**
   * The method configShim.
   *
   * @param config required
   */
  void configShim(PluginShimConfig config) throws com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method discover.
   *
   * @param seed optional, null when absent
   * @return the result
   */
  DiscoverResult discover(java.lang.String seed) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method describe.
   *
   * @param plugin required
   * @return the result
   */
  PluginDescription describe(PluginRef plugin) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method start.
   *
   * @param plugin required
   * @param config required
   * @return the result
   */
  PluginInstance start(PluginRef plugin, PluginConfig config) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method stop.
   *
   * @param instance required
   */
  void stop(PluginInstance instance) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method restart.
   *
   * @param instance required
   */
  void restart(PluginInstance instance) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginInstanceNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method reconfigure.
   *
   * @param instance required
   * @param config required
   */
  void reconfigure(PluginInstance instance, PluginConfig config) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginInstanceNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method running.
   * @return the result
   */
  java.util.List<PluginInstance> running() throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.AuthenticationFailedException;
}
