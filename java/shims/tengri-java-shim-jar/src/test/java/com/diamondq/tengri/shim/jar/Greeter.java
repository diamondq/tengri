package com.diamondq.tengri.shim.jar;

/**
 * A contract for the tests of the JAR shim.
 */
@com.diamondq.tengri.Contract("com.diamondq.tengri.test.Greeter")
public interface Greeter {

  String greet();
}
