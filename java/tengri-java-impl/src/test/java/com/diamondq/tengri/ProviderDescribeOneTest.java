package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ProviderRecheckTest.OwnValuesShim;
import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginDescription;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** EO-D29: the provider describes one candidate at a time and stops at the first started match. */
class ProviderDescribeOneTest {

  /** A shim whose describe fails for one plugin. */
  static class FailingDescribeShim extends OwnValuesShim {
    FailingDescribeShim(String prefix) {
      super(prefix);
    }

    @Override
    public PluginDescription describe(PluginRef plugin) {
      if ("bad".equals(plugin.pluginId())) {
        // FakeShim.describe declares no checked error, so the error is thrown without the declaration
        ProviderDescribeOneTest.<RuntimeException>sneaky(new PluginNotFoundException(plugin.pluginId()));
      }
      return super.describe(plugin);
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
    return TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
  }

  private static long count(FakeShim shim, String call) {
    return shim.calls.stream().filter(call::equals).count();
  }

  @Test
  void eo_d29_a_first_match_is_started_and_the_plugins_after_it_are_not_described() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    Optional<TengriInstance<Greeter>> found =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS);
    assertEquals("p1", found.orElseThrow().instance().plugin().pluginId());
    assertEquals(1, count(shim, "describe"));
    assertEquals(1, count(shim, "discover"));
  }

  @Test
  void eo_d29_a_plugin_that_does_not_match_is_skipped() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(false)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    Optional<TengriInstance<Greeter>> found =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS);
    assertEquals("p2", found.orElseThrow().instance().plugin().pluginId());
    assertEquals(2, count(shim, "describe"));
    assertEquals(1, count(shim, "start"));
  }

  @Test
  void eo_d29_every_plugin_is_described_at_most_once() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    shim.ownValues.put("p2", Map.of("x", flag(false)));
    assertFalse(host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS).isPresent());
    assertEquals(2, count(shim, "describe"));
    assertEquals(2, count(shim, "start"));
  }

  @Test
  void eo_d29_a_start_that_does_not_match_goes_on_to_the_next_plugin_and_stops_there() {
    OwnValuesShim shim = new OwnValuesShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p3", "Greeter", Map.of("x", flag(true)));
    shim.ownValues.put("p1", Map.of("x", flag(false)));
    Optional<TengriInstance<Greeter>> found =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS);
    assertEquals("p2", found.orElseThrow().instance().plugin().pluginId());
    assertEquals(2, count(shim, "describe"));
    assertEquals(2, count(shim, "start"));
  }

  @Test
  void eo_d29_a_plugin_that_cannot_be_described_fails_the_call() {
    FailingDescribeShim shim = new FailingDescribeShim("a");
    shim.plugin("bad", "Greeter", Map.of("x", flag(true)));
    shim.plugin("p2", "Greeter", Map.of("x", flag(true)));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertThrows(TengriException.class, () -> provider.get("(x=true)", StartPolicy.ALWAYS));
    assertTrue(shim.calls.stream().noneMatch("start"::equals));
  }

  @Test
  void eo_d29_a_plugin_after_the_match_is_not_described_even_when_it_would_fail() {
    FailingDescribeShim shim = new FailingDescribeShim("a");
    shim.plugin("p1", "Greeter", Map.of("x", flag(true)));
    shim.plugin("bad", "Greeter", Map.of("x", flag(true)));
    List<String> ids = new ArrayList<>();
    ids.add(host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS).orElseThrow().instance()
      .plugin().pluginId());
    assertEquals(List.of("p1"), ids);
  }
}
