package com.diamondq.tengri.shim;

/**
 * The interface PluginShim (ES-D7).
 */
public interface PluginShim {

  /**
   * The method start.
   *
   * @param plugin required
   */
  void start(PluginRef plugin) throws com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method stop.
   *
   * @param plugin required
   */
  void stop(PluginRef plugin) throws com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method isReady.
   *
   * @param plugin required
   * @return the result
   */
  boolean isReady(PluginRef plugin) throws com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method restart.
   *
   * @param plugin required
   */
  void restart(PluginRef plugin) throws com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.PluginFailedException, com.diamondq.tengri.shim.AuthenticationFailedException;

  /**
   * The method handOver.
   *
   * @param plugin required
   * @param shimId required
   */
  void handOver(PluginRef plugin, java.lang.String shimId) throws com.diamondq.tengri.shim.PluginNotFoundException, com.diamondq.tengri.shim.PluginFailedException;
}
