package com.diamondq.tengri.shim.jar;

/**
 * A second contract for the tests of the JAR shim.
 */
@com.diamondq.tengri.Contract("com.diamondq.tengri.test.Namer")
public interface Namer {

  String name();
}
