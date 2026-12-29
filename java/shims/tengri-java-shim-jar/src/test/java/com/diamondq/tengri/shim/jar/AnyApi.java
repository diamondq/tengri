package com.diamondq.tengri.shim.jar;

import java.util.List;

/**
 * A plugin interface with an {@code any} that is not marked {@code @TengriReturnsPlugin}, for the tests of JH-D35 in the
 * JAR shim.
 */
@com.diamondq.tengri.TengriInterface("AnyApi")
public interface AnyApi {

  Object echo(Object value);

  List<Object> many(List<Object> values);
}
