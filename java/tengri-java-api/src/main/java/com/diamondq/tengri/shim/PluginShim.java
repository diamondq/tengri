package com.diamondq.tengri.shim;

/**
 * The interface PluginShim (ES-D7).
 */
@com.diamondq.tengri.Contract("PluginShim")
public interface PluginShim {

  /**
   * The method describeShim.
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("describeShim")
  PluginShimConfigDescription describeShim();

  /**
   * The method configShim.
   *
   * @param config required
   */
  @com.diamondq.tengri.ContractMethod("configShim")
  void configShim(PluginShimConfig config) throws com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method discover.
   *
   * @param seed optional, may be null
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("discover")
  DiscoverResult discover(java.lang.@org.jspecify.annotations.Nullable String seed) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method describe.
   *
   * @param plugin required
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("describe")
  PluginDescription describe(PluginRef plugin) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method start.
   *
   * @param plugin required
   * @param config required
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("start")
  PluginInstance start(PluginRef plugin, PluginConfig config) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method stop.
   *
   * @param instance required
   */
  @com.diamondq.tengri.ContractMethod("stop")
  void stop(PluginInstance instance) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method restart.
   *
   * @param instance required
   */
  @com.diamondq.tengri.ContractMethod("restart")
  void restart(PluginInstance instance) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginInstanceNotFoundException, com.diamondq.tengri.shim.NotRestartableException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method reconfigure.
   *
   * @param instance required
   * @param config required
   */
  @com.diamondq.tengri.ContractMethod("reconfigure")
  void reconfigure(PluginInstance instance, PluginConfig config) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.PluginInstanceNotFoundException, com.diamondq.tengri.shim.NotRestartableException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method running.
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("running")
  java.util.List<PluginInstance> running() throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.AuthenticationFailedException;
}
