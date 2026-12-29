package com.diamondq.tengri.shim.jar;

/**
 * A plugin interface for the tests of the JAR shim.
 */
@com.diamondq.tengri.Contract("Greeter")
public interface Greeter {

  String greet();
}
