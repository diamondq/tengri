package com.diamondq.tengri.integration;

import com.diamondq.tengri.Contract;

/**
 * A hand-written contract of a component that makes other components through its handle (EO-D41, JH-D51). The methods
 * that take or give a {@link Greeter} pass the proxy of an instance that the host knows.
 */
@Contract("com.diamondq.tengri.test.Maker")
public interface Maker {

  /**
   * Starts a new {@link Greeter} with {@code ALWAYS} and keeps it: it stops it in its own {@code close()}.
   *
   * @param filter the capability filter
   * @return the greeter, which stays the creator's
   */
  Greeter make(String filter);

  /**
   * Starts a new {@link Greeter} with {@code ALWAYS}, hands it over, and returns it: ownership passes to the caller.
   *
   * @param filter the capability filter
   * @return the greeter
   */
  Greeter makeAndHandOver(String filter);

  /**
   * Hands over a greeter through the handle of this instance.
   *
   * @param greeter the greeter
   */
  void handOver(Greeter greeter);

  /**
   * Hands over a plain object through the handle of this instance.
   *
   * @param object the object
   */
  void handOverObject(Object object);

  /**
   * Stops a greeter through the finder of the handle of this instance.
   *
   * @param greeter the greeter
   */
  void stop(Greeter greeter);

  /**
   * Reconfigures a greeter through the finder of the handle of this instance, with an empty config.
   *
   * @param greeter the greeter
   */
  void reconfigure(Greeter greeter);
}
