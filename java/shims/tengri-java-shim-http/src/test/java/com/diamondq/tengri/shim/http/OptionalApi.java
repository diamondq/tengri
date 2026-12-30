package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.ContractMethod;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The contract of the tests of JP-D15, as the schema generator writes it with {@code --optional=optional}
 * (JH-D26). {@link NullableApi} is the same contract written with a null.
 */
@Contract("com.diamondq.tengri.test.ModeApi")
public interface OptionalApi {

  /** An enum. */
  enum Kind {
    RED, BLUE
  }

  /** A record with optional components. */
  record Item(String id, Optional<String> note, Optional<Long> count) {
  }

  /** A record with an any, and an optional any. */
  record Box(Object value, Optional<Object> extra) {
  }

  Item item(String id);

  Optional<Item> maybe(String id);

  Optional<String> maybeText();

  Optional<String> maybeNone();

  Map<Kind, Long> byKind();

  String sendKinds(Map<Kind, Long> kinds);

  String sendItem(Item item);

  Object anyValue();

  String sendAny(Object value);

  String sendAnyList(List<Object> values);

  String sendBox(Box box);

  Box box();

  List<Object> anyList();

  @ContractMethod("renderText")
  String render(String text);

  @ContractMethod("renderCount")
  String render(long count);
}
