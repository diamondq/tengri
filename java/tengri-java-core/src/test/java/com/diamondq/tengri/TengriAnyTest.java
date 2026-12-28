package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * ES-D23 and JH-D32: the tag of a Java value, the refusal of any other class and the check of a tag against a value.
 */
class TengriAnyTest {

  /** A record that the interface declares. */
  record Person(String name) {
  }

  /** An enum that the interface declares. */
  enum Gender {
    FEMALE, MALE
  }

  /** A record that the interface does not declare. */
  record Stranger(String name) {
  }

  /** An enum that the interface does not declare. */
  enum Mood {
    CALM
  }

  private static final Set<Class<?>> DECLARED = Set.of(Person.class, Gender.class);

  private static String tag(Object value) {
    return TengriAny.tag(value, DECLARED);
  }

  @Test
  void es_d23_jh_d32_each_allowed_class_has_its_tag() {
    assertEquals("int", tag(5L));
    assertEquals("float", tag(1.5));
    assertEquals("bool", tag(true));
    assertEquals("text", tag("a"));
    assertEquals("bytes", tag(new byte[] {1}));
    assertEquals("file", tag(Path.of("a.txt")));
    assertEquals("[any]", tag(List.of(1L, "a")));
    assertEquals("{text: any}", tag(Map.of("a", 1L)));
    assertEquals("Person", tag(new Person("x")));
    assertEquals("Gender", tag(Gender.MALE));
  }

  @Test
  void es_d23_jh_d32_any_other_class_is_refused() {
    for (Object other : List.of(1, 1.5f, (short) 1, 'c', new StringBuilder("x"), Set.of(1L), new Object(),
      Path.of("a").toUri(), new int[] {1}))
      assertThrows(TengriInvalidCallException.class, () -> tag(other), other.getClass().getName());
  }

  @Test
  void es_d23_jh_d32_null_and_an_optional_are_refused() {
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.tag(null, DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> tag(Optional.of(1L)));
    assertThrows(TengriInvalidCallException.class, () -> tag(Optional.empty()));
  }

  @Test
  void es_d23_jh_d32_a_record_or_enum_that_is_not_declared_is_refused() {
    assertThrows(TengriInvalidCallException.class, () -> tag(new Stranger("x")));
    assertThrows(TengriInvalidCallException.class, () -> tag(Mood.CALM));
    assertThrows(TengriInvalidCallException.class, () -> tag(List.of(new Stranger("x"))));
    assertThrows(TengriInvalidCallException.class, () -> tag(Map.of("a", Mood.CALM)));
  }

  @Test
  void es_d23_jh_d32_a_list_and_a_map_check_their_elements() {
    assertThrows(TengriInvalidCallException.class, () -> tag(List.of(1)));
    assertThrows(TengriInvalidCallException.class, () -> tag(Map.of(1L, "a")));
    assertThrows(TengriInvalidCallException.class, () -> tag(Map.of("a", 1)));
    assertEquals("[any]", tag(List.of(List.of(1L), Map.of("a", Gender.FEMALE))));
  }

  @Test
  void es_d23_jh_d32_a_tag_is_checked_against_a_value() {
    assertDoesNotThrow(() -> TengriAny.check("int", 5L, DECLARED));
    assertDoesNotThrow(() -> TengriAny.check("Person", new Person("x"), DECLARED));
    assertDoesNotThrow(() -> TengriAny.check("Gender", Gender.MALE, DECLARED));
    assertDoesNotThrow(() -> TengriAny.check("[any]", List.of(1L, "a"), DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("int", "5", DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("text", 5L, DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("Person", Gender.MALE, DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("Stranger", new Stranger("x"), DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("int", null, DECLARED));
  }

  @Test
  void es_d23_a_typed_tag_is_accepted_on_read() {
    assertDoesNotThrow(() -> TengriAny.check("[text]", List.of("a", "b"), DECLARED));
    assertDoesNotThrow(() -> TengriAny.check("[Gender]", List.of(Gender.MALE), DECLARED));
    assertDoesNotThrow(() -> TengriAny.check("{text: int}", Map.of("a", 1L), DECLARED));
    assertDoesNotThrow(() -> TengriAny.check("{Gender: [int]}", Map.of(Gender.MALE, List.of(1L)), DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("[text]", List.of("a", 1L), DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("{text: int}", Map.of(Gender.MALE, 1L), DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("{Gender: int}", Map.of("a", 1L), DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.check("[text]", "a", DECLARED));
  }

  @Test
  void es_d23_a_tag_that_is_not_allowed_is_refused() {
    for (String bad : List.of("any", "int?", "[", "", "[text", "{text int}", "a|b", "int int"))
      assertThrows(TengriInvalidCallException.class, () -> TengriAny.check(bad, 1L, DECLARED), bad);
  }

  @Test
  void es_d23_a_rule_sees_the_pair_of_type_and_value() {
    assertEquals(Map.of("type", "int", "value", 5L), TengriAny.forRule(5L, "any", DECLARED));
    assertEquals(List.of(Map.of("type", "text", "value", "a")), TengriAny.forRule(List.of("a"), "[any]", DECLARED));
    assertEquals(Map.of("MALE", List.of(Map.of("type", "int", "value", 1L))),
      TengriAny.forRule(Map.of(Gender.MALE, List.of(1L)), "{Gender: [any]}", DECLARED));
    assertEquals(null, TengriAny.forRule(null, "any?", DECLARED));
    assertEquals(5L, TengriAny.forRule(5L, "int", DECLARED));
  }

  @Test
  void jh_d32_check_value_checks_each_any_part_of_a_component() {
    assertDoesNotThrow(() -> TengriAny.checkValue(null, "any?", DECLARED));
    assertDoesNotThrow(() -> TengriAny.checkValue(Optional.empty(), "any?", DECLARED));
    assertDoesNotThrow(() -> TengriAny.checkValue(Map.of(Gender.MALE, List.of(1L, "a")), "{Gender: [any]}", DECLARED));
    assertThrows(TengriInvalidCallException.class, () -> TengriAny.checkValue(null, "any", DECLARED));
    assertThrows(TengriInvalidCallException.class,
      () -> TengriAny.checkValue(Map.of(Gender.MALE, List.of(1)), "{Gender: [any]}", DECLARED));
  }
}
