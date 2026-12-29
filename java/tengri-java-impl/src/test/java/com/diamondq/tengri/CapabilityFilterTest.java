package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ES-D11: the capability filter.
 */
class CapabilityFilterTest {

  private static final Map<String, Object> GPU2 = Map.of("gpu", true, "version", 2L, "name", "alpha", "tags",
    List.of("fast", "cheap"));

  private static final Map<String, Object> CPU1 = Map.of("gpu", false, "version", 1, "name", "beta", "tags",
    List.of("slow"));

  private static boolean m(String filter, Map<String, Object> caps) {
    return CapabilityFilter.parse(filter).matches(caps);
  }

  @Test
  void es_d11_boolean() {
    assertTrue(m("(gpu=true)", GPU2));
    assertFalse(m("(gpu=true)", CPU1));
    assertTrue(m("(gpu=false)", CPU1));
    assertFalse(m("(gpu=maybe)", GPU2));
    assertFalse(m("(gpu>=true)", GPU2));
    assertFalse(m("(gpu<=true)", GPU2));
  }

  @Test
  void es_d11_integer() {
    assertTrue(m("(version=2)", GPU2));
    assertTrue(m("(version>=2)", GPU2));
    assertTrue(m("(version>=1)", GPU2));
    assertFalse(m("(version>=3)", GPU2));
    assertTrue(m("(version<=2)", GPU2));
    assertFalse(m("(version<=1)", GPU2));
    assertTrue(m("(version<=1)", CPU1));
    assertTrue(m("(version>=-5)", CPU1));
    assertFalse(m("(version=two)", GPU2));
  }

  @Test
  void es_d11_text() {
    assertTrue(m("(name=alpha)", GPU2));
    assertFalse(m("(name=beta)", GPU2));
    assertTrue(m("(name>=alpha)", GPU2));
    assertTrue(m("(name<=beta)", GPU2));
    assertFalse(m("(name>=beta)", GPU2));
    assertTrue(m("(name=a\\)b)", Map.of("name", "a)b")));
    assertTrue(m("(name=a\\(b\\\\)", Map.of("name", "a(b\\")));
  }

  @Test
  void es_d11_list_of_text() {
    assertTrue(m("(tags=fast)", GPU2));
    assertTrue(m("(tags=cheap)", GPU2));
    assertFalse(m("(tags=slow)", GPU2));
    assertTrue(m("(tags=slow)", CPU1));
    assertTrue(m("(tags<=d)", GPU2));
    assertFalse(m("(tags>=z)", GPU2));
    assertFalse(m("(tags=fast)", Map.of("tags", List.of())));
  }

  @Test
  void es_d11_combinations_and_nesting() {
    assertTrue(m("(&(gpu=true)(version>=2))", GPU2));
    assertFalse(m("(&(gpu=true)(version>=2))", CPU1));
    assertTrue(m("(|(gpu=true)(version>=2))", GPU2));
    assertFalse(m("(|(gpu=true)(version>=2))", CPU1));
    assertTrue(m("(!(gpu=true))", CPU1));
    assertFalse(m("(!(gpu=true))", GPU2));
    assertTrue(m("(&(|(name=alpha)(name=gamma))(!(tags=slow))(version>=2))", GPU2));
    assertFalse(m("(&(|(name=alpha)(name=gamma))(!(tags=slow))(version>=2))", CPU1));
    assertTrue(m(" ( & ( gpu=true) ( ! ( name=beta) ) ) ", GPU2));
    assertTrue(m("(!(!(gpu=true)))", GPU2));
  }

  @Test
  void es_d11_unknown_capability_name_does_not_match() {
    assertFalse(m("(colour=red)", GPU2));
    assertFalse(m("(colour>=1)", GPU2));
    assertTrue(m("(!(colour=red))", GPU2));
    assertTrue(m("(|(colour=red)(gpu=true))", GPU2));
    assertFalse(m("(&(colour=red)(gpu=true))", GPU2));
  }

  @Test
  void es_d11_the_same_result_in_every_call() {
    CapabilityFilter filter = CapabilityFilter.parse("(&(gpu=true)(version>=2))");
    for (int i = 0; i < 5; i++) {
      assertTrue(filter.matches(GPU2));
      assertFalse(filter.matches(CPU1));
    }
    assertEquals("(&(gpu=true)(version>=2))", filter.toString());
    assertEquals(filter.toString(), CapabilityFilter.parse("(&(gpu=true)(version>=2))").toString());
  }

  @Test
  void es_d11_selects_the_right_descriptors() {
    List<Map<String, Object>> descriptors = List.of(GPU2, CPU1, Map.of("gpu", true, "version", 3L, "name", "gamma",
      "tags", List.of("cheap")));
    CapabilityFilter filter = CapabilityFilter.parse("(&(gpu=true)(tags=cheap)(version>=2))");
    List<Map<String, Object>> selected = descriptors.stream().filter(filter::matches).toList();
    assertEquals(2, selected.size());
    assertEquals("alpha", selected.get(0).get("name"));
    assertEquals("gamma", selected.get(1).get("name"));
  }

  private static int position(String filter) {
    return assertThrows(CapabilityFilterException.class, () -> CapabilityFilter.parse(filter)).getPosition();
  }

  @Test
  void es_d11_malformed_filters_give_the_position() {
    assertEquals(0, position(""));
    assertEquals(0, position("gpu=true"));
    assertEquals(9, position("(gpu=true"));
    assertEquals(10, position("(gpu=true))"));
    assertEquals(1, position("(=true)"));
    assertEquals(4, position("(gpu)"));
    assertEquals(4, position("(gpu>true)"));
    assertEquals(2, position("(&)"));
    assertEquals(2, position("(!)"));
    assertEquals(12, position("(&(a=1)(b=2)"));
    assertEquals(4, position("(a=b(c))"));
    assertEquals(4, position("(a=b\\"));
    assertEquals(3, position("   "));
    assertTrue(assertThrows(CapabilityFilterException.class, () -> CapabilityFilter.parse("(gpu)")).getMessage()
      .contains("position 4"));
  }

  @Test
  void es_d11_null_arguments_are_invalid_calls() {
    assertThrows(TengriInvalidCallException.class, () -> CapabilityFilter.parse(null));
    assertThrows(TengriInvalidCallException.class, () -> CapabilityFilter.parse("(a=1)").matches(null));
  }
}
