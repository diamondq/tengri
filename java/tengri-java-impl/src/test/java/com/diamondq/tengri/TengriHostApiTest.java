package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.PluginShimConfigDescription;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * JH-D4, JH-D5, JH-D6, JH-D7, JH-D14, JH-D16, JH-D18, JH-D19, JH-D20, EO-D3, EO-D9 and EO-D18: the Java host API, run
 * with fake shims.
 */
class TengriHostApiTest {

  /** A fake plugin interface. */
  @TengriInterface("Greeter")
  interface Greeter {
    String greet();
  }

  /** A fake plugin interface with no annotation. */
  interface Plain {
    String plain();
  }

  private static final Map<String, CapabilityValue> NO_VALUES = Map.of();

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static ConfigEntryDescription required(String name, String defaultValue) {
    return new ConfigEntryDescription(name, name, ConfigEntryKind.text, true, false, defaultValue);
  }

  private static PluginConfig config(String... pairs) {
    Map<String, String> settings = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      settings.put(pairs[i], pairs[i + 1]);
    }
    return new PluginConfig(settings);
  }

  /** A fake shim: it keeps plugins and running instances, and records its calls. */
  static class FakeShim implements JavaPluginShim {
    final List<PluginRef> plugins = new ArrayList<>();
    final Map<String, Map<String, CapabilityValue>> pluginValues = new LinkedHashMap<>();
    final List<ConfigEntryDescription> shimEntries = new ArrayList<>();
    final List<ConfigEntryDescription> pluginEntries = new ArrayList<>();
    final Map<String, PluginInstance> instances = new LinkedHashMap<>();
    final Map<String, Object> objects = new LinkedHashMap<>();
    final List<String> calls = new ArrayList<>();
    final String prefix;
    int counter;
    boolean failStart;
    PluginShimConfig shimConfig;
    PluginConfig lastStartConfig;
    PluginConfig lastReconfigure;

    FakeShim(String prefix) {
      this.prefix = prefix;
    }

    void plugin(String pluginId, String interfaceId, Map<String, CapabilityValue> values) {
      PluginRef ref = new PluginRef(pluginId, interfaceId);
      plugins.add(ref);
      pluginValues.put(pluginId, values);
    }

    /** Makes an instance that the shim started on its own. */
    PluginInstance running(String pluginId, String interfaceId, Map<String, CapabilityValue> values,
      String greeting) {
      PluginInstance made = new PluginInstance(prefix + (++counter), new PluginRef(pluginId, interfaceId), values, null);
      instances.put(made.instanceId(), made);
      objects.put(made.instanceId(), (Greeter) () -> greeting);
      return made;
    }

    @Override
    public PluginShimConfigDescription describeShim() {
      calls.add("describeShim");
      return new PluginShimConfigDescription(shimEntries);
    }

    @Override
    public void configShim(PluginShimConfig config) {
      calls.add("configShim");
      shimConfig = config;
    }

    @Override
    public DiscoverResult discover(String seed) {
      calls.add("discover");
      return new DiscoverResult("s", List.copyOf(plugins), List.of(), true);
    }

    @Override
    public PluginDescription describe(PluginRef plugin) {
      calls.add("describe");
      return new PluginDescription(plugin, pluginEntries, pluginValues.getOrDefault(plugin.pluginId(), NO_VALUES));
    }

    @Override
    public PluginInstance start(PluginRef plugin, PluginConfig config) throws PluginFailedException {
      calls.add("start");
      lastStartConfig = config;
      if (failStart) {
        throw new PluginFailedException(plugin.pluginId(), "boom");
      }
      return running(plugin.pluginId(), plugin.interfaceId(), pluginValues.getOrDefault(plugin.pluginId(), NO_VALUES),
        "started " + counter);
    }

    @Override
    public void stop(PluginInstance instance) {
      calls.add("stop " + instance.instanceId());
      instances.remove(instance.instanceId());
      objects.remove(instance.instanceId());
    }

    @Override
    public void restart(PluginInstance instance) {
      calls.add("restart");
    }

    @Override
    public void reconfigure(PluginInstance instance, PluginConfig config) {
      calls.add("reconfigure " + instance.instanceId());
      lastReconfigure = config;
    }

    @Override
    public List<PluginInstance> running() {
      calls.add("running");
      return new ArrayList<>(instances.values());
    }

    @Override
    public Object resolve(PluginInstance instance) throws PluginInstanceNotFoundException {
      Object object = objects.get(instance.instanceId());
      if (object == null) {
        throw new PluginInstanceNotFoundException(instance.instanceId());
      }
      return object;
    }
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
  }

  @Test
  void jh_d6_jh_d14_provider_comes_from_a_built_object() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "Greeter", Map.of("gpu", flag(true)), "hello");
    Tengri tengri = host(shim);
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    List<TengriInstance<Greeter>> found = provider.find("(&(gpu=true))");
    assertEquals(1, found.size());
    assertEquals("hello", found.get(0).plugin().greet());
    assertEquals("p", found.get(0).instance().plugin().pluginId());
  }

  @Test
  void jh_d6_two_objects_share_no_state() {
    FakeShim first = new FakeShim("a");
    first.running("p", "Greeter", Map.of("x", flag(true)), "one");
    Tengri a = host(first);
    Tengri b = host(new FakeShim("b"));
    assertNotSame(a, b);
    assertEquals(1, a.provider(Greeter.class).find("(x=true)").size());
    assertTrue(b.provider(Greeter.class).find("(x=true)").isEmpty());
  }

  @Test
  void eo_d9_second_find_sees_a_changed_list_and_the_first_is_a_snapshot() {
    FakeShim shim = new FakeShim("a");
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    List<TengriInstance<Greeter>> before = provider.find("(x=true)");
    assertTrue(before.isEmpty());
    shim.running("p", "Greeter", Map.of("x", flag(true)), "late");
    assertTrue(before.isEmpty(), "the earlier list is a snapshot");
    assertEquals(1, provider.find("(x=true)").size());
  }

  @Test
  void jh_d14_jh_d20_provider_methods_are_find_get_and_stop() {
    List<String> names = new ArrayList<>();
    for (Method method : TengriProvider.class.getDeclaredMethods()) {
      assertFalse(method.getName().equals("select"), "ES-D12: the method is find");
      names.add(method.getName());
    }
    assertTrue(names.containsAll(List.of("find", "get", "stop")));
    assertEquals(1, TengriProvider.class.getTypeParameters().length);
  }

  @Test
  void jh_d7_invalid_call_raises_an_unchecked_error_at_once() {
    Tengri tengri = host(new FakeShim("a"));
    assertTrue(RuntimeException.class.isAssignableFrom(TengriException.class));
    assertThrows(TengriInvalidCallException.class, () -> tengri.provider(null));
    assertThrows(TengriInvalidCallException.class, () -> tengri.provider(String.class));
    assertThrows(TengriInvalidCallException.class, () -> TengriImpl.builder().jarShimConfig(null));
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> provider.find("(x"));
    assertThrows(TengriInvalidCallException.class, () -> provider.get(null, null));
    assertThrows(TengriInvalidCallException.class, () -> provider.get("(x=1)", null));
    assertThrows(TengriInvalidCallException.class, () -> provider.stop(null));
    assertThrows(TengriInvalidCallException.class, () -> tengri.reconfigure(null, config()));
  }

  @Test
  void jh_d7_unknown_method_raises_an_unchecked_error_at_once() {
    Tengri.requireMethod(Greeter.class, "greet");
    TengriUnknownMethodException e =
      assertThrows(TengriUnknownMethodException.class, () -> Tengri.requireMethod(Greeter.class, "nope"));
    assertEquals("nope", e.getMethodName());
    assertTrue(e instanceof RuntimeException);
    assertThrows(TengriInvalidCallException.class, () -> Tengri.requireMethod(Greeter.class, null));
  }

  @Test
  void eo_d3_host_api_has_no_way_to_name_a_placement() {
    List<String> names = new ArrayList<>();
    for (Class<?> type : List.of(Tengri.class, TengriImpl.Builder.class, TengriProvider.class)) {
      for (Method method : type.getDeclaredMethods()) {
        names.add(method.getName().toLowerCase());
      }
    }
    for (String name : names) {
      // JE-D1 point 2 names these two methods: they register or remove a plugin, and name no placement of a start
      if (name.equals("embeddedplugin") || name.equals("removeembeddedplugin")) {
        continue;
      }
      assertFalse(name.contains("placement") || name.contains("embedded") || name.contains("process")
        || name.contains("remote"), "no method names a placement: " + name);
    }
  }

  @Test
  void jh_d4_jh_d5_host_part_names_no_module_system_and_does_not_discover() throws Exception {
    Path folder = Path.of("../tengri-java-api/src/main/java/com/diamondq/tengri");
    assertTrue(Files.isDirectory(folder));
    assertFalse(Files.exists(folder.resolve("TengriPluginSource.java")), "JH-D16: TengriPluginSource is gone");
    try (Stream<Path> files = Files.list(folder)) {
      for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
        if (file.getFileName().toString().equals("package-info.java")) {
          continue;
        }
        String code = stripComments(Files.readString(file));
        // JH-D37 point 3 supersedes JH-D9 for the one class that finds the factory
        if (!file.getFileName().toString().equals("TengriFactories.java")) {
          assertFalse(code.contains("ServiceLoader"), file + " uses ServiceLoader");
        }
        assertFalse(code.contains("java.lang.module"), file + " uses the module system");
        assertFalse(code.contains("org.osgi"), file + " uses OSGi");
        assertFalse(code.contains("ModuleLayer"), file + " uses module layers");
        assertFalse(code.contains("java.class.path"), file + " scans the class path");
        assertFalse(code.contains("URLClassLoader"), file + " makes a class loader");
        assertFalse(code.contains("TengriPluginSource"), file + " names TengriPluginSource");
      }
    }
    assertFalse(Files.exists(Path.of("../tengri-java-api/src/main/java/module-info.java")), "no module-info.java");
  }

  // ---- JH-D16, JH-D19: the builder and the shims

  @Test
  void jh_d19_build_without_the_jar_shim_class_raises_an_unchecked_error() {
    TengriException e = assertThrows(TengriException.class, () -> TengriImpl.builder().build());
    assertTrue(e.getMessage().contains("Tengri JAR shim is not on the class path"), e.getMessage());
    assertTrue(e.getMessage().contains("com.diamondq.tengri.shim.jar.JarPluginShim"), e.getMessage());
  }

  @Test
  void jh_d16_jh_d19_build_checks_and_configures_each_shim() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(required("folder", null));
    PluginShimConfig config = new PluginShimConfig(Map.of("folder", "plugins"));
    TengriImpl.builder().shimForTest("fake", shim, config).build();
    assertEquals(List.of("describeShim", "configShim"), shim.calls);
    assertSame(config, shim.shimConfig);
  }

  @Test
  void jh_d18_config_shim_with_a_missing_required_entry_names_it_and_does_not_call_configShim() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(required("folder", null));
    TengriException e = assertThrows(TengriException.class,
      () -> TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build());
    ConfigInvalidException cause = (ConfigInvalidException) e.getCause();
    assertEquals("folder", cause.entry());
    assertTrue(e.getMessage().contains("folder"));
    assertFalse(shim.calls.contains("configShim"));
  }

  @Test
  void jh_d18_a_required_entry_with_a_default_is_not_an_error() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(required("folder", "plugins"));
    TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
    assertTrue(shim.calls.contains("configShim"));
  }

  @Test
  void jh_d18_an_optional_entry_may_be_absent() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(new ConfigEntryDescription("x", "x", ConfigEntryKind.text, false, false, null));
    TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
    assertTrue(shim.calls.contains("configShim"));
  }

  @Test
  void jh_d18_start_with_a_missing_required_entry_names_it_and_does_not_call_start() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    shim.pluginEntries.add(required("name", null));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    TengriException e =
      assertThrows(TengriException.class, () -> provider.get("(x=true)", StartPolicy.ALWAYS, config()));
    assertEquals("name", ((ConfigInvalidException) e.getCause()).entry());
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void jh_d18_a_required_plugin_entry_with_a_default_or_a_value_lets_start_run() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    shim.pluginEntries.add(required("name", "dflt"));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertTrue(provider.get("(x=true)", StartPolicy.ALWAYS).isPresent());
    shim.pluginEntries.set(0, required("name", null));
    assertTrue(provider.get("(x=true)", StartPolicy.ALWAYS, config("name", "n")).isPresent());
    assertEquals(2, shim.calls.stream().filter("start"::equals).count());
  }

  @Test
  void jh_d18_reconfigure_with_a_missing_required_entry_names_it_and_does_not_call_the_shim() {
    FakeShim shim = new FakeShim("a");
    PluginInstance made = shim.running("p", "Greeter", Map.of("x", flag(true)), "hi");
    shim.pluginEntries.add(required("name", null));
    Tengri tengri = host(shim);
    PluginInstance hosted = tengri.provider(Greeter.class).find("(x=true)").get(0).instance();
    TengriException e = assertThrows(TengriException.class, () -> tengri.reconfigure(hosted, config()));
    assertEquals("name", ((ConfigInvalidException) e.getCause()).entry());
    assertTrue(shim.calls.stream().noneMatch(c -> c.startsWith("reconfigure")));
    PluginConfig good = config("name", "n");
    tengri.reconfigure(hosted, good);
    assertEquals("reconfigure " + made.instanceId(), shim.calls.get(shim.calls.size() - 1));
    assertSame(good, shim.lastReconfigure);
  }

  @Test
  void jh_d19_instance_ids_are_unique_over_the_shims_and_stop_and_reconfigure_reach_the_right_shim() {
    FakeShim one = new FakeShim("i");
    FakeShim two = new FakeShim("i");
    one.running("p", "Greeter", Map.of("x", flag(true)), "from one");
    two.running("p", "Greeter", Map.of("x", flag(true)), "from two");
    Tengri tengri = TengriImpl.builder().shimForTest("one", one, new PluginShimConfig(Map.of()))
      .shimForTest("two", two, new PluginShimConfig(Map.of())).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    List<TengriInstance<Greeter>> found = provider.find("(x=true)");
    assertEquals(2, found.size());
    assertEquals("one:i1", found.get(0).instance().instanceId());
    assertEquals("two:i1", found.get(1).instance().instanceId());
    assertNotEquals(found.get(0).instance().instanceId(), found.get(1).instance().instanceId());
    assertEquals("from two", found.get(1).plugin().greet());

    tengri.reconfigure(found.get(1).instance(), config());
    assertEquals(List.of("reconfigure i1"), two.calls.stream().filter(c -> c.startsWith("reconfigure")).toList());
    assertTrue(one.calls.stream().noneMatch(c -> c.startsWith("reconfigure")));

    provider.stop(found.get(1).instance());
    assertTrue(two.calls.contains("stop i1"), "the shim sees its own id without the name");
    assertTrue(one.calls.stream().noneMatch(c -> c.startsWith("stop")));
    assertEquals(1, provider.find("(x=true)").size());
  }

  @Test
  void jh_d19_stop_of_an_unknown_instance_raises_no_error_and_reconfigure_of_one_does() {
    FakeShim shim = new FakeShim("a");
    Tengri tengri = host(shim);
    PluginRef ref = new PluginRef("p", "Greeter");
    tengri.stop(new PluginInstance("fake:nope", ref, Map.of(), null));
    tengri.stop(new PluginInstance("nocolon", ref, Map.of(), null));
    tengri.stop(new PluginInstance("other:1", ref, Map.of(), null));
    assertThrows(TengriException.class,
      () -> tengri.reconfigure(new PluginInstance("other:1", ref, Map.of(), null), config()));
  }

  @Test
  void jh_d19_the_shim_is_called_with_the_instance_id_it_made_not_the_hosts() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "Greeter", Map.of("x", flag(true)), "hi");
    TengriInstance<Greeter> found = host(shim).provider(Greeter.class).find("(x=true)").get(0);
    assertEquals("fake:a1", found.instance().instanceId());
    assertTrue(shim.instances.containsKey("a1"));
  }

  // ---- JH-D20: the interface id

  @Test
  void jh_d20_provider_of_a_class_without_the_annotation_raises_an_invalid_call() {
    Tengri tengri = host(new FakeShim("a"));
    assertThrows(TengriInvalidCallException.class, () -> tengri.provider(Plain.class));
  }

  @Test
  void jh_d20_the_host_matches_the_interface_id_of_the_annotation_not_the_java_name() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "Greeter", Map.of(), "yes");
    shim.running("q", "TengriHostApiTest.Greeter", Map.of(), "no");
    shim.running("r", "Other", Map.of(), "no");
    List<TengriInstance<Greeter>> found = host(shim).provider(Greeter.class).find("(!(zz=1))");
    assertEquals(1, found.size());
    assertEquals("yes", found.get(0).plugin().greet());
  }

  @Test
  void jh_d20_start_policy_and_tengri_instance_have_the_shape_of_the_design() {
    assertEquals(List.of("NEVER", "ALWAYS", "IF_NONE"),
      java.util.Arrays.stream(StartPolicy.values()).map(Enum::name).toList());
    PluginInstance instance = new PluginInstance("i", new PluginRef("p", "Greeter"), Map.of(), null);
    TengriInstance<String> value = new TengriInstance<>(instance, "x");
    assertSame(instance, value.instance());
    assertEquals("x", value.plugin());
  }

  // ---- EO-D18: find, get and stop

  @Test
  void eo_d18_find_gives_only_running_instances_that_match_and_starts_nothing() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("gpu", flag(true)));
    shim.running("p", "Greeter", Map.of("gpu", flag(true)), "gpu");
    shim.running("p", "Greeter", Map.of("gpu", flag(false)), "cpu");
    List<TengriInstance<Greeter>> found = host(shim).provider(Greeter.class).find("(gpu=true)");
    assertEquals(1, found.size());
    assertEquals("gpu", found.get(0).plugin().greet());
    assertFalse(shim.calls.contains("start"));
    assertFalse(shim.calls.contains("discover"));
  }

  @Test
  void eo_d18_find_uses_the_values_of_the_instance_not_of_the_plugin() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("gpu", flag(true)));
    shim.running("p", "Greeter", Map.of("gpu", flag(false)), "instance has no gpu");
    assertTrue(host(shim).provider(Greeter.class).find("(gpu=true)").isEmpty());
  }

  @Test
  void eo_d18_get_never_gives_the_first_running_match_or_none() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertEquals(Optional.empty(), provider.get("(x=true)", StartPolicy.NEVER));
    shim.running("p", "Greeter", Map.of("x", flag(true)), "first");
    shim.running("p", "Greeter", Map.of("x", flag(true)), "second");
    assertEquals("first", provider.get("(x=true)", StartPolicy.NEVER).orElseThrow().plugin().greet());
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void eo_d18_get_always_starts_a_new_instance_even_if_one_runs() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    shim.running("p", "Greeter", Map.of("x", flag(true)), "old");
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    TengriInstance<Greeter> started = provider.get("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    assertTrue(started.plugin().greet().startsWith("started"));
    assertEquals(2, shim.instances.size());
  }

  @Test
  void eo_d18_get_if_none_returns_the_running_match_and_else_starts() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    TengriInstance<Greeter> started = provider.get("(x=true)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals(1, shim.instances.size());
    TengriInstance<Greeter> again = provider.get("(x=true)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals(1, shim.instances.size(), "the running match is returned, nothing new starts");
    assertEquals(started.instance(), again.instance());
  }

  @Test
  void eo_d18_get_gives_none_when_no_plugin_matches() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    shim.plugin("q", "Other", Map.of("x", flag(true)));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    assertEquals(Optional.empty(), provider.get("(x=false)", StartPolicy.ALWAYS));
    assertEquals(Optional.empty(), provider.get("(x=false)", StartPolicy.IF_NONE));
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void eo_d18_get_starts_the_first_matching_plugin_of_its_interface() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("other", "Other", Map.of("x", flag(true)));
    shim.plugin("no", "Greeter", Map.of("x", flag(false)));
    shim.plugin("first", "Greeter", Map.of("x", flag(true)));
    shim.plugin("second", "Greeter", Map.of("x", flag(true)));
    TengriInstance<Greeter> started =
      host(shim).provider(Greeter.class).get("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    assertEquals("first", started.instance().plugin().pluginId());
  }

  @Test
  void eo_d18_get_form_without_a_config_starts_with_an_empty_config_and_the_other_passes_its_own() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    provider.get("(x=true)", StartPolicy.ALWAYS);
    assertEquals(Map.of(), shim.lastStartConfig.settings());
    PluginConfig given = config("name", "n");
    provider.get("(x=true)", StartPolicy.ALWAYS, given);
    assertSame(given, shim.lastStartConfig);
  }

  @Test
  void eo_d18_a_running_instance_is_returned_without_a_start_and_without_the_config() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    shim.pluginEntries.add(required("name", null));
    shim.running("p", "Greeter", Map.of("x", flag(true)), "old");
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    TengriInstance<Greeter> got = provider.get("(x=true)", StartPolicy.IF_NONE, config()).orElseThrow();
    assertEquals("old", got.plugin().greet());
    assertEquals(null, shim.lastStartConfig);
  }

  @Test
  void eo_d18_a_failed_start_raises_an_unchecked_error_with_the_cause() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    shim.failStart = true;
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    TengriException e =
      assertThrows(TengriException.class, () -> provider.get("(x=true)", StartPolicy.ALWAYS));
    assertTrue(e.getCause() instanceof PluginFailedException);
    assertTrue(shim.instances.isEmpty());
  }

  @Test
  void eo_d18_stop_stops_the_instance_and_a_second_stop_raises_no_error() {
    FakeShim shim = new FakeShim("a");
    shim.plugin("p", "Greeter", Map.of("x", flag(true)));
    TengriProvider<Greeter> provider = host(shim).provider(Greeter.class);
    TengriInstance<Greeter> started = provider.get("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    provider.stop(started.instance());
    assertTrue(shim.instances.isEmpty());
    provider.stop(started.instance());
    assertTrue(provider.find("(x=true)").isEmpty());
  }

  private static String stripComments(String code) {
    return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }
}
