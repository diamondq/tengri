package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** EO-D42 and ES-D37: the host fills a declared dependency before it starts the component. */
class DeclaredDependencyTest {

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

  private static final String CONSUMER = "com.diamondq.tengri.test.Consumer";

  /** A contract of the consumers. */
  @Contract(CONSUMER)
  interface Consumer extends Greeter {
  }

  /** A shim with entries for each component, which fails the start of some of them and records the order of starts. */
  static class DepShim extends FakeShim {
    final Map<String, List<ConfigEntryDescription>> entriesOf = new java.util.HashMap<>();
    final Set<String> failing = new HashSet<>();
    final List<String> order = new ArrayList<>();
    final Map<String, ComponentConfig> configOf = new java.util.HashMap<>();
    /** The components whose object is not an instance of their contract class (JH-D55). */
    final Set<String> wrong = new HashSet<>();
    boolean failReconfigure;
    /** When set, each start makes a handle first, as the shim of a Tengri aware component does (JH-D58). */
    java.util.function.Supplier<TengriHandleControl> handleMaker;
    final List<TengriHandleControl> handlesMade = new ArrayList<>();

    @Override
    public void reconfigure(InstanceRef instance, ComponentConfig config) {
      if (failReconfigure) {
        throw new IllegalStateException("boom reconfigure");
      }
      super.reconfigure(instance, config);
    }

    DepShim() {
      super("i");
    }

    @Override
    public ComponentDescription describe(ComponentRef component) {
      return new ComponentDescription(component, entriesOf.getOrDefault(component.componentId(), List.of()),
        componentValues.getOrDefault(component.componentId(), Map.of()));
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) throws ComponentFailedException {
      if (handleMaker != null) {
        handlesMade.add(handleMaker.get());
      }
      if (failing.contains(component.componentId())) {
        throw new ComponentFailedException(component.componentId(), "boom " + component.componentId());
      }
      order.add(component.componentId());
      configOf.put(component.componentId(), config);
      InstanceRef made = super.start(component, config);
      if (wrong.contains(component.componentId())) {
        objects.put(made.instanceId(), "not a greeter");
      }
      if (CONSUMER.equals(component.contractId())) {
        objects.put(made.instanceId(), (Consumer) () -> "consumer");
      }
      return made;
    }
  }

  private static ConfigEntryDescription dependency(String contractId, String filter, Boolean shared, boolean required) {
    return new ConfigEntryDescription("dep", "A provider", ConfigEntryKind.instance, required, false, null, contractId,
      filter, shared);
  }

  private static TengriImpl host(DepShim shim) {
    return (TengriImpl) TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  private static DepShim shim() {
    DepShim shim = new DepShim();
    shim.component("prov", GREETER, Map.of());
    shim.component("cons", CONSUMER, Map.of());
    shim.entriesOf.put("cons", List.of(dependency(GREETER, "(componentId=prov)", null, true)));
    return shim;
  }

  private static InstanceEntry<Consumer> acquireConsumer(Tengri tengri, ComponentConfig config) {
    return tengri.finder(Consumer.class).acquire("(componentId=cons)", StartPolicy.ALWAYS, config).orElseThrow();
  }

  @Test
  void es_d37_the_entry_has_an_optional_filter_and_an_optional_shared_flag() {
    ConfigEntryDescription entry = dependency(GREETER, "(componentId=prov)", false, true);
    assertEquals("(componentId=prov)", entry.filter());
    assertEquals(Boolean.FALSE, entry.shared());
    ConfigEntryDescription plain = new ConfigEntryDescription("x", "x", ConfigEntryKind.text, false, false, null, null, null,
      null);
    assertNull(plain.filter());
    assertNull(plain.shared());
  }

  @Test
  void es_d37_discover_failed_is_checked_and_describe_may_raise_component_failed() throws Exception {
    assertTrue(Exception.class.isAssignableFrom(com.diamondq.tengri.shim.DiscoverFailedException.class));
    assertFalse(RuntimeException.class.isAssignableFrom(com.diamondq.tengri.shim.DiscoverFailedException.class));
    assertEquals("why", new com.diamondq.tengri.shim.DiscoverFailedException("why").reason());
    assertTrue(List.of(com.diamondq.tengri.shim.Shim.class.getMethod("discover", String.class).getExceptionTypes())
      .contains(com.diamondq.tengri.shim.DiscoverFailedException.class));
    assertTrue(List.of(com.diamondq.tengri.shim.Shim.class.getMethod("describe", ComponentRef.class).getExceptionTypes())
      .contains(ComponentFailedException.class));
  }

  @Test
  void eo_d42_a_declared_dependency_starts_before_its_consumer_and_its_proxy_is_the_value() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Consumer> consumer = acquireConsumer(tengri, new ComponentConfig(Map.of()));
    assertEquals(List.of("prov", "cons"), shim.order);
    String provider = shim.configOf.get("cons").settings().get("dep");
    assertEquals("fake:i1", provider);
    assertEquals("prov", tengri.instanceById(provider).orElseThrow().ref().component().componentId());
    assertEquals("fake:i2", consumer.ref().instanceId());
  }

  @Test
  void eo_d42_the_host_records_the_edge_from_the_component_to_its_provider() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Consumer> consumer = acquireConsumer(tengri, new ComponentConfig(Map.of()));
    assertEquals(List.of("fake:i1"), tengri.providersOf(consumer.ref().instanceId()));
    assertEquals(List.of(), tengri.providersOf("fake:i1"));
    tengri.finder(Consumer.class).stop(consumer);
    assertEquals(List.of(), tengri.providersOf(consumer.ref().instanceId()));
  }

  @Test
  void eo_d42_a_shared_dependency_takes_the_running_instance_and_starts_none() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> running =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    acquireConsumer(tengri, new ComponentConfig(Map.of()));
    assertEquals(List.of("prov", "cons"), shim.order);
    assertEquals(running.ref().instanceId(), shim.configOf.get("cons").settings().get("dep"));
  }

  @Test
  void eo_d42_a_dependency_that_is_not_shared_is_always_a_new_instance() {
    DepShim shim = shim();
    shim.entriesOf.put("cons", List.of(dependency(GREETER, "(componentId=prov)", false, true)));
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> running =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    acquireConsumer(tengri, new ComponentConfig(Map.of()));
    assertEquals(List.of("prov", "prov", "cons"), shim.order);
    assertNotEquals(running.ref().instanceId(), shim.configOf.get("cons").settings().get("dep"));
  }

  @Test
  void eo_d42_a_value_of_the_caller_wins_and_nothing_is_acquired() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> other = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    shim.order.clear();
    acquireConsumer(tengri, new ComponentConfig(Map.of("dep", other.ref().instanceId())));
    assertEquals(List.of("cons"), shim.order);
    assertEquals(other.ref().instanceId(), shim.configOf.get("cons").settings().get("dep"));
    assertEquals(List.of(), tengri.providersOf("fake:i2"), "a value of the caller is no declared edge");
  }

  @Test
  void eo_d42_a_missing_provider_is_config_invalid_and_names_the_entry() {
    DepShim shim = shim();
    shim.entriesOf.put("cons", List.of(dependency(GREETER, "(componentId=nobody)", null, false)));
    TengriImpl tengri = host(shim);
    TengriException e = assertThrows(TengriException.class, () -> acquireConsumer(tengri, new ComponentConfig(Map.of())));
    ConfigInvalidException invalid = assertInstanceOf(ConfigInvalidException.class, e.getCause());
    assertEquals("dep", invalid.entry());
    assertTrue(shim.order.isEmpty(), "the consumer did not start");
  }

  @Test
  void eo_d42_a_provider_that_fails_to_start_fails_the_start_with_its_failure() {
    DepShim shim = shim();
    shim.failing.add("prov");
    TengriImpl tengri = host(shim);
    TengriException e = assertThrows(TengriException.class, () -> acquireConsumer(tengri, new ComponentConfig(Map.of())));
    boolean found = false;
    for (Throwable each = e; each != null; each = each.getCause()) {
      found |= each instanceof ComponentFailedException failed && failed.componentId().equals("prov");
    }
    assertTrue(found, "the failure of the provider is in the causes");
    assertTrue(shim.order.isEmpty(), "the consumer did not start");
  }

  @Test
  void eo_d42_a_declared_cycle_is_refused_as_a_cycle() {
    DepShim shim = new DepShim();
    shim.component("a", CONSUMER, Map.of());
    shim.component("b", CONSUMER, Map.of());
    shim.entriesOf.put("a", List.of(dependency(CONSUMER, "(componentId=b)", null, true)));
    shim.entriesOf.put("b", List.of(dependency(CONSUMER, "(componentId=a)", null, true)));
    TengriImpl tengri = host(shim);
    TengriException e = assertThrows(TengriException.class,
      () -> tengri.finder(Consumer.class).acquire("(componentId=a)", StartPolicy.ALWAYS));
    StringBuilder all = new StringBuilder();
    collect(e, all);
    assertTrue(all.toString().contains("is a cycle"), all.toString());
    assertTrue(shim.order.isEmpty(), "neither component started");
  }

  @Test
  void eo_d42_an_entry_with_no_filter_and_no_value_stays_as_before() {
    DepShim shim = shim();
    shim.entriesOf.put("cons", List.of(dependency(GREETER, null, null, false)));
    TengriImpl tengri = host(shim);
    acquireConsumer(tengri, new ComponentConfig(Map.of()));
    assertEquals(List.of("cons"), shim.order);
    assertNull(shim.configOf.get("cons").settings().get("dep"));
  }

  @Test
  void eo_d42_a_filter_that_does_not_parse_is_config_invalid_and_names_the_entry() {
    DepShim shim = shim();
    shim.entriesOf.put("cons", List.of(dependency(GREETER, "(componentId", null, false)));
    TengriImpl tengri = host(shim);
    TengriException e = assertThrows(TengriException.class, () -> acquireConsumer(tengri, new ComponentConfig(Map.of())));
    assertEquals("dep", assertInstanceOf(ConfigInvalidException.class, e.getCause()).entry());
  }

  /** A handle that the consumer would hold: bound to the entries of the consumer and a config. */
  private static TengriHandle handleOf(TengriImpl tengri, DepShim shim, ComponentConfig config) {
    TengriHandleControl control = tengri.newHandle();
    control.bind(shim.entriesOf.get("cons"), config);
    return control.handle();
  }

  @Test
  void jh_d68_the_handle_gives_the_proxy_of_a_value_the_host_filled() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    acquireConsumer(tengri, new ComponentConfig(Map.of()));
    TengriHandle handle = handleOf(tengri, shim, shim.configOf.get("cons"));
    Greeter proxy = handle.dependency("dep", Greeter.class);
    assertEquals(tengri.instanceById("fake:i1").orElseThrow().instance(), proxy);
    assertEquals("fake:i1", shim.configOf.get("cons").settings().get("dep"), "the config keeps the instance id as text");
  }

  @Test
  void jh_d68_the_handle_gives_the_proxy_of_a_value_of_the_caller() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> other = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    TengriHandle handle = handleOf(tengri, shim, new ComponentConfig(Map.of("dep", other.ref().instanceId())));
    assertEquals(other.instance(), handle.dependency("dep", Greeter.class));
  }

  @Test
  void jh_d68_an_entry_that_is_not_an_instance_entry_of_the_component_is_an_invalid_call() {
    DepShim shim = shim();
    shim.entriesOf.put("cons", List.of(dependency(GREETER, "(componentId=prov)", null, true),
      new ConfigEntryDescription("name", "A name", ConfigEntryKind.text, false, false, null, null, null, null)));
    TengriImpl tengri = host(shim);
    TengriHandle handle = handleOf(tengri, shim, new ComponentConfig(Map.of("name", "x")));
    assertThrows(TengriInvalidCallException.class, () -> handle.dependency("name", Greeter.class));
    assertThrows(TengriInvalidCallException.class, () -> handle.dependency("nothing", Greeter.class));
    assertThrows(TengriInvalidCallException.class, () -> handle.dependency(null, Greeter.class));
  }

  @Test
  void jh_d68_a_class_that_is_not_the_contract_of_the_entry_is_an_invalid_call() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    TengriHandle handle = handleOf(tengri, shim, new ComponentConfig(Map.of("dep", "fake:i1")));
    assertThrows(TengriInvalidCallException.class, () -> handle.dependency("dep", Consumer.class));
    assertThrows(TengriInvalidCallException.class, () -> handle.dependency("dep", TengriHostApiTest.Plain.class));
    assertThrows(TengriInvalidCallException.class, () -> handle.dependency("dep", null));
  }

  @Test
  void jh_d68_a_new_config_gives_the_proxy_of_the_new_value() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Greeter> second = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    TengriHandleControl control = tengri.newHandle();
    control.bind(shim.entriesOf.get("cons"), new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    assertEquals(first.instance(), control.handle().dependency("dep", Greeter.class));
    control.bind(shim.entriesOf.get("cons"), new ComponentConfig(Map.of("dep", second.ref().instanceId())));
    assertEquals(second.instance(), control.handle().dependency("dep", Greeter.class));
  }

  @Test
  void jh_d70_a_provider_that_stopped_before_the_first_call_still_gives_its_proxy() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> provider = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    TengriHandle handle = handleOf(tengri, shim, new ComponentConfig(Map.of("dep", provider.ref().instanceId())));
    tengri.finder(Greeter.class).stop(provider);
    Greeter proxy = handle.dependency("dep", Greeter.class);
    // the fake shim's object is no stable proxy; the error of the next call is in DependencyHandleTest
    assertEquals(provider.instance(), proxy);  }

  @Test
  void jh_d70_an_entry_with_no_value_gives_null() {
    DepShim shim = shim();
    shim.entriesOf.put("cons", List.of(dependency(GREETER, null, null, false)));
    TengriImpl tengri = host(shim);
    TengriHandle handle = handleOf(tengri, shim, new ComponentConfig(Map.of()));
    assertNull(handle.dependency("dep", Greeter.class));
  }

  @Test
  void jh_d70_a_rebind_after_a_reconfigure_gives_the_proxy_of_the_new_value() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Greeter> second = tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    TengriHandleControl control = tengri.newHandle();
    control.bind(shim.entriesOf.get("cons"), new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    tengri.finder(Greeter.class).stop(first);
    assertEquals(first.instance(), control.handle().dependency("dep", Greeter.class), "the proxy stays until the next bind");
    control.bind(shim.entriesOf.get("cons"), new ComponentConfig(Map.of("dep", second.ref().instanceId())));
    assertEquals(second.instance(), control.handle().dependency("dep", Greeter.class));
  }

  @Test
  void jh_d68_a_closed_handle_raises_an_illegal_state() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    TengriHandleControl control = tengri.newHandle();
    control.bind(shim.entriesOf.get("cons"), new ComponentConfig(Map.of("dep", "fake:i1")));
    control.close();
    assertThrows(IllegalStateException.class, () -> control.handle().dependency("dep", Greeter.class));
  }

  private static void collect(Throwable error, StringBuilder into) {
    into.append(error.getMessage()).append('\n');
    for (Throwable suppressed : error.getSuppressed()) {
      collect(suppressed, into);
    }
    if (error.getCause() != null) {
      collect(error.getCause(), into);
    }
  }
}
