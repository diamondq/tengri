package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * JE-D1, JE-D2 and JH-D22: the embedded plugins in the host, run with a fake embedded shim that also implements the
 * registry.
 */
class EmbeddedPluginHostTest {

  /** A fake embedded shim: it keeps the registered plugins and the instances, and records its calls in order. */
  static final class FakeEmbeddedShim
    extends TengriHostApiTest.FakeShim
    implements EmbeddedPluginRegistry {

    final List<String> events = new ArrayList<>();
    final List<EmbeddedPlugin> registered = new ArrayList<>();

    FakeEmbeddedShim() {
      super("e");
    }

    @Override
    public void register(EmbeddedPlugin plugin) {
      events.add("register " + plugin.pluginId());
      registered.add(plugin);
    }

    @Override
    public void remove(String pluginId) {
      events.add("remove " + pluginId);
      registered.removeIf(p -> p.pluginId().equals(pluginId));
    }

    @Override
    public void configShim(PluginShimConfig config) {
      events.add("configShim");
      super.configShim(config);
    }

    @Override
    public void stop(PluginInstance instance) {
      events.add("stop " + instance.instanceId());
      super.stop(instance);
    }
  }

  private static EmbeddedPlugin plugin(String id) {
    return EmbeddedPlugin.of(id, Greeter.class, null, null, false, false, config -> (Greeter) () -> id);
  }

  private static TengriImpl.Builder builder(FakeEmbeddedShim shim) {
    return TengriImpl.builder().shimForTest(TengriImpl.EMBEDDED_SHIM_NAME, shim, new PluginShimConfig(Map.of()));
  }

  @Test
  void je_d1_helper_fills_the_interface_id_from_the_annotation() {
    EmbeddedPlugin made = EmbeddedPlugin.of("p", Greeter.class, Map.of("a", new CapabilityValue(true, null, null, null)),
      null, true, true, config -> "x");
    assertEquals("Greeter", made.interfaceId());
    assertEquals("p", made.pluginId());
    assertTrue(made.autoStart());
    assertTrue(made.ownsObject());
    assertTrue(made.entries().isEmpty());
    assertEquals(1, made.capabilities().size());
  }

  @Test
  void je_d1_helper_and_record_reject_bad_arguments() {
    assertThrows(TengriInvalidCallException.class,
      () -> EmbeddedPlugin.of("p", Runnable.class, null, null, false, false, config -> "x"));
    assertThrows(TengriInvalidCallException.class,
      () -> EmbeddedPlugin.of("p", null, null, null, false, false, config -> "x"));
    assertThrows(TengriInvalidCallException.class, () -> new EmbeddedPlugin("", "G", null, null, false, false, c -> "x"));
    assertThrows(TengriInvalidCallException.class, () -> new EmbeddedPlugin("p", "G", null, null, false, false, null));
    assertThrows(TengriInvalidCallException.class, () -> TengriImpl.builder().embeddedPlugin(null));
  }

  @Test
  void je_d2_builder_registers_each_plugin_before_config_shim() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    builder(shim).embeddedPlugin(plugin("one")).embeddedPlugin(plugin("two")).build();
    assertEquals(List.of("register one", "register two", "configShim"), shim.events);
  }

  @Test
  void je_d1_duplicate_plugin_id_fails_at_build() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    TengriImpl.Builder builder = builder(shim).embeddedPlugin(plugin("one")).embeddedPlugin(plugin("one"));
    TengriException e = assertThrows(TengriException.class, builder::build);
    assertTrue(e.getMessage().contains("one"), e.getMessage());
    assertTrue(shim.events.isEmpty(), "nothing is registered or configured: " + shim.events);
  }

  @Test
  void je_d2_later_registration_and_removal_reach_the_registry() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    Tengri tengri = builder(shim).build();
    shim.events.clear();
    tengri.embeddedPlugin(plugin("late"));
    assertEquals(List.of("register late"), shim.events);
    tengri.removeEmbeddedPlugin("late");
    assertEquals(List.of("register late", "remove late"), shim.events);
    assertTrue(shim.registered.isEmpty());
    // the id is free again
    tengri.embeddedPlugin(plugin("late"));
    assertEquals(1, shim.registered.size());
  }

  @Test
  void je_d1_duplicate_at_a_later_call_raises_and_registers_nothing() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    Tengri tengri = builder(shim).embeddedPlugin(plugin("one")).build();
    TengriException e = assertThrows(TengriException.class, () -> tengri.embeddedPlugin(plugin("one")));
    assertTrue(e.getMessage().contains("one"), e.getMessage());
    assertEquals(1, shim.registered.size());
    assertThrows(TengriInvalidCallException.class, () -> tengri.embeddedPlugin(null));
    assertThrows(TengriInvalidCallException.class, () -> tengri.removeEmbeddedPlugin(null));
  }

  @Test
  void je_d1_removal_stops_the_running_instances_of_that_plugin_first() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    Tengri tengri = builder(shim).embeddedPlugin(plugin("one")).embeddedPlugin(plugin("two")).build();
    PluginInstance a = shim.running("one", "Greeter", Map.of(), "a");
    PluginInstance b = shim.running("one", "Greeter", Map.of(), "b");
    PluginInstance c = shim.running("two", "Greeter", Map.of(), "c");
    shim.events.clear();
    tengri.removeEmbeddedPlugin("one");
    assertEquals(List.of("stop " + a.instanceId(), "stop " + b.instanceId(), "remove one"), shim.events);
    assertEquals(List.of(c), shim.running());
    // an unknown id is ignored
    shim.events.clear();
    tengri.removeEmbeddedPlugin("none");
    assertTrue(shim.events.isEmpty());
  }

  @Test
  void jh_d22_without_an_embedded_shim_a_later_registration_raises() {
    FakeShimOnly other = new FakeShimOnly();
    Tengri tengri = TengriImpl.builder().shimForTest("other", other, new PluginShimConfig(Map.of())).build();
    assertThrows(TengriException.class, () -> tengri.embeddedPlugin(plugin("one")));
    assertThrows(TengriException.class, () -> tengri.removeEmbeddedPlugin("one"));
    assertThrows(TengriException.class,
      () -> TengriImpl.builder().shimForTest("other", other, new PluginShimConfig(Map.of())).embeddedPlugin(plugin("one"))
        .build());
  }

  @Test
  void jh_d22_build_without_the_embedded_class_and_with_a_plugin_raises() {
    // the shim classes are not on the class path of the core API (JH-D2)
    TengriException e = assertThrows(TengriException.class, () -> TengriImpl.builder().embeddedPlugin(plugin("one")).build());
    assertTrue(e.getMessage().contains("com.diamondq.tengri.shim.embedded.EmbeddedPluginShim"), e.getMessage());
  }

  @Test
  void jh_d22_find_lists_the_embedded_instances_first_and_the_same_plugin_id_is_no_clash() throws Exception {
    FakeEmbeddedShim embedded = new FakeEmbeddedShim();
    TengriHostApiTest.FakeShim jar = new TengriHostApiTest.FakeShim("j");
    // the jar shim is added first on purpose: the embedded shim still comes first
    Tengri tengri = TengriImpl.builder().shimForTest("jar", jar, new PluginShimConfig(Map.of()))
      .shimForTest(TengriImpl.EMBEDDED_SHIM_NAME, embedded, new PluginShimConfig(Map.of())).build();
    Map<String, CapabilityValue> values = Map.of("a", new CapabilityValue(true, null, null, null));
    jar.running("p", "Greeter", values, "from jar");
    embedded.running("p", "Greeter", values, "from embedded");
    List<TengriInstance<Greeter>> found = tengri.provider(Greeter.class).find("(a=true)");
    assertEquals(2, found.size());
    assertEquals("from embedded", found.get(0).plugin().greet());
    assertTrue(found.get(0).instance().instanceId().startsWith("embedded:"));
    assertEquals("from jar", found.get(1).plugin().greet());
    assertTrue(found.get(1).instance().instanceId().startsWith("jar:"));
    assertFalse(found.get(0).instance().instanceId().equals(found.get(1).instance().instanceId()));
    assertEquals(new PluginRef("p", "Greeter"), found.get(0).instance().plugin());
  }

  /** A fake shim that is not an embedded shim. */
  static final class FakeShimOnly
    extends TengriHostApiTest.FakeShim {
    FakeShimOnly() {
      super("o");
    }
  }

  @Test
  void je_d1_factory_gets_the_config() {
    PluginConfig seen = new PluginConfig(Map.of("k", "v"));
    List<PluginConfig> given = new ArrayList<>();
    EmbeddedPlugin made = EmbeddedPlugin.of("p", Greeter.class, null, null, false, false, config -> {
      given.add(config);
      return (Greeter) () -> "x";
    });
    made.factory().apply(seen);
    assertEquals(List.of(seen), given);
  }
}
