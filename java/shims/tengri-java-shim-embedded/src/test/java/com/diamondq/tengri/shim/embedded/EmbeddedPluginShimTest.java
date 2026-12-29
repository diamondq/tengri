package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInstance;
import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriProvider;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginDescription;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginInstanceNotFoundException;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JE-D2 and JE-D3: the embedded shim as a plugin shim, directly and through the builder of the Tengri object.
 */
class EmbeddedPluginShimTest {

  @TengriInterface("Greeter")
  public interface Greeter {

    String greet();
  }

  /** A plugin object that counts its closes. */
  static final class Closing
    implements Greeter, AutoCloseable {

    final String name;

    int closed;

    Closing(String name) {
      this.name = name;
    }

    @Override
    public String greet() {
      return name;
    }

    @Override
    public void close() {
      closed++;
    }
  }

  private static EmbeddedPlugin greeter(String id) {
    return EmbeddedPlugin.of(id, Greeter.class, null, null, false, false, config -> (Greeter) () -> id);
  }

  private static EmbeddedPluginShim configured(EmbeddedPlugin... plugins) throws ConfigInvalidException {
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    for (EmbeddedPlugin plugin : plugins)
      shim.register(plugin);
    shim.configShim(new PluginShimConfig(Map.of()));
    return shim;
  }

  private static PluginRef ref(String id) {
    return new PluginRef(id, "Greeter");
  }

  private static PluginConfig config(String key, String value) {
    return new PluginConfig(Map.of(key, value));
  }

  // ---- JE-D3 point 1: the shim config and describe ----

  @Test
  void je_d3_describe_shim_has_no_entries_and_an_empty_config_succeeds() throws Exception {
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    assertTrue(shim.describeShim().entries().isEmpty());
    shim.configShim(new PluginShimConfig(Map.of()));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void je_d3_a_call_before_configShim_is_refused() {
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    shim.register(greeter("a"));
    assertThrows(ShimNotConfiguredException.class, () -> shim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> shim.start(ref("a"), null));
    assertThrows(ShimNotConfiguredException.class, shim::running);
  }

  @Test
  void je_d3_describe_gives_the_entries_and_the_capability_values() throws Exception {
    List<ConfigEntryDescription> entries = List.of(new ConfigEntryDescription("name", "A name", ConfigEntryKind.text,
      false, false, "x"));
    Map<String, CapabilityValue> caps = Map.of("gpu", new CapabilityValue(true, null, null, null));
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("a", Greeter.class, caps, entries, false, false, c -> (Greeter) () -> "a"));
    PluginDescription description = shim.describe(ref("a"));
    assertEquals(ref("a"), description.plugin());
    assertEquals(entries, description.entries());
    assertEquals(caps, description.capabilities());
    assertThrows(PluginNotFoundException.class, () -> shim.describe(ref("missing")));
    assertThrows(PluginNotFoundException.class, () -> shim.describe(new PluginRef("a", "Other")));
  }

  // ---- JE-D2 point 3: discover and the seed ----

  @Test
  void je_d2_discover_with_no_seed_is_a_full_result() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"), greeter("b"));
    DiscoverResult result = shim.discover(null);
    assertTrue(result.full());
    assertEquals(List.of(ref("a"), ref("b")), result.plugins());
    assertTrue(result.removed().isEmpty());
    assertTrue(shim.discover("").full());
  }

  @Test
  void je_d2_discover_with_the_current_seed_gives_nothing_new() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    DiscoverResult first = shim.discover(null);
    DiscoverResult second = shim.discover(first.seed());
    assertFalse(second.full());
    assertTrue(second.plugins().isEmpty());
    assertTrue(second.removed().isEmpty());
    assertEquals(first.seed(), second.seed());
  }

  @Test
  void je_d2_the_seed_changes_with_each_registration_and_removal() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    String s0 = shim.discover(null).seed();
    shim.register(greeter("b"));
    String s1 = shim.discover(null).seed();
    shim.remove("b");
    String s2 = shim.discover(null).seed();
    assertFalse(s0.equals(s1));
    assertFalse(s1.equals(s2));
    assertFalse(s0.equals(s2));
    shim.remove("missing");
    assertEquals(s2, shim.discover(null).seed());
  }

  @Test
  void je_d2_an_older_seed_gives_the_plugins_added_and_removed_since() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"), greeter("b"));
    String seed = shim.discover(null).seed();
    shim.register(greeter("c"));
    shim.remove("a");
    DiscoverResult result = shim.discover(seed);
    assertFalse(result.full());
    assertEquals(List.of(ref("c")), result.plugins());
    assertEquals(List.of(ref("a")), result.removed());
  }

  @Test
  void je_d2_a_plugin_added_and_removed_since_the_seed_is_not_reported_as_added() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    String seed = shim.discover(null).seed();
    shim.register(greeter("b"));
    shim.remove("b");
    DiscoverResult result = shim.discover(seed);
    assertTrue(result.plugins().isEmpty());
    assertEquals(List.of(ref("b")), result.removed());
  }

  @Test
  void je_d2_a_plugin_removed_and_registered_again_is_added_and_not_removed() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    String seed = shim.discover(null).seed();
    shim.remove("a");
    shim.register(greeter("a"));
    DiscoverResult result = shim.discover(seed);
    assertEquals(List.of(ref("a")), result.plugins());
    assertTrue(result.removed().isEmpty());
  }

  @Test
  void je_d2_an_unknown_seed_gives_a_full_result() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    assertTrue(shim.discover("garbage").full());
    assertTrue(shim.discover("tengri-embedded-seed-1:x:1").full());
    String other = configured(greeter("a")).discover(null).seed();
    DiscoverResult result = shim.discover(other);
    assertTrue(result.full());
    assertEquals(List.of(ref("a")), result.plugins());
  }

  @Test
  void je_d2_register_twice_is_refused() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    assertThrows(TengriException.class, () -> shim.register(greeter("a")));
  }

  // ---- JE-D3 point 2: the instances ----

  @Test
  void je_d3_two_instances_of_one_plugin_get_two_objects() throws Exception {
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("a", Greeter.class, null, null, false, false,
      c -> (Greeter) () -> c.settings().getOrDefault("name", "none")));
    PluginInstance one = shim.start(ref("a"), config("name", "one"));
    PluginInstance two = shim.start(ref("a"), config("name", "two"));
    assertFalse(one.instanceId().equals(two.instanceId()));
    assertEquals("one", ((Greeter) shim.resolve(one)).greet());
    assertEquals("two", ((Greeter) shim.resolve(two)).greet());
    assertNotSame(shim.resolve(one), shim.resolve(two));
    assertEquals(2, shim.running().size());
  }

  @Test
  void je_d3_a_factory_that_returns_one_object_shares_it() throws Exception {
    Greeter shared = () -> "shared";
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("a", Greeter.class, null, null, false, false, c -> shared));
    assertSame(shared, TengriProxy.unwrap(shim.resolve(shim.start(ref("a"), null))));
    assertSame(shared, TengriProxy.unwrap(shim.resolve(shim.start(ref("a"), null))));
  }

  @Test
  void je_d3_start_of_an_unknown_plugin_and_a_failing_factory_are_errors() throws Exception {
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("bad", Greeter.class, null, null, false, false, c -> {
        throw new IllegalStateException("boom");
      }), EmbeddedPlugin.of("null", Greeter.class, null, null, false, false, c -> null));
    assertThrows(PluginNotFoundException.class, () -> shim.start(ref("missing"), null));
    PluginFailedException failed = assertThrows(PluginFailedException.class, () -> shim.start(ref("bad"), null));
    assertEquals("bad", failed.pluginId());
    assertTrue(failed.reason().contains("boom"));
    assertThrows(PluginFailedException.class, () -> shim.start(ref("null"), null));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void je_d3_start_checks_a_required_entry() throws Exception {
    List<ConfigEntryDescription> entries = List.of(new ConfigEntryDescription("name", "A name", ConfigEntryKind.text,
      true, false, null));
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("a", Greeter.class, null, entries, false, false, c -> (Greeter) () -> "a"));
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> shim.start(ref("a"), null));
    assertEquals("name", ex.entry());
  }

  @Test
  void je_d3_stop_closes_an_owned_object_and_not_another() throws Exception {
    Closing owned = new Closing("owned");
    Closing notOwned = new Closing("not owned");
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("owned", Greeter.class, null, null, false, true, c -> owned),
      EmbeddedPlugin.of("other", Greeter.class, null, null, false, false, c -> notOwned));
    PluginInstance a = shim.start(ref("owned"), null);
    PluginInstance b = shim.start(ref("other"), null);
    shim.stop(a);
    shim.stop(b);
    assertEquals(1, owned.closed);
    assertEquals(0, notOwned.closed);
    assertTrue(shim.running().isEmpty());
    shim.stop(a);
    assertEquals(1, owned.closed);
    assertThrows(PluginInstanceNotFoundException.class, () -> shim.resolve(a));
  }

  // ---- JE-D3 point 3: restart and reconfigure ----

  @Test
  void je_d3_start_restart_and_reconfigure_give_the_config_to_the_factory() throws Exception {
    List<String> seen = new ArrayList<>();
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("a", Greeter.class, null, null, false, false, c -> {
      seen.add(c.settings().get("name"));
      return (Greeter) () -> c.settings().get("name");
    }));
    PluginInstance instance = shim.start(ref("a"), config("name", "one"));
    shim.restart(instance);
    assertEquals(List.of("one", "one"), seen);
    shim.reconfigure(instance, config("name", "two"));
    assertEquals(List.of("one", "one", "two"), seen);
    assertEquals("two", ((Greeter) shim.resolve(instance)).greet());
    shim.restart(instance);
    assertEquals("two", seen.get(3));
    assertEquals(1, shim.running().size());
  }

  @Test
  void je_d3_a_failed_reconfigure_keeps_the_old_object_and_config() throws Exception {
    Closing first = new Closing("first");
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("a", Greeter.class, null, null, false, true, c -> {
      if ("bad".equals(c.settings().get("name"))) throw new IllegalStateException("no");
      return c.settings().get("name") == null || c.settings().get("name").equals("first") ? first
        : new Closing(c.settings().get("name"));
    }));
    PluginInstance instance = shim.start(ref("a"), config("name", "first"));
    assertThrows(PluginFailedException.class, () -> shim.reconfigure(instance, config("name", "bad")));
    Object object = shim.resolve(instance);
    assertSame(first, TengriProxy.unwrap(object));
    assertEquals(0, first.closed);
    shim.reconfigure(instance, config("name", "next"));
    // JH-D41 point 2: the object that the host holds is the same, with the new object behind it
    assertSame(object, shim.resolve(instance));
    assertEquals("next", ((Greeter) shim.resolve(instance)).greet());
    assertEquals(1, first.closed);
  }

  @Test
  void je_d3_restart_of_an_unknown_instance_is_an_error() throws Exception {
    EmbeddedPluginShim shim = configured(greeter("a"));
    PluginInstance missing = new PluginInstance("nope", ref("a"), Map.of(), null);
    assertThrows(PluginInstanceNotFoundException.class, () -> shim.restart(missing));
    assertThrows(PluginInstanceNotFoundException.class, () -> shim.reconfigure(missing, null));
  }

  @Test
  void je_d3_an_instance_keeps_the_capability_values_of_its_registration() throws Exception {
    Map<String, CapabilityValue> caps = Map.of("gpu", new CapabilityValue(true, null, null, null), "n",
      new CapabilityValue(null, 3L, null, null));
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("a", Greeter.class, caps, null, false, false, c -> (Greeter) () -> "a"));
    PluginInstance started = shim.start(ref("a"), null);
    assertEquals(caps, started.capabilities());
    assertEquals(caps, shim.running().get(0).capabilities());
    shim.reconfigure(started, config("x", "y"));
    assertEquals(caps, shim.running().get(0).capabilities());
  }

  // ---- JE-D3 point 4: the auto start ----

  @Test
  void je_d3_an_auto_start_plugin_is_started_at_configShim_with_an_empty_config() throws Exception {
    List<Map<String, String>> seen = new ArrayList<>();
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    shim.register(EmbeddedPlugin.of("auto", Greeter.class, null, null, true, false, c -> {
      seen.add(c.settings());
      return (Greeter) () -> "auto";
    }));
    shim.register(greeter("manual"));
    assertEquals(0, seen.size());
    shim.configShim(new PluginShimConfig(Map.of()));
    assertEquals(List.of(Map.of()), seen);
    assertEquals(1, shim.running().size());
    assertEquals(ref("auto"), shim.running().get(0).plugin());
    shim.configShim(new PluginShimConfig(Map.of()));
    assertEquals(1, shim.running().size());
  }

  @Test
  void je_d3_an_auto_start_plugin_registered_later_is_started() throws Exception {
    EmbeddedPluginShim shim = configured();
    shim.register(EmbeddedPlugin.of("auto", Greeter.class, null, null, true, false, c -> (Greeter) () -> "auto"));
    assertEquals(1, shim.running().size());
    assertEquals("auto", ((Greeter) shim.resolve(shim.running().get(0))).greet());
  }

  @Test
  void je_d3_a_failing_auto_start_is_a_warning_and_the_registration_stands() throws Exception {
    EmbeddedPlugin failing = EmbeddedPlugin.of("auto", Greeter.class, null, null, true, false, c -> {
      throw new IllegalStateException("boom");
    });
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    shim.register(failing);
    shim.configShim(new PluginShimConfig(Map.of()));
    assertTrue(shim.running().isEmpty());
    assertEquals(List.of(ref("auto")), shim.discover(null).plugins());
    shim.register(EmbeddedPlugin.of("auto2", Greeter.class, null, null, true, false, c -> {
      throw new IllegalStateException("boom");
    }));
    assertTrue(shim.running().isEmpty());
    assertEquals(2, shim.discover(null).plugins().size());
  }

  // ---- removal ----

  @Test
  void je_d2_remove_closes_the_instances_of_the_plugin() throws Exception {
    Closing owned = new Closing("owned");
    EmbeddedPluginShim shim = configured(
      EmbeddedPlugin.of("a", Greeter.class, null, null, false, true, c -> owned), greeter("b"));
    PluginInstance a = shim.start(ref("a"), null);
    shim.start(ref("b"), null);
    shim.remove("a");
    assertEquals(1, owned.closed);
    assertEquals(1, shim.running().size());
    assertThrows(PluginInstanceNotFoundException.class, () -> shim.resolve(a));
    assertThrows(PluginNotFoundException.class, () -> shim.start(ref("a"), null));
  }

  // ---- through the builder of the Tengri object ----

  /** A filter that matches every plugin that has no capability zz. */
  private static final String ALL = "(!(zz=true))";

  private static Tengri.Builder builder(Path folder) {
    return Tengri.builder().jarShimConfig(new PluginShimConfig(Map.of("folder", folder.toString())));
  }

  @Test
  void je_d2_through_the_builder_a_host_gets_and_stops_an_instance(@TempDir Path folder) {
    Closing object = new Closing("hello");
    Tengri tengri = builder(folder).embeddedPlugin(EmbeddedPlugin.of("hello", Greeter.class,
      Map.of("gpu", new CapabilityValue(true, null, null, null)), null, false, true, c -> object)).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    assertTrue(provider.find(ALL).isEmpty());
    Optional<TengriInstance<Greeter>> got = provider.get("(&(gpu=true))", StartPolicy.ALWAYS);
    assertTrue(got.isPresent());
    assertSame(object, TengriProxy.unwrap(got.get().plugin()));
    assertEquals("hello", got.get().plugin().greet());
    assertEquals(1, provider.find(ALL).size());
    tengri.stop(got.get().instance());
    assertEquals(1, object.closed);
    assertTrue(provider.find(ALL).isEmpty());
  }

  @Test
  void je_d2_through_the_builder_a_later_registration_and_removal_reach_the_shim(@TempDir Path folder) {
    Tengri tengri = builder(folder).embeddedPlugin(greeter("first")).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    tengri.embeddedPlugin(greeter("second"));
    assertTrue(provider.get(ALL, StartPolicy.NEVER).isEmpty());
    assertTrue(provider.get(ALL, StartPolicy.ALWAYS).isPresent());
    assertEquals(1, provider.find(ALL).size());
    tengri.removeEmbeddedPlugin("first");
    tengri.removeEmbeddedPlugin("second");
    assertTrue(provider.find(ALL).isEmpty());
  }

  @Test
  void je_d3_through_the_builder_an_auto_start_plugin_is_running_at_build_and_after_a_later_registration(
    @TempDir Path folder) {
    Tengri tengri = builder(folder).embeddedPlugin(
      EmbeddedPlugin.of("auto", Greeter.class, null, null, true, false, c -> (Greeter) () -> "auto")).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    List<TengriInstance<Greeter>> found = provider.find(ALL);
    assertEquals(1, found.size());
    assertEquals("auto", found.get(0).plugin().greet());
    assertEquals("auto", found.get(0).instance().plugin().pluginId());
    tengri.embeddedPlugin(
      EmbeddedPlugin.of("late", Greeter.class, null, null, true, false, c -> (Greeter) () -> "late"));
    assertEquals(2, provider.find(ALL).size());
  }

  @Test
  void je_d3_through_the_builder_reconfigure_keeps_the_old_object_when_it_fails(@TempDir Path folder) {
    Tengri tengri = builder(folder).embeddedPlugin(EmbeddedPlugin.of("a", Greeter.class, null, null, false, false, c -> {
      if ("bad".equals(c.settings().get("name"))) throw new IllegalStateException("no");
      return (Greeter) () -> c.settings().getOrDefault("name", "none");
    })).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    TengriInstance<Greeter> started = provider.get(ALL, StartPolicy.ALWAYS, config("name", "one")).orElseThrow();
    assertThrows(TengriException.class, () -> tengri.reconfigure(started.instance(), config("name", "bad")));
    assertEquals("one", provider.find(ALL).get(0).plugin().greet());
    tengri.reconfigure(started.instance(), config("name", "two"));
    assertEquals("two", provider.find(ALL).get(0).plugin().greet());
  }
}
