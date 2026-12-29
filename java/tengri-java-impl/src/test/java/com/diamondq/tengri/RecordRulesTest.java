package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cel.common.types.CelType;
import dev.cel.common.types.SimpleType;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * JH-D25: the checker of the rules of a record, with the mapping of Java values to CEL values.
 */
class RecordRulesTest {

  private static RecordRules emotion() {
    return RecordRules.of("Emotion", List.of("value"), "inRange", "value >= 0.0 && value <= 1.0");
  }

  @Test
  void jh_d25_a_valid_value_passes() {
    assertDoesNotThrow(() -> emotion().check(Map.of("value", 0.5)));
  }

  @Test
  void jh_d25_a_violated_rule_is_an_invalid_call_that_names_the_rule() {
    TengriInvalidCallException e =
      assertThrows(TengriInvalidCallException.class, () -> emotion().check(Map.of("value", 1.5)));
    assertTrue(e.getMessage().contains("inRange"), e.getMessage());
    assertTrue(e.getMessage().contains("Emotion"), e.getMessage());
  }

  @Test
  void jh_d25_a_rule_over_two_fields() {
    RecordRules rules = RecordRules.of("Span", List.of("start", "end"), "ordered", "start <= end");
    assertDoesNotThrow(() -> rules.check(Map.of("start", 1L, "end", 2L)));
    assertThrows(TengriInvalidCallException.class, () -> rules.check(Map.of("start", 3L, "end", 2L)));
  }

  @Test
  void jh_d25_has_is_false_for_null_and_for_an_empty_optional() {
    RecordRules rules = RecordRules.of("Box", List.of("size"), "sized", "!has(size) || size > 0");
    assertDoesNotThrow(() -> rules.check(new HashMap<>(Map.of("size", 3L))));
    Map<String, Object> absent = new HashMap<>();
    absent.put("size", null);
    assertDoesNotThrow(() -> rules.check(absent));
    assertDoesNotThrow(() -> rules.check(Map.of("size", Optional.empty())));
    assertDoesNotThrow(() -> rules.check(Map.of("size", Optional.of(2L))));
    assertThrows(TengriInvalidCallException.class, () -> rules.check(Map.of("size", Optional.of(-2L))));
    RecordRules needs = RecordRules.of("Box", List.of("size"), "present", "has(size)");
    assertThrows(TengriInvalidCallException.class, () -> needs.check(Map.of("size", Optional.empty())));
    assertThrows(TengriInvalidCallException.class, () -> needs.check(absent));
  }

  @Test
  void jh_d25_an_unguarded_absent_value_is_an_invalid_call() {
    RecordRules rules = RecordRules.of("Box", List.of("size"), "positive", "size > 0");
    TengriInvalidCallException e =
      assertThrows(TengriInvalidCallException.class, () -> rules.check(Map.of("size", Optional.empty())));
    assertTrue(e.getMessage().contains("positive"), e.getMessage());
  }

  public record Inner(long n, Optional<String> note) {
  }

  public enum Color {
    red, green
  }

  @Test
  void jh_d25_values_map_as_the_decision_says() {
    RecordRules rules = RecordRules.of("Mixed", List.of("flag", "text", "data", "tags", "scores", "inner", "color"),
      "all", "flag && text == 'a' && size(data) == 2 && tags[0] == 'x' && scores['k'] == 4 && inner.n == 7"
        + " && !has(inner.note) && color == 'green'");
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("flag", true);
    values.put("text", "a");
    values.put("data", new byte[] {1, 2});
    values.put("tags", List.of("x"));
    values.put("scores", Map.of("k", 4L));
    values.put("inner", new Inner(7, Optional.empty()));
    values.put("color", Color.green);
    assertDoesNotThrow(() -> rules.check(values));
    values.put("color", Color.red);
    assertThrows(TengriInvalidCallException.class, () -> rules.check(values));
  }

  @Test
  void jh_d25_validate_accepts_a_boolean_expression() {
    assertNull(RecordRules.validate(Map.of("value", SimpleType.DOUBLE), "value >= 0.0"));
  }

  @Test
  void jh_d25_validate_refuses_an_unknown_name_and_a_result_that_is_not_boolean() {
    Map<String, CelType> variables = Map.of("value", SimpleType.DOUBLE);
    assertNotNull(RecordRules.validate(variables, "other >= 0.0"));
    assertNotNull(RecordRules.validate(variables, "value + 1.0"));
    assertNotNull(RecordRules.validate(variables, "value >= "));
  }
}
