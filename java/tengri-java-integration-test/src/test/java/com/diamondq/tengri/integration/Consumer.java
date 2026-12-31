package com.diamondq.tengri.integration;

import com.diamondq.tengri.Contract;

/**
 * A hand-written contract of a component that has a declared dependency, a config entry of kind {@code instance} in its
 * manifest that the host fills (EO-D42, JT-D11). The methods work on the instance that the entry names.
 */
@Contract("com.diamondq.tengri.test.Consumer")
public interface Consumer {

  /**
   * @return the greeting of the dependency, which the consumer reaches through the finder of its handle
   */
  String use();

  /**
   * @return the instance id that the host gave as the value of the entry
   */
  String dependencyId();

  /** Stops the dependency through the finder of the handle of this instance. */
  void stopDependency();

  /** Reconfigures the dependency, with an empty config, through the finder of the handle of this instance. */
  void reconfigureDependency();

  /** Hands the dependency over through the handle of this instance. */
  void handOverDependency();
}
