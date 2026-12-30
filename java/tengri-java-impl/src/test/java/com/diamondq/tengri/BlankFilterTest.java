package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** EO-D21: a null or blank filter matches every instance. */
class BlankFilterTest {

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  private static int starts(FakeShim shim) {
    return (int) shim.calls.stream().filter(c -> c.equals("start")).count();
  }

  private static List<String> greetings(List<InstanceEntry<Greeter>> found) {
    List<String> result = new ArrayList<>();
    for (InstanceEntry<Greeter> one : found) {
      result.add(one.instance().greet());
    }
    return result;
  }

  @Test
  void eo_d21_find_with_a_null_or_blank_filter_lists_every_running_instance_and_starts_none() {
    FakeShim shim = new FakeShim("a");
    shim.component("p0", "com.diamondq.tengri.test.Greeter", Map.of());
    shim.running("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "one");
    shim.running("p2", "com.diamondq.tengri.test.Greeter", Map.of(), "two");
    shim.running("other", "com.diamondq.tengri.test.Other", Map.of(), "skipped");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertEquals(List.of("one", "two"), greetings(finder.find(null)));
    assertEquals(List.of("one", "two"), greetings(finder.find("  ")));
    assertEquals(List.of("one", "two"), greetings(finder.find("")));
    assertEquals(0, starts(shim));
  }

  @Test
  void eo_d21_find_lists_the_instances_in_the_order_of_the_shims() {
    FakeShim first = new FakeShim("a");
    FakeShim second = new FakeShim("b");
    first.running("p", "com.diamondq.tengri.test.Greeter", Map.of(), "first");
    second.running("p", "com.diamondq.tengri.test.Greeter", Map.of(), "second");
    Tengri tengri = TengriImpl.builder().shimForTest("one", first, new ShimConfig(Map.of()))
      .shimForTest("two", second, new ShimConfig(Map.of())).build();
    assertEquals(List.of("first", "second"), greetings(tengri.finder(Greeter.class).find(null)));
  }

  @Test
  void eo_d21_get_never_gives_the_first_running_instance_or_none() {
    FakeShim shim = new FakeShim("a");
    shim.component("p0", "com.diamondq.tengri.test.Greeter", Map.of());
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertTrue(finder.acquire(null, StartPolicy.NEVER).isEmpty());
    assertTrue(finder.acquire(" ", StartPolicy.NEVER).isEmpty());
    assertEquals(0, starts(shim));
    shim.running("p1", "com.diamondq.tengri.test.Greeter", Map.of(), "one");
    shim.running("p2", "com.diamondq.tengri.test.Greeter", Map.of(), "two");
    assertEquals("one", finder.acquire(null, StartPolicy.NEVER).orElseThrow().instance().greet());
    assertEquals(0, starts(shim));
  }

  @Test
  void eo_d21_get_if_none_gives_the_first_running_instance_or_starts_the_first_component() {
    FakeShim shim = new FakeShim("a");
    shim.component("p0", "com.diamondq.tengri.test.Greeter", Map.of());
    shim.component("p9", "com.diamondq.tengri.test.Greeter", Map.of());
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    Optional<InstanceEntry<Greeter>> started = finder.acquire(null, StartPolicy.IF_NONE);
    assertEquals("p0", started.orElseThrow().ref().component().componentId());
    assertEquals(1, starts(shim));
    Optional<InstanceEntry<Greeter>> again = finder.acquire("", StartPolicy.IF_NONE);
    assertEquals(started.orElseThrow().ref().instanceId(), again.orElseThrow().ref().instanceId());
    assertEquals(1, starts(shim));
  }

  @Test
  void eo_d21_get_always_starts_the_first_component_even_when_instances_run() {
    FakeShim shim = new FakeShim("a");
    shim.component("p0", "com.diamondq.tengri.test.Greeter", Map.of());
    shim.running("p0", "com.diamondq.tengri.test.Greeter", Map.of(), "running");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    Optional<InstanceEntry<Greeter>> started = finder.acquire(null, StartPolicy.ALWAYS);
    assertEquals("p0", started.orElseThrow().ref().component().componentId());
    assertEquals(1, starts(shim));
    assertEquals(2, finder.find(null).size());
  }

  @Test
  void eo_d21_a_non_blank_bad_filter_still_raises_an_invalid_call() {
    ComponentFinder<Greeter> finder = host(new FakeShim("a")).finder(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> finder.find("(x"));
    assertThrows(TengriInvalidCallException.class, () -> finder.acquire("bad", StartPolicy.NEVER));
  }
}
