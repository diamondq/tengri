package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.Contract;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The contract of the tests of JH-D35 in the HTTP shim: an {@code any} in a parameter and in a result, also in a
 * list, a map, a record and an optional.
 */
@Contract("com.diamondq.tengri.test.AnyCheckApi")
public interface AnyCheckApi {

  enum Kind {
    RED, BLUE
  }

  record Box(Object value, Optional<Object> extra) {
  }

  String sendAny(Object value);

  String sendList(List<Object> values);

  String sendMap(Map<String, Object> values);

  String sendBox(Box box);

  String sendOptional(Optional<Object> value);

  Object anyValue();

  List<Object> anyList();

  Map<String, Object> anyMap();

  Box box();

  Optional<Object> anyOptional();

  String plain(String text);
}
