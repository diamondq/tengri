package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;

/**
 * ES-D15 point 3: a record rule that a value read from stdout breaks is the invalid-call error, with the message that
 * names the rule.
 */
class ValuesRecordRuleTest {

  /** A record with a rule, as the generator makes it (JH-D25 point 2). */
  record Emotion(double value) {

    Emotion {
      if (!(value >= 0.0 && value <= 1.0)) throw new TengriInvalidCallException("The rule 'inRange' of Emotion is broken");
    }
  }

  record Holder(String name, Emotion emotion) {
  }

  record Plain(long count) {

    Plain {
      if (count < 0) throw new IllegalStateException("negative");
    }
  }

  private static final Type EMOTION_LIST = new ParameterizedType() {

    @Override
    public Type[] getActualTypeArguments() {
      return new Type[] {Emotion.class};
    }

    @Override
    public Type getRawType() {
      return List.class;
    }

    @Override
    public Type getOwnerType() {
      return null;
    }
  };

  @org.junit.jupiter.api.Test
  void es_d15_a_result_that_breaks_a_rule_is_the_invalid_call_error() {
    TengriInvalidCallException ex = assertThrows(TengriInvalidCallException.class, () -> Values.fromJson(Map.of(
      "value", 1.5), Emotion.class, null));
    assertTrue(ex.getMessage().contains("inRange"), ex.getMessage());
  }

  @org.junit.jupiter.api.Test
  void es_d15_a_nested_record_that_breaks_a_rule_is_the_invalid_call_error() {
    TengriInvalidCallException ex = assertThrows(TengriInvalidCallException.class, () -> Values.fromJson(Map.of("name",
      "x", "emotion", Map.of("value", -1.0)), Holder.class, null));
    assertTrue(ex.getMessage().contains("inRange"), ex.getMessage());
  }

  @org.junit.jupiter.api.Test
  void es_d15_a_record_in_a_list_that_breaks_a_rule_is_the_invalid_call_error() {
    TengriInvalidCallException ex = assertThrows(TengriInvalidCallException.class, () -> Values.fromJson(List.of(Map
      .of("value", 0.5), Map.of("value", 2.0)), EMOTION_LIST, null));
    assertTrue(ex.getMessage().contains("inRange"), ex.getMessage());
  }

  @org.junit.jupiter.api.Test
  void es_d15_a_record_that_is_made_well_is_made() {
    assertEquals(new Emotion(0.25), Values.fromJson(Map.of("value", 0.25), Emotion.class, null));
    assertEquals(List.of(new Emotion(0.0), new Emotion(1.0)), Values.fromJson(List.of(Map.of("value", 0.0), Map.of(
      "value", 1.0)), EMOTION_LIST, null));
  }

  @org.junit.jupiter.api.Test
  void es_d15_a_value_that_does_not_fit_the_type_is_still_an_illegal_argument() {
    assertThrows(IllegalArgumentException.class, () -> Values.fromJson(Map.of("value", "high"), Emotion.class, null));
  }

  @org.junit.jupiter.api.Test
  void es_d15_a_failure_of_another_kind_keeps_its_error() {
    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> Values.fromJson(Map.of("count",
      -1L), Plain.class, null));
    assertTrue(ex.getMessage().contains("refused the values"), ex.getMessage());
  }
}
