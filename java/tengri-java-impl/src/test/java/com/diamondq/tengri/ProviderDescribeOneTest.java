package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ProviderRecheckTest.OwnValuesShim;
import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** EO-D29: the finder describes one candidate at a time and stops at the first started match. */
class ProviderDescribeOneTest {

  /** A shim whose describe fails for one component. */
  static class FailingDescribeShim extends OwnValuesShim {
    FailingDescribeShim(String prefix) {
      super(prefix);
    }

    @Override
    public ComponentDescription describe(ComponentRef component) {
      if ("bad".equals(component.componentId())) {
        // FakeShim.describe declares no checked error, so the error is thrown without the declaration
        ProviderDescribeOneTest.<RuntimeException>sneaky(new ComponentNotFoundException(component.componentId()));
      }
      return super.describe(component);
    }
  }

  @SuppressWarnings("unchecked")
  private static <E extends Throwable> void sneaky(Throwable e) throws E {
    throw (E) e;
  }

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  private static long count(FakeShim shim, String call) {
    return shim.calls.stream().filter(call::equals).count();
  }

  @Test
  void eo_d29_a_first_match_is_started_and_the_components_after_it_are_not_described() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    Optional<InstanceEntry<Greeter>> found =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS);
    assertEquals("p1", found.orElseThrow().ref().component().componentId());
    assertEquals(1, count(shim, "describe"));
    assertEquals(1, count(shim, "discover"));
  }

  @Test
  void eo_d29_a_component_that_does_not_match_is_skipped() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(false)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    Optional<InstanceEntry<Greeter>> found =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS);
    assertEquals("p2", found.orElseThrow().ref().component().componentId());
    assertEquals(2, count(shim, "describe"));
    assertEquals(1, count(shim, "start"));
  }

  @Test
  void eo_d29_every_component_is_described_at_most_once() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    shim.ownValues.put("p2", Map.of("x", flag(false)));
    assertFalse(host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS).isPresent());
    assertEquals(2, count(shim, "describe"));
    assertEquals(2, count(shim, "start"));
  }

  @Test
  void eo_d29_a_start_that_does_not_match_goes_on_to_the_next_component_and_stops_there() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p3", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    Optional<InstanceEntry<Greeter>> found =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS);
    assertEquals("p2", found.orElseThrow().ref().component().componentId());
    assertEquals(2, count(shim, "describe"));
    assertEquals(2, count(shim, "start"));
  }

  @Test
  void eo_d39_a_component_that_cannot_be_described_goes_on_to_the_next_candidate() {
    // EO-D39 point 2 modifies EO-D29 point 3: the call goes on, and fails only when no candidate starts
    FailingDescribeShim shim = new FailingDescribeShim("a");
    shim.component("bad", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("p2", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertEquals("p2", finder.acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow().ref().component().componentId());
  }

  @Test
  void eo_d39_when_every_component_that_matches_cannot_be_described_the_call_fails() {
    FailingDescribeShim shim = new FailingDescribeShim("a");
    shim.component("bad", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    TengriException error = assertThrows(TengriException.class, () -> finder.acquire("(x=true)", StartPolicy.ALWAYS));
    assertTrue(error.getCause().getCause() instanceof com.diamondq.tengri.shim.ComponentNotFoundException);
    assertTrue(shim.calls.stream().noneMatch("start"::equals));
  }

  @Test
  void eo_d29_a_component_after_the_match_is_not_described_even_when_it_would_fail() {
    FailingDescribeShim shim = new FailingDescribeShim("a");
    shim.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("bad", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    List<String> ids = new ArrayList<>();
    ids.add(host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow().ref()
      .component().componentId());
    assertEquals(List.of("p1"), ids);
  }
}
