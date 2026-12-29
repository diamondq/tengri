package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** EO-D23 point 3 and EO-D24: the provider checks the criteria again on the values of a new instance. */
class ProviderRecheckTest {

  /** A shim whose instances have values of their own, which can differ from those of the descriptor. */
  static class OwnValuesShim extends FakeShim {
    final Map<String, Map<String, CapabilityValue>> ownValues = new HashMap<>();

    OwnValuesShim(String prefix) {
      super(prefix);
    }

    @Override
    public PluginInstance start(PluginRef plugin, PluginConfig config) throws PluginFailedException {
      PluginInstance made = super.start(plugin, config);
      Map<String, CapabilityValue> own = ownValues.get(plugin.pluginId());
      if (own == null) {
        return made;
      }
      PluginInstance changed = new PluginInstance(made.instanceId(), made.plugin(), own, null);
      instances.put(changed.instanceId(), changed);
      return changed;
    }
  }

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static CapabilityValue text(String value) {
    return new CapabilityValue(null, null, value, null);
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
  }

  private static List<String> calls(FakeShim shim, String prefix) {
    List<String> result = new ArrayList<>();
    for (String call : shim.calls) {
      if (call.startsWith(prefix)) {
        result.add(call);
      }
    }
    return result;
  }

  @Test
  void eo_d24_a_start_that_matches_is_returned_with_no_stop() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    Optional<TengriInstance<Greeter>> found =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS);
    assertTrue(found.isPresent());
    assertEquals(1, calls(shim, "start").size());
    assertTrue(calls(shim, "stop").isEmpty());
  }

  @Test
  void eo_d24_a_start_that_does_not_match_is_stopped_and_the_next_candidate_is_tried() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    Optional<TengriInstance<Greeter>> found =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS);
    assertTrue(found.isPresent());
    assertEquals("p2", found.get().instance().plugin().pluginId());
    assertEquals(2, calls(shim, "start").size());
    assertEquals(List.of("stop a1"), calls(shim, "stop"));
    assertEquals(1, shim.instances.size());
  }

  @Test
  void eo_d24_every_candidate_failing_gives_none_and_no_more_starts_than_candidates() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    shim.ownValues.put("p2", Map.of("x", flag(false)));
    Optional<TengriInstance<Greeter>> found =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS);
    assertFalse(found.isPresent());
    assertEquals(2, calls(shim, "start").size());
    assertEquals(2, calls(shim, "stop").size());
    assertTrue(shim.instances.isEmpty());
  }

  @Test
  void eo_d24_no_candidate_starts_nothing() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(false)));
    assertFalse(host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS).isPresent());
    assertTrue(calls(shim, "start").isEmpty());
  }

  @Test
  void eo_d24_a_descriptor_that_matches_and_an_answer_that_does_not_with_if_none() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("kind", text("a")));
    shim.ownValues.put("p1", Map.of("kind", text("b")));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertFalse(provider.get("(kind=a)", StartPolicy.IF_NONE).isPresent());
    // a mismatch is not remembered (EO-D24 point 3): the same call starts the candidate again
    assertFalse(provider.get("(kind=a)", StartPolicy.IF_NONE).isPresent());
    assertEquals(2, calls(shim, "start").size());
    shim.ownValues.put("p1", Map.of("kind", text("a")));
    assertTrue(provider.get("(kind=a)", StartPolicy.IF_NONE).isPresent());
  }

  @Test
  void eo_d24_a_candidate_is_tried_at_most_once_in_a_call_even_when_an_answer_would_change() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    assertFalse(host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS).isPresent());
    assertEquals(1, calls(shim, "start").size());
  }

  @Test
  void eo_d23_plugin_id_is_added_after_an_answer() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    // the answer has no pluginId, and the filter still sees it
    shim.ownValues.put("p1", Map.of("x", flag(true)));
    assertTrue(host(shim).provider(Greeter.class).get("(&(x=true)(pluginId=p1))", StartPolicy.ALWAYS).isPresent());
    assertFalse(host(shim).provider(Greeter.class).get("(&(x=true)(pluginId=other))", StartPolicy.ALWAYS)
      .isPresent());
  }

  @Test
  void eo_d23_an_answer_cannot_set_the_plugin_id() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(true), "pluginId", text("other")));
    assertTrue(host(shim).provider(Greeter.class).get("(pluginId=p1)", StartPolicy.ALWAYS).isPresent());
  }
}
