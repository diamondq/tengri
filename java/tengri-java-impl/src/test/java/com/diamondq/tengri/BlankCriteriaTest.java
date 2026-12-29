package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** EO-D21: a null or blank criteria matches every instance. */
class BlankCriteriaTest {

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
  }

  private static int starts(FakeShim shim) {
    return (int) shim.calls.stream().filter(c -> c.equals("start")).count();
  }

  private static List<String> greetings(List<TengriInstance<Greeter>> found) {
    List<String> result = new ArrayList<>();
    for (TengriInstance<Greeter> one : found) {
      result.add(one.plugin().greet());
    }
    return result;
  }

  @Test
  void eo_d21_find_with_a_null_or_blank_criteria_lists_every_running_instance_and_starts_none() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p0", "Greeter", Map.of());
    shim.running("p1", "Greeter", Map.of("x", flag(true)), "one");
    shim.running("p2", "Greeter", Map.of(), "two");
    shim.running("other", "Other", Map.of(), "skipped");
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertEquals(List.of("one", "two"), greetings(provider.find(null)));
    assertEquals(List.of("one", "two"), greetings(provider.find("  ")));
    assertEquals(List.of("one", "two"), greetings(provider.find("")));
    assertEquals(0, starts(shim));
  }

  @Test
  void eo_d21_find_lists_the_instances_in_the_order_of_the_shims() {
    FakeShim first = new FakeShim("a");
    FakeShim second = new FakeShim("b");
    first.running("p", "Greeter", Map.of(), "first");
    second.running("p", "Greeter", Map.of(), "second");
    Tengri tengri = TengriImpl.builder().shimForTest("one", first, new PluginShimConfig(Map.of()))
      .shimForTest("two", second, new PluginShimConfig(Map.of())).build();
    assertEquals(List.of("first", "second"), greetings(tengri.provider(Greeter.class).find(null)));
  }

  @Test
  void eo_d21_get_never_gives_the_first_running_instance_or_none() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p0", "Greeter", Map.of());
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertTrue(provider.get(null, StartPolicy.NEVER).isEmpty());
    assertTrue(provider.get(" ", StartPolicy.NEVER).isEmpty());
    assertEquals(0, starts(shim));
    shim.running("p1", "Greeter", Map.of(), "one");
    shim.running("p2", "Greeter", Map.of(), "two");
    assertEquals("one", provider.get(null, StartPolicy.NEVER).orElseThrow().plugin().greet());
    assertEquals(0, starts(shim));
  }

  @Test
  void eo_d21_get_if_none_gives_the_first_running_instance_or_starts_the_first_plugin() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p0", "Greeter", Map.of());
    shim.plugin("p9", "Greeter", Map.of());
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    Optional<TengriInstance<Greeter>> started = provider.get(null, StartPolicy.IF_NONE);
    assertEquals("p0", started.orElseThrow().instance().plugin().pluginId());
    assertEquals(1, starts(shim));
    Optional<TengriInstance<Greeter>> again = provider.get("", StartPolicy.IF_NONE);
    assertEquals(started.orElseThrow().instance().instanceId(), again.orElseThrow().instance().instanceId());
    assertEquals(1, starts(shim));
  }

  @Test
  void eo_d21_get_always_starts_the_first_plugin_even_when_instances_run() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p0", "Greeter", Map.of());
    shim.running("p0", "Greeter", Map.of(), "running");
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    Optional<TengriInstance<Greeter>> started = provider.get(null, StartPolicy.ALWAYS);
    assertEquals("p0", started.orElseThrow().instance().plugin().pluginId());
    assertEquals(1, starts(shim));
    assertEquals(2, provider.find(null).size());
  }

  @Test
  void eo_d21_a_non_blank_bad_filter_still_raises_an_invalid_call() {
    TengriProvider<Greeter> provider = host(new FakeShim("a")).provider(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> provider.find("(x"));
    assertThrows(TengriInvalidCallException.class, () -> provider.get("bad", StartPolicy.NEVER));
  }
}
