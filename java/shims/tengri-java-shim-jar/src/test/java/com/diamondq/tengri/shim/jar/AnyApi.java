package com.diamondq.tengri.shim.jar;

import java.util.List;

/**
 * A contract with an {@code any} that is not marked {@code @ReturnsInstance}, for the tests of JH-D35 in the
 * JAR shim.
 */
@com.diamondq.tengri.Contract("com.diamondq.tengri.test.AnyApi")
public interface AnyApi {

  Object echo(Object value);

  List<Object> many(List<Object> values);
}
