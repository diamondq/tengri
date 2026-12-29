package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriInterface;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The plugin interface of the tests of JH-D35 in the process shim: an {@code any} in a parameter and in a result, also
 * in a list, a map, a record and an optional.
 */
@TengriInterface("AnyCheckApi")
public interface AnyCheckApi {

  /** An enum. */
  enum Kind {
    RED, BLUE
  }

  /** A record with an any, and an optional any. */
  record Box(Object value, Optional<Object> extra) {
  }

  String sendAny(Object value);

  String sendList(List<Object> values);

  String sendMap(Map<String, Object> values);

  String sendBox(Box box);

  String sendOptional(Optional<Object> value);

  Object anyValue(String raw);

  List<Object> anyList(String raw);

  Map<String, Object> anyMap(String raw);

  Box box(String raw);

  Optional<Object> anyOptional(String raw);

  String plain(String text);
}
