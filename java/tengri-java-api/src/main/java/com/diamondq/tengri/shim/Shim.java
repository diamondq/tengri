package com.diamondq.tengri.shim;

/**
 * The contract Shim (ES-D7).
 */
@com.diamondq.tengri.Contract("com.diamondq.tengri.shim.Shim")
public interface Shim {

  /**
   * The method describeShim.
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("describeShim")
  ShimConfigDescription describeShim();

  /**
   * The method configShim.
   *
   * @param config required
   */
  @com.diamondq.tengri.ContractMethod("configShim")
  void configShim(ShimConfig config) throws com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method discover.
   *
   * @param seed optional, may be null
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("discover")
  DiscoverResult discover(java.lang.@org.jspecify.annotations.Nullable String seed) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.DiscoverFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method describe.
   *
   * @param component required
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("describe")
  ComponentDescription describe(ComponentRef component) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.ComponentNotFoundException, com.diamondq.tengri.shim.ComponentFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method start.
   *
   * @param component required
   * @param config required
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("start")
  InstanceRef start(ComponentRef component, ComponentConfig config) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.ComponentNotFoundException, com.diamondq.tengri.shim.ComponentFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method stop.
   *
   * @param instance required
   */
  @com.diamondq.tengri.ContractMethod("stop")
  void stop(InstanceRef instance) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.ComponentFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method restart.
   *
   * @param instance required
   */
  @com.diamondq.tengri.ContractMethod("restart")
  void restart(InstanceRef instance) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.InstanceNotFoundException, com.diamondq.tengri.shim.NotRestartableException, com.diamondq.tengri.shim.ComponentFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method reconfigure.
   *
   * @param instance required
   * @param config required
   */
  @com.diamondq.tengri.ContractMethod("reconfigure")
  void reconfigure(InstanceRef instance, ComponentConfig config) throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.InstanceNotFoundException, com.diamondq.tengri.shim.NotRestartableException, com.diamondq.tengri.shim.ComponentFailedException, com.diamondq.tengri.shim.AuthenticationFailedException, com.diamondq.tengri.shim.ConfigInvalidException;

  /**
   * The method running.
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("running")
  java.util.List<InstanceRef> running() throws com.diamondq.tengri.shim.ShimNotConfiguredException, com.diamondq.tengri.shim.AuthenticationFailedException;
}
