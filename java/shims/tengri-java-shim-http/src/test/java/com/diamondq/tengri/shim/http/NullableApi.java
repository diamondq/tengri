package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriInterface;
import java.util.Map;

/**
 * The plugin interface of the tests of JP-D15, as the schema generator writes it with {@code --optional=null}
 * (JH-D26, the default): the same interface as {@link OptionalApi}, with a null for an absent value.
 */
@TengriInterface("ModeApi")
public interface NullableApi {

  /** An enum. */
  enum Kind {
    RED, BLUE
  }

  /** A record with nullable components. */
  record Item(String id, String note, Long count) {
  }

  Item item(String id);

  Item maybe(String id);

  String maybeText();

  String maybeNone();

  Map<Kind, Long> byKind();

  String sendKinds(Map<Kind, Long> kinds);

  String sendItem(Item item);
}
