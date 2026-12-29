package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ES-D26: the filter on an absent (optional) capability and the presence test.
 */
class OptionalCapabilityFilterTest {

  /** Optional types keep their '?' in TYPES. */
  private static final Map<String, String> TYPES = Map.of("flag", "bool?", "count", "int?", "label", "text?", "mode",
    "Mode?", "tags", "[text]");

  private static final Map<String, Object> PRESENT = Map.of("flag", true, "count", 3L, "label", "ipa", "mode", "FAST",
    "tags", List.of("a"));

  private static final Map<String, Object> ABSENT = Map.of("tags", List.of());

  private static boolean m(String filter, Map<String, Object> caps) {
    return CapabilityFilter.parse(filter).matches(caps, TYPES);
  }

  @Test
  void es_d26_a_comparison_on_an_absent_value_is_false() {
    for (String f : List.of("(flag=true)", "(flag=false)", "(flag>=true)", "(count=3)", "(count>=0)", "(count<=9)",
      "(label=ipa)", "(label>=a)", "(label<=z)", "(mode=FAST)", "(mode>=FAST)", "(tags=a)"))
      assertFalse(m(f, ABSENT), f);
  }

  @Test
  void es_d26_not_of_an_absent_value_is_true() {
    assertTrue(m("(!(label=ipa))", ABSENT));
    assertTrue(m("(!(count>=1))", ABSENT));
    assertTrue(m("(!(flag=true))", ABSENT));
    assertTrue(m("(!(mode=FAST))", ABSENT));
    assertFalse(m("(!(label=ipa))", PRESENT));
  }

  @Test
  void es_d26_an_optional_enum_is_still_compared_by_name() {
    assertTrue(m("(mode=FAST)", PRESENT));
    assertFalse(m("(mode>=FAST)", PRESENT));
    assertFalse(m("(mode<=FAST)", PRESENT));
  }

  @Test
  void es_d26_presence_test_with_and_without_a_value() {
    for (String n : List.of("flag", "count", "label", "mode", "tags")) {
      assertTrue(m("(" + n + "=*)", PRESENT), n);
    }
    for (String n : List.of("flag", "count", "label", "mode"))
      assertFalse(m("(" + n + "=*)", ABSENT), n);
    assertTrue(m("(!(label=*))", ABSENT));
    assertFalse(m("(!(label=*))", PRESENT));
    assertTrue(m("(&(label=*)(count>=1))", PRESENT));
  }

  @Test
  void es_d26_presence_test_is_false_for_an_undeclared_name_and_a_null_value() {
    assertFalse(m("(nothing=*)", PRESENT));
    Map<String, Object> withNull = new HashMap<>();
    withNull.put("label", null);
    assertFalse(m("(label=*)", withNull));
  }

  @Test
  void es_d26_an_empty_text_is_a_value() {
    assertTrue(m("(label=*)", Map.of("label", "")));
  }

  @Test
  void es_d26_an_escaped_star_is_a_literal() {
    assertTrue(m("(label=\\*)", Map.of("label", "*")));
    assertFalse(m("(label=\\*)", Map.of("label", "x")));
    assertFalse(m("(label=\\*)", ABSENT));
  }

  @Test
  void es_d26_a_star_inside_a_value_is_not_a_wildcard() {
    assertTrue(m("(label=a*b)", Map.of("label", "a*b")));
    assertFalse(m("(label=a*b)", Map.of("label", "axb")));
    assertTrue(m("(label=**)", Map.of("label", "**")));
    assertFalse(m("(label=**)", Map.of("label", "x")));
    assertTrue(m("(label=a*)", Map.of("label", "a*")));
    assertFalse(m("(label=a*)", Map.of("label", "abc")));
    assertTrue(m("(label>=*)", Map.of("label", "x")));
  }
}
