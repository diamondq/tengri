package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriMethod;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The plugin interface of the tests of JX-D9, as the schema generator writes it with {@code --optional=optional}
 * (JH-D26). {@link NullableApi} is the same interface written with a null.
 */
@TengriInterface("ModeApi")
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

  Item echoItem(Item item);

  String sendItem(Item item);

  Item parseItem(String raw);

  Optional<Item> echoMaybe(Optional<Item> item);

  Optional<String> maybeText();

  Optional<String> maybeNone();

  Optional<String> flagged(Optional<String> note);

  Map<Kind, Long> echoKinds(Map<Kind, Long> kinds);

  String sendKinds(Map<Kind, Long> kinds);

  Map<Kind, Long> parseKinds(String raw);

  Object echoAny(Object value);

  String sendAny(Object value);

  Object parseAny(String raw);

  List<Object> echoAnyList(List<Object> values);

  Box echoBox(Box box);

  String sendBox(Box box);

  @TengriMethod("renderText")
  String render(String text);

  @TengriMethod("renderCount")
  String render(long count);
}
