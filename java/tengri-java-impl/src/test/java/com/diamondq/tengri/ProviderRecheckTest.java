package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** EO-D23 point 3 and EO-D24: the finder checks the filter again on the values of a new instance. */
class ProviderRecheckTest {

  /** A shim whose instances have values of their own, which can differ from those of the descriptor. */
  static class OwnValuesShim extends FakeShim {
    final Map<String, Map<String, CapabilityValue>> ownValues = new HashMap<>();

    OwnValuesShim(String prefix) {
      super(prefix);
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) throws ComponentFailedException {
      InstanceRef made = super.start(component, config);
      Map<String, CapabilityValue> own = ownValues.get(component.componentId());
      if (own == null) {
        return made;
      }
      InstanceRef changed = new InstanceRef(made.instanceId(), made.component(), own, null);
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
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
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
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    Optional<InstanceEntry<Greeter>> found =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS);
    assertTrue(found.isPresent());
    assertEquals(1, calls(shim, "start").size());
    assertTrue(calls(shim, "stop").isEmpty());
  }

  @Test
  void eo_d24_a_start_that_does_not_match_is_stopped_and_the_next_candidate_is_tried() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    Optional<InstanceEntry<Greeter>> found =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS);
    assertTrue(found.isPresent());
    assertEquals("p2", found.get().ref().component().componentId());
    assertEquals(2, calls(shim, "start").size());
    assertEquals(List.of("stop a1"), calls(shim, "stop"));
    assertEquals(1, shim.instances.size());
  }

  @Test
  void eo_d24_every_candidate_failing_gives_none_and_no_more_starts_than_candidates() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    shim.ownValues.put("p2", Map.of("x", flag(false)));
    Optional<InstanceEntry<Greeter>> found =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS);
    assertFalse(found.isPresent());
    assertEquals(2, calls(shim, "start").size());
    assertEquals(2, calls(shim, "stop").size());
    assertTrue(shim.instances.isEmpty());
  }

  @Test
  void eo_d24_no_candidate_starts_nothing() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(false)));
    assertFalse(host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS).isPresent());
    assertTrue(calls(shim, "start").isEmpty());
  }

  @Test
  void eo_d24_a_descriptor_that_matches_and_an_answer_that_does_not_with_if_none() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("kind", text("a")));
    shim.ownValues.put("p1", Map.of("kind", text("b")));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertFalse(finder.acquire("(kind=a)", StartPolicy.IF_NONE).isPresent());
    // a mismatch is not remembered (EO-D24 point 3): the same call starts the candidate again
    assertFalse(finder.acquire("(kind=a)", StartPolicy.IF_NONE).isPresent());
    assertEquals(2, calls(shim, "start").size());
    shim.ownValues.put("p1", Map.of("kind", text("a")));
    assertTrue(finder.acquire("(kind=a)", StartPolicy.IF_NONE).isPresent());
  }

  @Test
  void eo_d24_a_candidate_is_tried_at_most_once_in_a_call_even_when_an_answer_would_change() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    assertFalse(host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS).isPresent());
    assertEquals(1, calls(shim, "start").size());
  }

  @Test
  void eo_d23_component_id_is_added_after_an_answer() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    // the answer has no componentId, and the filter still sees it
    shim.ownValues.put("p1", Map.of("x", flag(true)));
    assertTrue(host(shim).finder(Greeter.class).acquire("(&(x=true)(componentId=p1))", StartPolicy.ALWAYS).isPresent());
    assertFalse(host(shim).finder(Greeter.class).acquire("(&(x=true)(componentId=other))", StartPolicy.ALWAYS)
      .isPresent());
  }

  @Test
  void eo_d23_an_answer_cannot_set_the_component_id() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(true), "componentId", text("other")));
    assertTrue(host(shim).finder(Greeter.class).acquire("(componentId=p1)", StartPolicy.ALWAYS).isPresent());
  }
}
