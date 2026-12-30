package com.diamondq.tengri.schema.generator.names;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * ES-D3: names are lower camel case (methods, parameters, fields) or upper camel case (types), ASCII letters and
 * digits, starting with a letter, and not a reserved word of a major language.
 */
class NamesTest {

  private static final Position POS = new Position(3, 5);

  private static String refusal(Names.Kind kind, String name) {
    SchemaException e = assertThrows(SchemaException.class, () -> Names.check(kind, "method", name, POS));
    assertEquals(POS, e.position());
    return e.getMessage();
  }

  @Test
  void es_d3_good_names_are_generated_in_java_style() {
    assertEquals("findItem2", Names.javaMethod("findItem2", POS));
    assertEquals("itemId", Names.javaParameter("itemId", POS));
    assertEquals("x", Names.javaField("x", POS));
    assertEquals("ItemStore", Names.javaType("ItemStore", POS));
  }

  @Test
  void es_d3_a_member_name_in_upper_camel_case_is_refused_for_its_case_style() {
    assertTrue(refusal(Names.Kind.MEMBER, "FindItem").contains("case style"));
  }

  @Test
  void es_d3_a_type_name_in_lower_camel_case_is_refused_for_its_case_style() {
    assertTrue(refusal(Names.Kind.TYPE, "itemStore").contains("case style"));
  }

  @ParameterizedTest
  @CsvSource({"find_item", "find-item", "find item", "café", "über", "a.b"})
  void es_d3_a_character_outside_ascii_letters_and_digits_is_refused(String name) {
    assertTrue(refusal(Names.Kind.MEMBER, name).contains("character set"));
  }

  @ParameterizedTest
  @CsvSource({"1abc", "9"})
  void es_d3_a_name_that_starts_with_a_digit_is_refused(String name) {
    assertTrue(refusal(Names.Kind.MEMBER, name).contains("starts with a letter"));
  }

  @Test
  void es_d3_an_empty_name_is_refused() {
    assertTrue(refusal(Names.Kind.MEMBER, "").contains("character set"));
  }

  @Test
  void es_d3_a_reserved_word_of_any_listed_language_is_refused() {
    Map<String, String> words = new LinkedHashMap<>();
    words.put("Java", "synchronized");
    words.put("Python", "lambda");
    words.put("JavaScript", "function");
    words.put("C", "typedef");
    words.put("C++", "namespace");
    words.put("C#", "delegate");
    words.put("Go", "chan");
    words.put("Rust", "fn");
    words.put("Kotlin", "fun");
    words.put("Swift", "guard");
    for (Map.Entry<String, String> entry : words.entrySet()) {
      String language = entry.getKey();
      String word = entry.getValue();
      assertTrue(ReservedWords.of(language).contains(word), language + " " + word);
      String message = refusal(Names.Kind.MEMBER, word);
      assertTrue(message.contains("reserved word"), message);
      assertTrue(message.contains(language), message);
    }
  }

  @Test
  void es_d3_every_listed_language_is_covered_and_its_lower_case_words_are_refused() {
    assertEquals(10, ReservedWords.languages().size());
    for (String language : ReservedWords.languages())
      for (String word : ReservedWords.of(language))
        if (!word.isEmpty() && Character.isLowerCase(word.charAt(0)) && word.chars().allMatch(Character::isLetter))
          assertTrue(Names.problem(Names.Kind.MEMBER, word) != null, language + " " + word);
  }

  @Test
  void es_d3_a_reserved_word_of_upper_case_is_refused_as_a_type() {
    assertTrue(refusal(Names.Kind.TYPE, "None").contains("reserved word of Python"));
  }

  @Test
  void es_d3_a_word_that_only_looks_like_a_reserved_word_is_good() {
    assertDoesNotThrow(() -> Names.check(Names.Kind.MEMBER, "method", "classes", POS));
    assertDoesNotThrow(() -> Names.check(Names.Kind.MEMBER, "method", "iff", POS));
  }

  @Test
  void es_d3_a_schema_with_good_names_is_accepted() {
    Schema schema = SchemaReader.read("""
      namespace: com.acme
      contract: Store
      types:
        Point:
          record:
            x: int
            y: int
      methods:
        find:
          params:
            - {name: itemId, type: text}
          returns: Point
      """);
    assertDoesNotThrow(() -> Names.check(schema));
  }

  @Test
  void es_d3_a_schema_with_a_bad_name_is_refused_with_its_position() {
    SchemaException method = assertThrows(SchemaException.class, () -> Names.check(SchemaReader.read("""
      namespace: com.acme
      contract: Store
      methods:
        Find: {}
      """)));
    assertTrue(method.getMessage().contains("method name 'Find'"), method.getMessage());
    assertEquals(4, method.position().line());

    SchemaException parameter = assertThrows(SchemaException.class, () -> Names.check(SchemaReader.read("""
      namespace: com.acme
      contract: Store
      methods:
        find:
          params:
            - {name: class, type: text}
      """)));
    assertTrue(parameter.getMessage().contains("reserved word"), parameter.getMessage());

    SchemaException field = assertThrows(SchemaException.class, () -> Names.check(SchemaReader.read("""
      namespace: com.acme
      contract: Store
      types:
        Point:
          record:
            x_pos: int
      """)));
    assertTrue(field.getMessage().contains("character set"), field.getMessage());

    SchemaException type = assertThrows(SchemaException.class, () -> Names.check(SchemaReader.read("""
      namespace: com.acme
      contract: Store
      types:
        point: {enum: [a]}
      """)));
    assertTrue(type.getMessage().contains("case style"), type.getMessage());
  }
}
