package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.ContractMethod;
import java.util.List;
import java.util.Map;

/**
 * The contract of the tests of JX-D9, as the schema generator writes it with {@code --optional=null} (JH-D26,
 * the default): the same contract as {@link OptionalApi}, with a null for an absent value.
 */
@Contract("com.diamondq.tengri.test.ModeApi")
public interface NullableApi {

  /** An enum. */
  enum Kind {
    RED, BLUE
  }

  /** A record with nullable components. */
  record Item(String id, String note, Long count) {
  }

  Item echoItem(Item item);

  String sendItem(Item item);

  Item parseItem(String raw);

  Item echoMaybe(Item item);

  String maybeText();

  String maybeNone();

  String flagged(String note);

  Map<Kind, Long> echoKinds(Map<Kind, Long> kinds);

  String sendKinds(Map<Kind, Long> kinds);

  Map<Kind, Long> parseKinds(String raw);

  Object echoAny(Object value);

  String sendAny(Object value);

  Object parseAny(String raw);

  List<Object> echoAnyList(List<Object> values);

  @ContractMethod("renderText")
  String render(String text);

  @ContractMethod("renderCount")
  String render(long count);
}
