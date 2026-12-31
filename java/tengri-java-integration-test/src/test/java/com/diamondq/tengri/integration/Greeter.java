package com.diamondq.tengri.integration;

import com.diamondq.tengri.Contract;

/**
 * A hand-written contract for the tests of this module (JH-D56 point 2).
 */
@Contract("com.diamondq.tengri.test.Greeter")
public interface Greeter {

  String greet();
}
