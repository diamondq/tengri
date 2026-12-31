package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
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

  /** A fake contract. */
  @Contract("com.diamondq.tengri.test.Greeter")
  interface Greeter {
    String greet();
  }

  /** A fake contract with no annotation. */
  interface Plain {
    String plain();
  }

  private static final Map<String, CapabilityValue> NO_VALUES = Map.of();

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static ConfigEntryDescription required(String name, String defaultValue) {
    return new ConfigEntryDescription(name, name, ConfigEntryKind.text, true, false, defaultValue, null, null, null);
  }

  private static ComponentConfig config(String... pairs) {
    Map<String, String> settings = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      settings.put(pairs[i], pairs[i + 1]);
    }
    return new ComponentConfig(settings);
  }

  /** A fake shim: it keeps components and running instances, and records its calls. */
  static class FakeShim implements JavaShim {
    final List<ComponentRef> components = new ArrayList<>();
    final Map<String, Map<String, CapabilityValue>> componentValues = new LinkedHashMap<>();
    final List<ConfigEntryDescription> shimEntries = new ArrayList<>();
    final List<ConfigEntryDescription> componentEntries = new ArrayList<>();
    final Map<String, InstanceRef> instances = new LinkedHashMap<>();
    final Map<String, Object> objects = new LinkedHashMap<>();
    final List<String> calls = new ArrayList<>();
    final String prefix;
    int counter;
    boolean failStart;
    boolean failRestart;
    ShimConfig shimConfig;
    ComponentConfig lastStartConfig;
    ComponentConfig lastReconfigure;

    FakeShim(String prefix) {
      this.prefix = prefix;
    }

    void component(String componentId, String contractId, Map<String, CapabilityValue> values) {
      ComponentRef ref = new ComponentRef(componentId, contractId);
      components.add(ref);
      componentValues.put(componentId, values);
    }

    /** Makes an instance that the shim started on its own. */
    InstanceRef running(String componentId, String contractId, Map<String, CapabilityValue> values,
      String greeting) {
      InstanceRef made = new InstanceRef(prefix + (++counter), new ComponentRef(componentId, contractId), values);
      instances.put(made.instanceId(), made);
      objects.put(made.instanceId(), (Greeter) () -> greeting);
      return made;
    }

    @Override
    public ShimConfigDescription describeShim() {
      calls.add("describeShim");
      return new ShimConfigDescription(shimEntries);
    }

    @Override
    public void configShim(ShimConfig config) {
      calls.add("configShim");
      shimConfig = config;
    }

    @Override
    public DiscoverResult discover(String seed) throws com.diamondq.tengri.shim.DiscoverFailedException {
      calls.add("discover");
      return new DiscoverResult("s", List.copyOf(components), List.of(), true);
    }

    @Override
    public ComponentDescription describe(ComponentRef component)
        throws com.diamondq.tengri.shim.ComponentNotFoundException, ComponentFailedException {
      calls.add("describe");
      return new ComponentDescription(component, componentEntries, componentValues.getOrDefault(component.componentId(), NO_VALUES));
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) throws ComponentFailedException {
      calls.add("start");
      lastStartConfig = config;
      if (failStart) {
        throw new ComponentFailedException(component.componentId(), "boom");
      }
      return running(component.componentId(), component.contractId(), componentValues.getOrDefault(component.componentId(), NO_VALUES),
        "started " + counter);
    }

    @Override
    public void stop(InstanceRef instance) {
      calls.add("stop " + instance.instanceId());
      instances.remove(instance.instanceId());
      objects.remove(instance.instanceId());
    }

    @Override
    public void restart(InstanceRef instance) throws ComponentFailedException {
      calls.add("restart " + instance.instanceId());
      if (failRestart) {
        // JH-D69: the shim removes the instance when the restart fails after the old object closed
        instances.remove(instance.instanceId());
        objects.remove(instance.instanceId());
        throw new ComponentFailedException(instance.instanceId(), "restart boom");
      }
    }

    @Override
    public void reconfigure(InstanceRef instance, ComponentConfig config) {
      calls.add("reconfigure " + instance.instanceId());
      lastReconfigure = config;
    }

    @Override
    public List<InstanceRef> running() {
      calls.add("running");
      return new ArrayList<>(instances.values());
    }

    @Override
    public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
      Object object = objects.get(instance.instanceId());
      if (object == null) {
        throw new InstanceNotFoundException(instance.instanceId());
      }
      return object;
    }
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  @Test
  void jh_d6_jh_d14_provider_comes_from_a_built_object() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("gpu", flag(true)), "hello");
    Tengri tengri = host(shim);
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    List<InstanceEntry<Greeter>> found = finder.find("(&(gpu=true))");
    assertEquals(1, found.size());
    assertEquals("hello", found.get(0).instance().greet());
    assertEquals("p", found.get(0).ref().component().componentId());
  }

  @Test
  void jh_d6_two_objects_share_no_state() {
    FakeShim first = new FakeShim("a");
    first.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "one");
    Tengri a = host(first);
    Tengri b = host(new FakeShim("b"));
    assertNotSame(a, b);
    assertEquals(1, a.finder(Greeter.class).find("(x=true)").size());
    assertTrue(b.finder(Greeter.class).find("(x=true)").isEmpty());
  }

  @Test
  void eo_d9_second_find_sees_a_changed_list_and_the_first_is_a_snapshot() {
    FakeShim shim = new FakeShim("a");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    List<InstanceEntry<Greeter>> before = finder.find("(x=true)");
    assertTrue(before.isEmpty());
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "late");
    assertTrue(before.isEmpty(), "the earlier list is a snapshot");
    assertEquals(1, finder.find("(x=true)").size());
  }

  @Test
  void jh_d14_jh_d20_finder_methods_are_find_acquire_and_stop() {
    List<String> names = new ArrayList<>();
    for (Method method : ComponentFinder.class.getDeclaredMethods()) {
      assertFalse(method.getName().equals("select"), "ES-D12: the method is find");
      names.add(method.getName());
    }
    assertTrue(names.containsAll(List.of("find", "acquire", "stop")));
    assertEquals(1, ComponentFinder.class.getTypeParameters().length);
  }

  @Test
  void jh_d7_invalid_call_raises_an_unchecked_error_at_once() {
    Tengri tengri = host(new FakeShim("a"));
    assertTrue(RuntimeException.class.isAssignableFrom(TengriException.class));
    assertThrows(TengriInvalidCallException.class, () -> tengri.finder(null));
    assertThrows(TengriInvalidCallException.class, () -> tengri.finder(String.class));
    assertThrows(TengriInvalidCallException.class, () -> TengriImpl.builder().jarShimConfig(null));
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> finder.find("(x"));
    assertThrows(TengriInvalidCallException.class, () -> finder.acquire(null, null));
    assertThrows(TengriInvalidCallException.class, () -> finder.acquire("(x=1)", null));
    assertThrows(TengriInvalidCallException.class, () -> finder.stop(null));
    assertThrows(TengriInvalidCallException.class, () -> finder.reconfigure(null, config()));
  }

  @Test
  void jh_d40_the_typed_stop_and_reconfigure_reach_the_shim() {
    FakeShim shim = new FakeShim("a");
    InstanceRef made = shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "hi");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    InstanceEntry<Greeter> found = finder.find("(x=true)").get(0);
    finder.reconfigure(found, config());
    assertEquals("reconfigure " + made.instanceId(), shim.calls.get(shim.calls.size() - 1));
    assertEquals(found.instance(), finder.find("(x=true)").get(0).instance(), "the instance stays the same");
    finder.stop(found);
    assertTrue(shim.calls.contains("stop " + made.instanceId()));
    assertTrue(finder.find("(x=true)").isEmpty());
  }

  @Test
  void jh_d40_an_instance_of_another_contract_or_a_null_raises_an_invalid_call() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "hi");
    Tengri tengri = host(shim);
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    InstanceEntry<Greeter> found = finder.find("(x=true)").get(0);
    InstanceRef otherRef = new InstanceRef(found.ref().instanceId(), new ComponentRef("p", "com.diamondq.tengri.test.Other"), Map.of());
    InstanceEntry<Greeter> other = new InstanceEntry<>(otherRef, null);
    assertThrows(TengriInvalidCallException.class, () -> finder.stop(null));
    assertThrows(TengriInvalidCallException.class, () -> finder.stop(other));
    assertThrows(TengriInvalidCallException.class, () -> finder.reconfigure(null, config()));
    assertThrows(TengriInvalidCallException.class, () -> finder.reconfigure(other, config()));
    assertThrows(TengriInvalidCallException.class, () -> finder.reconfigure(found, null));
    assertEquals(1, finder.find("(x=true)").size(), "nothing was stopped");
  }

  @Test
  void jh_d40_instance_of_gives_a_known_instance_of_the_contract_only() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "hi");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    InstanceEntry<Greeter> found = finder.find("(x=true)").get(0);
    assertEquals(found.ref(), finder.instanceOf(found.instance()).orElseThrow().ref());
    assertTrue(finder.instanceOf(null).isEmpty());
    assertTrue(finder.instanceOf("not an instance").isEmpty());
  }

  @Test
  void eo_d3_host_api_has_no_way_to_name_a_placement() {
    List<String> names = new ArrayList<>();
    for (Class<?> type : List.of(Tengri.class, TengriImpl.Builder.class, ComponentFinder.class)) {
      for (Method method : type.getDeclaredMethods()) {
        names.add(method.getName().toLowerCase());
      }
    }
    for (String name : names) {
      // JE-D1 point 2 names these two methods: they register or remove a component, and name no placement of a start
      if (name.equals("embeddedcomponent") || name.equals("removeembeddedcomponent")) {
        continue;
      }
      assertFalse(name.contains("placement") || name.contains("embedded") || name.contains("process")
        || name.contains("remote"), "no method names a placement: " + name);
    }
  }

  /** The code, with the comments stripped, of each class of the host part of the API, by file name. */
  private static Map<String, String> hostPartCode() throws Exception {
    Path folder = Path.of("../tengri-java-api/src/main/java/com/diamondq/tengri");
    assertTrue(Files.isDirectory(folder));
    Map<String, String> code = new java.util.TreeMap<>();
    try (Stream<Path> files = Files.list(folder)) {
      for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
        if (!file.getFileName().toString().equals("package-info.java")) {
          code.put(file.getFileName().toString(), stripComments(Files.readString(file)));
        }
      }
    }
    return code;
  }

  @Test
  void jh_d4_the_host_part_names_no_module_system() throws Exception {
    for (Map.Entry<String, String> file : hostPartCode().entrySet()) {
      assertFalse(file.getValue().contains("java.lang.module"), file.getKey() + " uses the module system");
      assertFalse(file.getValue().contains("org.osgi"), file.getKey() + " uses OSGi");
      assertFalse(file.getValue().contains("ModuleLayer"), file.getKey() + " uses module layers");
    }
    assertFalse(Files.exists(Path.of("../tengri-java-api/src/main/java/module-info.java")), "no module-info.java");
  }

  @Test
  void jh_d5_the_host_part_does_not_discover_components() throws Exception {
    assertFalse(Files.exists(Path.of("../tengri-java-api/src/main/java/com/diamondq/tengri/TengriComponentSource.java")),
      "JH-D16: TengriComponentSource is gone");
    for (Map.Entry<String, String> file : hostPartCode().entrySet()) {
      // JH-D37 point 3 supersedes JH-D9 for the one class that finds the factory
      if (!file.getKey().equals("TengriFactories.java")) {
        assertFalse(file.getValue().contains("ServiceLoader"), file.getKey() + " uses ServiceLoader");
      }
      assertFalse(file.getValue().contains("java.class.path"), file.getKey() + " scans the class path");
      assertFalse(file.getValue().contains("URLClassLoader"), file.getKey() + " makes a class loader");
      assertFalse(file.getValue().contains("TengriComponentSource"), file.getKey() + " names TengriComponentSource");
    }
  }

  // ---- JH-D16, JH-D19: the builder and the shims

  @Test
  void jh_d19_build_without_the_jar_shim_class_raises_an_unchecked_error() {
    TengriException e = assertThrows(TengriException.class, () -> TengriImpl.builder().build());
    assertTrue(e.getMessage().contains("Tengri JAR shim is not on the class path"), e.getMessage());
    assertTrue(e.getMessage().contains("com.diamondq.tengri.shim.jar.JarShim"), e.getMessage());
  }

  @Test
  void jh_d16_jh_d19_build_checks_and_configures_each_shim() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(required("folder", null));
    ShimConfig config = new ShimConfig(Map.of("folder", "components"));
    TengriImpl.builder().shimForTest("fake", shim, config).build();
    assertEquals(List.of("describeShim", "configShim"), shim.calls);
    assertSame(config, shim.shimConfig);
  }

  @Test
  void jh_d18_config_shim_with_a_missing_required_entry_names_it_and_does_not_call_configShim() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(required("folder", null));
    TengriException e = assertThrows(TengriException.class,
      () -> TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build());
    ConfigInvalidException cause = (ConfigInvalidException) e.getCause();
    assertEquals("folder", cause.entry());
    assertTrue(e.getMessage().contains("folder"));
    assertFalse(shim.calls.contains("configShim"));
  }

  @Test
  void jh_d18_a_required_entry_with_a_default_is_not_an_error() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(required("folder", "components"));
    TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    assertTrue(shim.calls.contains("configShim"));
  }

  @Test
  void jh_d18_an_optional_entry_may_be_absent() {
    FakeShim shim = new FakeShim("a");
    shim.shimEntries.add(new ConfigEntryDescription("x", "x", ConfigEntryKind.text, false, false, null, null, null, null));
    TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    assertTrue(shim.calls.contains("configShim"));
  }

  @Test
  void jh_d18_start_with_a_missing_required_entry_names_it_and_does_not_call_start() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.componentEntries.add(required("name", null));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    TengriException e =
      assertThrows(TengriException.class, () -> finder.acquire("(x=true)", StartPolicy.ALWAYS, config()));
    assertEquals("name", ((ConfigInvalidException) e.getCause()).entry());
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void jh_d18_a_required_component_entry_with_a_default_or_a_value_lets_start_run() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.componentEntries.add(required("name", "dflt"));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertTrue(finder.acquire("(x=true)", StartPolicy.ALWAYS).isPresent());
    shim.componentEntries.set(0, required("name", null));
    assertTrue(finder.acquire("(x=true)", StartPolicy.ALWAYS, config("name", "n")).isPresent());
    assertEquals(2, shim.calls.stream().filter("start"::equals).count());
  }

  @Test
  void jh_d18_reconfigure_with_a_missing_required_entry_names_it_and_does_not_call_the_shim() {
    FakeShim shim = new FakeShim("a");
    InstanceRef made = shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "hi");
    shim.componentEntries.add(required("name", null));
    Tengri tengri = host(shim);
    InstanceEntry<Greeter> hosted = tengri.finder(Greeter.class).find("(x=true)").get(0);
    TengriException e = assertThrows(TengriException.class, () -> tengri.finder(Greeter.class).reconfigure(hosted, config()));
    assertEquals("name", ((ConfigInvalidException) e.getCause()).entry());
    assertTrue(shim.calls.stream().noneMatch(c -> c.startsWith("reconfigure")));
    ComponentConfig good = config("name", "n");
    tengri.finder(Greeter.class).reconfigure(hosted, good);
    assertEquals("reconfigure " + made.instanceId(), shim.calls.get(shim.calls.size() - 1));
    assertSame(good, shim.lastReconfigure);
  }

  @Test
  void jh_d19_instance_ids_are_unique_over_the_shims_and_stop_and_reconfigure_reach_the_right_shim() {
    FakeShim one = new FakeShim("i");
    FakeShim two = new FakeShim("i");
    one.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "from one");
    two.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "from two");
    Tengri tengri = TengriImpl.builder().shimForTest("one", one, new ShimConfig(Map.of()))
      .shimForTest("two", two, new ShimConfig(Map.of())).build();
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    List<InstanceEntry<Greeter>> found = finder.find("(x=true)");
    assertEquals(2, found.size());
    assertEquals("one:i1", found.get(0).ref().instanceId());
    assertEquals("two:i1", found.get(1).ref().instanceId());
    assertNotEquals(found.get(0).ref().instanceId(), found.get(1).ref().instanceId());
    assertEquals("from two", found.get(1).instance().greet());

    finder.reconfigure(found.get(1), config());
    assertEquals(List.of("reconfigure i1"), two.calls.stream().filter(c -> c.startsWith("reconfigure")).toList());
    assertTrue(one.calls.stream().noneMatch(c -> c.startsWith("reconfigure")));

    finder.stop(found.get(1));
    assertTrue(two.calls.contains("stop i1"), "the shim sees its own id without the name");
    assertTrue(one.calls.stream().noneMatch(c -> c.startsWith("stop")));
    assertEquals(1, finder.find("(x=true)").size());
  }

  @Test
  void jh_d19_stop_of_an_unknown_instance_raises_no_error_and_reconfigure_of_one_does() {
    FakeShim shim = new FakeShim("a");
    Tengri tengri = host(shim);
    ComponentRef ref = new ComponentRef("p", "com.diamondq.tengri.test.Greeter");
    tengri.finder(Greeter.class).stop(new InstanceEntry<>(new InstanceRef("fake:nope", ref, Map.of()), null));
    tengri.finder(Greeter.class).stop(new InstanceEntry<>(new InstanceRef("nocolon", ref, Map.of()), null));
    tengri.finder(Greeter.class).stop(new InstanceEntry<>(new InstanceRef("other:1", ref, Map.of()), null));
    assertThrows(TengriException.class,
      () -> tengri.finder(Greeter.class).reconfigure(new InstanceEntry<>(new InstanceRef("other:1", ref, Map.of()), null), config()));
  }

  @Test
  void jh_d19_the_shim_is_called_with_the_instance_id_it_made_not_the_hosts() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "hi");
    InstanceEntry<Greeter> found = host(shim).finder(Greeter.class).find("(x=true)").get(0);
    assertEquals("fake:a1", found.ref().instanceId());
    assertTrue(shim.instances.containsKey("a1"));
  }

  // ---- JH-D20: the contract id

  @Test
  void jh_d20_provider_of_a_class_without_the_annotation_raises_an_invalid_call() {
    Tengri tengri = host(new FakeShim("a"));
    assertThrows(TengriInvalidCallException.class, () -> tengri.finder(Plain.class));
  }

  @Test
  void jh_d20_the_host_matches_the_contract_id_of_the_annotation_not_the_java_name() {
    FakeShim shim = new FakeShim("a");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of(), "yes");
    shim.running("q", "TengriHostApiTest.Greeter", Map.of(), "no");
    shim.running("r", "com.diamondq.tengri.test.Other", Map.of(), "no");
    List<InstanceEntry<Greeter>> found = host(shim).finder(Greeter.class).find("(!(zz=1))");
    assertEquals(1, found.size());
    assertEquals("yes", found.get(0).instance().greet());
  }

  @Test
  void jh_d20_start_policy_and_tengri_instance_have_the_shape_of_the_design() {
    assertEquals(List.of("NEVER", "ALWAYS", "IF_NONE"),
      java.util.Arrays.stream(StartPolicy.values()).map(Enum::name).toList());
    InstanceRef instance = new InstanceRef("i", new ComponentRef("p", "com.diamondq.tengri.test.Greeter"), Map.of());
    InstanceEntry<String> value = new InstanceEntry<>(instance, "x");
    assertSame(instance, value.ref());
    assertEquals("x", value.instance());
  }

  // ---- EO-D18: find, get and stop

  @Test
  void eo_d18_find_gives_only_running_instances_that_match_and_starts_nothing() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("gpu", flag(true)));
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("gpu", flag(true)), "gpu");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("gpu", flag(false)), "cpu");
    List<InstanceEntry<Greeter>> found = host(shim).finder(Greeter.class).find("(gpu=true)");
    assertEquals(1, found.size());
    assertEquals("gpu", found.get(0).instance().greet());
    assertFalse(shim.calls.contains("start"));
    assertFalse(shim.calls.contains("discover"));
  }

  @Test
  void eo_d18_find_uses_the_values_of_the_instance_not_of_the_component() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("gpu", flag(true)));
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("gpu", flag(false)), "instance has no gpu");
    assertTrue(host(shim).finder(Greeter.class).find("(gpu=true)").isEmpty());
  }

  @Test
  void eo_d18_get_never_gives_the_first_running_match_or_none() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertEquals(Optional.empty(), finder.acquire("(x=true)", StartPolicy.NEVER));
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "first");
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "second");
    assertEquals("first", finder.acquire("(x=true)", StartPolicy.NEVER).orElseThrow().instance().greet());
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void eo_d18_get_always_starts_a_new_instance_even_if_one_runs() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "old");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    InstanceEntry<Greeter> started = finder.acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    assertTrue(started.instance().greet().startsWith("started"));
    assertEquals(2, shim.instances.size());
  }

  @Test
  void eo_d18_get_if_none_returns_the_running_match_and_else_starts() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    InstanceEntry<Greeter> started = finder.acquire("(x=true)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals(1, shim.instances.size());
    InstanceEntry<Greeter> again = finder.acquire("(x=true)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals(1, shim.instances.size(), "the running match is returned, nothing new starts");
    assertEquals(started.ref(), again.ref());
  }

  @Test
  void eo_d18_get_gives_none_when_no_component_matches() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("q", "com.diamondq.tengri.test.Other", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    assertEquals(Optional.empty(), finder.acquire("(x=false)", StartPolicy.ALWAYS));
    assertEquals(Optional.empty(), finder.acquire("(x=false)", StartPolicy.IF_NONE));
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void eo_d18_get_starts_the_first_matching_component_of_its_contract() {
    FakeShim shim = new FakeShim("a");
    shim.component("other", "com.diamondq.tengri.test.Other", Map.of("x", flag(true)));
    shim.component("no", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(false)));
    shim.component("first", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.component("second", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    InstanceEntry<Greeter> started =
      host(shim).finder(Greeter.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    assertEquals("first", started.ref().component().componentId());
  }

  @Test
  void eo_d18_get_form_without_a_config_starts_with_an_empty_config_and_the_other_passes_its_own() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    finder.acquire("(x=true)", StartPolicy.ALWAYS);
    assertEquals(Map.of(), shim.lastStartConfig.settings());
    ComponentConfig given = config("name", "n");
    finder.acquire("(x=true)", StartPolicy.ALWAYS, given);
    assertSame(given, shim.lastStartConfig);
  }

  @Test
  void eo_d18_a_running_instance_is_returned_without_a_start_and_without_the_config() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.componentEntries.add(required("name", null));
    shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)), "old");
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    InstanceEntry<Greeter> got = finder.acquire("(x=true)", StartPolicy.IF_NONE, config()).orElseThrow();
    assertEquals("old", got.instance().greet());
    assertEquals(null, shim.lastStartConfig);
  }

  @Test
  void eo_d18_a_failed_start_raises_an_unchecked_error_with_the_cause() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    shim.failStart = true;
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    TengriException e =
      assertThrows(TengriException.class, () -> finder.acquire("(x=true)", StartPolicy.ALWAYS));
    // EO-D39 point 3: one error whose cause is the first failure, which wraps the failure of the shim
    assertTrue(e.getCause().getCause() instanceof ComponentFailedException);
    assertTrue(shim.instances.isEmpty());
  }

  @Test
  void eo_d18_stop_stops_the_instance_and_a_second_stop_raises_no_error() {
    FakeShim shim = new FakeShim("a");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of("x", flag(true)));
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    InstanceEntry<Greeter> started = finder.acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    finder.stop(started);
    assertTrue(shim.instances.isEmpty());
    finder.stop(started);
    assertTrue(finder.find("(x=true)").isEmpty());
  }

  private static String stripComments(String code) {
    return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }
}
