package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ES-D21 and JH-D33: the capability filter on an enum, with the capability types of a contract.
 */
class EnumFilterTest {

  /** The capability types of a fake contract, as the generator writes them. */
  private static final Map<String, String> TYPES = Map.of("mode", "Mode", "modes", "[Mode]", "name", "text", "version",
    "int", "ok", "bool", "tags", "[text]");

  private static final Map<String, Object> CAPS = Map.of("mode", "FAST", "modes", List.of("FAST", "SLOW"), "name",
    "alpha", "version", 3L, "ok", true, "tags", List.of("a", "b"));

  private static boolean m(String filter, Map<String, String> types) {
    return CapabilityFilter.parse(filter).matches(CAPS, types);
  }

  @Test
  void es_d21_equals_compares_an_enum_by_name() {
    assertTrue(m("(mode=FAST)", TYPES));
    assertFalse(m("(mode=SLOW)", TYPES));
    assertFalse(m("(mode=fast)", TYPES));
    assertTrue(m("(!(mode=SLOW))", TYPES));
  }

  @Test
  void jh_d33_ge_and_le_are_false_on_an_enum_with_the_types() {
    assertFalse(m("(mode>=FAST)", TYPES));
    assertFalse(m("(mode<=FAST)", TYPES));
    assertFalse(m("(mode>=A)", TYPES));
    assertFalse(m("(modes>=FAST)", TYPES));
    assertFalse(m("(modes<=SLOW)", TYPES));
  }

  @Test
  void jh_d33_without_the_types_an_enum_is_compared_as_text() {
    assertTrue(m("(mode>=FAST)", null));
    assertTrue(m("(mode<=ZZZ)", null));
    assertTrue(m("(mode=FAST)", null));
    assertTrue(m("(mode>=A)", Map.of()));
    assertTrue(CapabilityFilter.parse("(mode>=FAST)").matches(CAPS));
  }

  @Test
  void es_d21_a_list_matches_when_an_element_matches() {
    assertTrue(m("(modes=FAST)", TYPES));
    assertTrue(m("(modes=SLOW)", TYPES));
    assertFalse(m("(modes=MEDIUM)", TYPES));
  }

  @Test
  void es_d21_an_unknown_name_never_matches() {
    assertFalse(m("(mode=NOPE)", TYPES));
    assertFalse(m("(modes=NOPE)", TYPES));
    assertFalse(m("(missing=FAST)", TYPES));
  }

  @Test
  void jh_d33_other_types_compare_as_before_with_the_types() {
    assertTrue(m("(name>=alpha)", TYPES));
    assertTrue(m("(name<=beta)", TYPES));
    assertTrue(m("(version>=2)", TYPES));
    assertFalse(m("(ok>=true)", TYPES));
    assertTrue(m("(tags=b)", TYPES));
  }

  /** A fake contract with an enum capability and its generated typed form. */
  @Contract("com.diamondq.tengri.test.Moody")
  interface Moody extends TengriHostApiTest.Greeter {
  }

  /** What the generator writes beside {@link Moody}: the types of its capabilities. */
  public record MoodyCapabilities(String mode) {
    public static final Map<String, String> TYPES = Map.of("mode", "Mode");
  }

  @Test
  void jh_d33_the_provider_of_an_contract_gives_its_types() {
    FakeShim shim = new FakeShim("a");
    InstanceRef made = shim.running("p", "com.diamondq.tengri.test.Moody", Map.of("mode", new CapabilityValue(null, null, "FAST", null)),
      "hi");
    shim.objects.put(made.instanceId(), (Moody) () -> "hi");
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    ComponentFinder<Moody> finder = tengri.finder(Moody.class);
    assertEquals(1, finder.find("(mode=FAST)").size());
    assertTrue(finder.find("(mode>=FAST)").isEmpty());
    assertTrue(finder.find("(mode=NOPE)").isEmpty());
  }
}
