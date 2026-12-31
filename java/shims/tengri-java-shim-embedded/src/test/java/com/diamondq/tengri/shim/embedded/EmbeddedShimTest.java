package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.TengriProxy;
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
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JE-D2 and JE-D3: the embedded shim as a shim, directly and through the builder of the Tengri object.
 */
class EmbeddedShimTest {

  @Contract("com.diamondq.tengri.test.Greeter")
  public interface Greeter {

    String greet();
  }

  /** An instance that counts its closes. */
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

  private static EmbeddedComponent greeter(String id) {
    return EmbeddedComponent.of(id, Greeter.class, null, null, false, false, config -> (Greeter) () -> id);
  }

  private static EmbeddedShim configured(EmbeddedComponent... components) throws ConfigInvalidException {
    EmbeddedShim shim = new EmbeddedShim();
    for (EmbeddedComponent component : components)
      shim.register(component);
    shim.configShim(new ShimConfig(Map.of()));
    return shim;
  }

  private static ComponentRef ref(String id) {
    return new ComponentRef(id, "com.diamondq.tengri.test.Greeter");
  }

  private static ComponentConfig config(String key, String value) {
    return new ComponentConfig(Map.of(key, value));
  }

  // ---- JE-D3 point 1: the shim config and describe ----

  @Test
  void je_d3_describe_shim_has_no_entries_and_an_empty_config_succeeds() throws Exception {
    EmbeddedShim shim = new EmbeddedShim();
    assertTrue(shim.describeShim().entries().isEmpty());
    shim.configShim(new ShimConfig(Map.of()));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void je_d3_a_call_before_configShim_is_refused() {
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(greeter("a"));
    assertThrows(ShimNotConfiguredException.class, () -> shim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> shim.start(ref("a"), null));
    assertThrows(ShimNotConfiguredException.class, shim::running);
  }

  @Test
  void je_d3_describe_gives_the_entries_and_the_capability_values() throws Exception {
    List<ConfigEntryDescription> entries = List.of(new ConfigEntryDescription("name", "A name", ConfigEntryKind.text,
      false, false, "x", null, null, null));
    Map<String, CapabilityValue> caps = Map.of("gpu", new CapabilityValue(true, null, null, null));
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, caps, entries, false, false, c -> (Greeter) () -> "a"));
    ComponentDescription description = shim.describe(ref("a"));
    assertEquals(ref("a"), description.component());
    assertEquals(entries, description.entries());
    assertEquals(caps, description.capabilities());
    assertThrows(ComponentNotFoundException.class, () -> shim.describe(ref("missing")));
    assertThrows(ComponentNotFoundException.class, () -> shim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Other")));
  }

  // ---- JE-D2 point 3: discover and the seed ----

  @Test
  void je_d2_discover_with_no_seed_is_a_full_result() throws Exception {
    EmbeddedShim shim = configured(greeter("a"), greeter("b"));
    DiscoverResult result = shim.discover(null);
    assertTrue(result.full());
    assertEquals(List.of(ref("a"), ref("b")), result.components());
    assertTrue(result.removed().isEmpty());
    assertTrue(shim.discover("").full());
  }

  @Test
  void je_d2_discover_with_the_current_seed_gives_nothing_new() throws Exception {
    EmbeddedShim shim = configured(greeter("a"));
    DiscoverResult first = shim.discover(null);
    DiscoverResult second = shim.discover(first.seed());
    assertFalse(second.full());
    assertTrue(second.components().isEmpty());
    assertTrue(second.removed().isEmpty());
    assertEquals(first.seed(), second.seed());
  }

  @Test
  void je_d2_the_seed_changes_with_each_registration_and_removal() throws Exception {
    EmbeddedShim shim = configured(greeter("a"));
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
  void je_d2_an_older_seed_gives_the_components_added_and_removed_since() throws Exception {
    EmbeddedShim shim = configured(greeter("a"), greeter("b"));
    String seed = shim.discover(null).seed();
    shim.register(greeter("c"));
    shim.remove("a");
    DiscoverResult result = shim.discover(seed);
    assertFalse(result.full());
    assertEquals(List.of(ref("c")), result.components());
    assertEquals(List.of(ref("a")), result.removed());
  }

  @Test
  void je_d2_a_component_added_and_removed_since_the_seed_is_not_reported_as_added() throws Exception {
    EmbeddedShim shim = configured(greeter("a"));
    String seed = shim.discover(null).seed();
    shim.register(greeter("b"));
    shim.remove("b");
    DiscoverResult result = shim.discover(seed);
    assertTrue(result.components().isEmpty());
    assertEquals(List.of(ref("b")), result.removed());
  }

  @Test
  void je_d2_a_component_removed_and_registered_again_is_added_and_not_removed() throws Exception {
    EmbeddedShim shim = configured(greeter("a"));
    String seed = shim.discover(null).seed();
    shim.remove("a");
    shim.register(greeter("a"));
    DiscoverResult result = shim.discover(seed);
    assertEquals(List.of(ref("a")), result.components());
    assertTrue(result.removed().isEmpty());
  }

  @Test
  void je_d2_an_unknown_seed_gives_a_full_result() throws Exception {
    EmbeddedShim shim = configured(greeter("a"));
    assertTrue(shim.discover("garbage").full());
    assertTrue(shim.discover("tengri-embedded-seed-1:x:1").full());
    String other = configured(greeter("a")).discover(null).seed();
    DiscoverResult result = shim.discover(other);
    assertTrue(result.full());
    assertEquals(List.of(ref("a")), result.components());
  }

  @Test
  void je_d2_register_twice_is_refused() throws Exception {
    EmbeddedShim shim = configured(greeter("a"));
    assertThrows(TengriException.class, () -> shim.register(greeter("a")));
  }

  // ---- JE-D3 point 2: the instances ----

  @Test
  void je_d3_two_instances_of_one_component_get_two_objects() throws Exception {
    EmbeddedShim shim = configured(EmbeddedComponent.of("a", Greeter.class, null, null, false, false,
      c -> (Greeter) () -> c.settings().getOrDefault("name", "none")));
    InstanceRef one = shim.start(ref("a"), config("name", "one"));
    InstanceRef two = shim.start(ref("a"), config("name", "two"));
    assertFalse(one.instanceId().equals(two.instanceId()));
    assertEquals("one", ((Greeter) shim.resolve(one)).greet());
    assertEquals("two", ((Greeter) shim.resolve(two)).greet());
    assertNotSame(shim.resolve(one), shim.resolve(two));
    assertEquals(2, shim.running().size());
  }

  @Test
  void je_d3_a_factory_that_returns_one_object_gives_it_to_one_instance_at_a_time() throws Exception {
    Greeter shared = () -> "shared";
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, null, false, false, c -> shared));
    InstanceRef first = shim.start(ref("a"), null);
    assertSame(shared, TengriProxy.unwrap(shim.resolve(first)));
    // JE-D9 point 2: it was shared before; now a second instance is refused while the first runs
    assertThrows(ComponentFailedException.class, () -> shim.start(ref("a"), null));
    shim.stop(first);
    assertSame(shared, TengriProxy.unwrap(shim.resolve(shim.start(ref("a"), null))));
  }

  // ---- JE-D9: one object is behind one instance ----

  @Test
  void je_d9_an_object_registered_twice_is_refused_at_the_registration() throws Exception {
    Greeter object = () -> "one";
    EmbeddedShim shim = configured(EmbeddedComponent.ofObject(Greeter.class, object, "a", null));
    assertThrows(TengriInvalidCallException.class,
      () -> shim.register(EmbeddedComponent.ofObject(Greeter.class, object, "b", null)));
    assertEquals(1, shim.discover(null).components().size());
    // another object is fine
    shim.register(EmbeddedComponent.ofObject(Greeter.class, (Greeter) () -> "two", "c", null));
    assertEquals(2, shim.discover(null).components().size());
  }

  @Test
  void je_d9_a_factory_that_returns_a_shared_object_at_start_names_the_instance() throws Exception {
    Greeter shared = () -> "shared";
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> shared),
      EmbeddedComponent.of("b", Greeter.class, null, null, false, true, c -> shared));
    InstanceRef first = shim.start(ref("a"), null);
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> shim.start(ref("b"), null));
    assertTrue(ex.reason().contains(first.instanceId()), ex.reason());
    assertEquals(1, shim.running().size());
  }

  @Test
  void je_d9_a_factory_that_returns_a_shared_object_at_restart_and_at_reconfigure_is_refused() throws Exception {
    Greeter shared = () -> "shared";
    Greeter own = () -> "own";
    boolean[] share = {false};
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, null, false, false, c -> shared),
      EmbeddedComponent.of("b", Greeter.class, null, null, false, false, c -> share[0] ? shared : own));
    InstanceRef first = shim.start(ref("a"), null);
    InstanceRef other = shim.start(ref("b"), null);
    share[0] = true;
    ComponentFailedException reconfigured = assertThrows(ComponentFailedException.class,
      () -> shim.reconfigure(other, config("x", "y")));
    assertTrue(reconfigured.reason().contains(first.instanceId()), reconfigured.reason());
    // the old object stays behind the instance
    assertEquals("own", ((Greeter) shim.resolve(other)).greet());
    ComponentFailedException restarted = assertThrows(ComponentFailedException.class, () -> shim.restart(other));
    assertTrue(restarted.reason().contains(first.instanceId()), restarted.reason());
    // JH-D69: the failed restart removed the instance
    assertEquals(1, shim.running().size());
    // the first instance is untouched, and its own restart gives the same object back
    shim.restart(first);
    assertSame(shared, TengriProxy.unwrap(shim.resolve(first)));
  }

  @Test
  void je_d9_the_second_start_of_an_exported_object_is_refused() throws Exception {
    Greeter object = () -> "exported";
    EmbeddedShim shim = configured(EmbeddedComponent.ofObject(Greeter.class, object, "a", null));
    assertEquals(1, shim.running().size());
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> shim.start(ref("a"), null));
    assertTrue(ex.reason().contains(shim.running().get(0).instanceId()), ex.reason());
    assertEquals(1, shim.running().size());
  }

  // ---- JE-D10: stopping the instance of an exported object ends the export ----

  @Test
  void je_d10_start_after_the_stop_of_an_exported_object_raises_not_found() throws Exception {
    Greeter object = () -> "exported";
    EmbeddedShim shim = configured(EmbeddedComponent.ofObject(Greeter.class, object, "a", null));
    shim.stop(shim.running().get(0));
    assertTrue(shim.running().isEmpty());
    assertThrows(ComponentNotFoundException.class, () -> shim.start(ref("a"), null));
    assertTrue(shim.discover(null).components().isEmpty());
  }

  @Test
  void je_d10_the_same_object_exported_again_after_the_stop_runs() throws Exception {
    Greeter object = () -> "exported";
    EmbeddedShim shim = configured(EmbeddedComponent.ofObject(Greeter.class, object, "a", null));
    shim.stop(shim.running().get(0));
    shim.register(EmbeddedComponent.ofObject(Greeter.class, object, "a", null));
    assertEquals(1, shim.running().size());
    assertSame(object, TengriProxy.unwrap(shim.resolve(shim.running().get(0))));
  }

  @Test
  void je_d10_stop_of_the_instance_of_a_factory_component_keeps_the_component() throws Exception {
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, null, false, false, c -> (Greeter) () -> "a"));
    shim.stop(shim.start(ref("a"), null));
    assertEquals(1, shim.discover(null).components().size());
    assertTrue(shim.running().isEmpty());
    shim.start(ref("a"), null);
    assertEquals(1, shim.running().size());
  }

  @Test
  void je_d10_the_refusal_names_the_component_the_object_and_the_holding_instance() throws Exception {
    Greeter shared = () -> "shared";
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> shared),
      EmbeddedComponent.of("b", Greeter.class, null, null, false, true, c -> shared));
    InstanceRef first = shim.start(ref("a"), null);
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> shim.start(ref("b"), null));
    assertTrue(ex.getMessage().contains("b"), ex.getMessage());
    assertTrue(ex.getMessage().contains(shared.getClass().getName()), ex.getMessage());
    assertTrue(ex.getMessage().contains(first.instanceId()), ex.getMessage());
    assertFalse(ex.getMessage().equals(ComponentFailedException.MESSAGE));
  }

  @Test
  void je_d3_start_of_an_unknown_component_and_a_failing_factory_are_errors() throws Exception {
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("bad", Greeter.class, null, null, false, false, c -> {
        throw new IllegalStateException("boom");
      }), EmbeddedComponent.of("null", Greeter.class, null, null, false, false, c -> null));
    assertThrows(ComponentNotFoundException.class, () -> shim.start(ref("missing"), null));
    ComponentFailedException failed = assertThrows(ComponentFailedException.class, () -> shim.start(ref("bad"), null));
    assertEquals("bad", failed.componentId());
    assertTrue(failed.reason().contains("boom"));
    assertThrows(ComponentFailedException.class, () -> shim.start(ref("null"), null));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void je_d3_start_checks_a_required_entry() throws Exception {
    List<ConfigEntryDescription> entries = List.of(new ConfigEntryDescription("name", "A name", ConfigEntryKind.text,
      true, false, null, null, null, null));
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, entries, false, false, c -> (Greeter) () -> "a"));
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> shim.start(ref("a"), null));
    assertEquals("name", ex.entry());
  }

  @Test
  void je_d3_stop_closes_an_owned_object_and_not_another() throws Exception {
    Closing owned = new Closing("owned");
    Closing notOwned = new Closing("not owned");
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("owned", Greeter.class, null, null, false, true, c -> owned),
      EmbeddedComponent.of("other", Greeter.class, null, null, false, false, c -> notOwned));
    InstanceRef a = shim.start(ref("owned"), null);
    InstanceRef b = shim.start(ref("other"), null);
    shim.stop(a);
    shim.stop(b);
    assertEquals(1, owned.closed);
    assertEquals(0, notOwned.closed);
    assertTrue(shim.running().isEmpty());
    shim.stop(a);
    assertEquals(1, owned.closed);
    assertThrows(InstanceNotFoundException.class, () -> shim.resolve(a));
  }

  @Test
  void jh_d53_a_close_that_throws_is_component_failed_from_stop_and_the_instance_is_gone() throws Exception {
    Greeter bad = new BadClose();
    EmbeddedShim shim = configured(EmbeddedComponent.of("bad", Greeter.class, null, null, false, true, c -> bad));
    InstanceRef a = shim.start(ref("bad"), null);
    ComponentFailedException e = assertThrows(ComponentFailedException.class, () -> shim.stop(a));
    assertTrue(e.reason().contains("no close"), e.reason());
    assertTrue(shim.running().isEmpty());
    assertThrows(InstanceNotFoundException.class, () -> shim.resolve(a));
    // a second stop does nothing
    shim.stop(a);
  }

  @Test
  void jh_d53_the_close_of_the_shim_stops_every_instance_when_one_close_throws() throws Exception {
    Closing good = new Closing("good");
    EmbeddedShim shim = configured(EmbeddedComponent.of("bad", Greeter.class, null, null, false, true, c -> new BadClose()),
      EmbeddedComponent.of("good", Greeter.class, null, null, false, true, c -> good));
    shim.start(ref("bad"), null);
    shim.start(ref("good"), null);
    shim.close();
    assertEquals(1, good.closed);
    assertTrue(shim.running().isEmpty());
  }

  /** An instance whose close() throws. */
  static final class BadClose
    implements Greeter, AutoCloseable {

    @Override
    public String greet() {
      return "bad";
    }

    @Override
    public void close() throws Exception {
      throw new Exception("no close");
    }
  }

  // ---- JE-D3 point 3: restart and reconfigure ----

  @Test
  void je_d3_start_restart_and_reconfigure_give_the_config_to_the_factory() throws Exception {
    List<String> seen = new ArrayList<>();
    EmbeddedShim shim = configured(EmbeddedComponent.of("a", Greeter.class, null, null, false, false, c -> {
      seen.add(c.settings().get("name"));
      return (Greeter) () -> c.settings().get("name");
    }));
    InstanceRef instance = shim.start(ref("a"), config("name", "one"));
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
    EmbeddedShim shim = configured(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      if ("bad".equals(c.settings().get("name"))) throw new IllegalStateException("no");
      return c.settings().get("name") == null || c.settings().get("name").equals("first") ? first
        : new Closing(c.settings().get("name"));
    }));
    InstanceRef instance = shim.start(ref("a"), config("name", "first"));
    assertThrows(ComponentFailedException.class, () -> shim.reconfigure(instance, config("name", "bad")));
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
    EmbeddedShim shim = configured(greeter("a"));
    InstanceRef missing = new InstanceRef("nope", ref("a"), Map.of());
    assertThrows(InstanceNotFoundException.class, () -> shim.restart(missing));
    assertThrows(InstanceNotFoundException.class, () -> shim.reconfigure(missing, null));
  }

  @Test
  void je_d3_an_instance_keeps_the_capability_values_of_its_registration() throws Exception {
    Map<String, CapabilityValue> caps = Map.of("gpu", new CapabilityValue(true, null, null, null), "n",
      new CapabilityValue(null, 3L, null, null));
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, caps, null, false, false, c -> (Greeter) () -> "a"));
    InstanceRef started = shim.start(ref("a"), null);
    assertEquals(caps, started.capabilities());
    assertEquals(caps, shim.running().get(0).capabilities());
    shim.reconfigure(started, config("x", "y"));
    assertEquals(caps, shim.running().get(0).capabilities());
  }

  // ---- JE-D3 point 4: the auto start ----

  @Test
  void je_d3_an_auto_start_component_is_started_at_configShim_with_an_empty_config() throws Exception {
    List<Map<String, String>> seen = new ArrayList<>();
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(EmbeddedComponent.of("auto", Greeter.class, null, null, true, false, c -> {
      seen.add(c.settings());
      return (Greeter) () -> "auto";
    }));
    shim.register(greeter("manual"));
    assertEquals(0, seen.size());
    shim.configShim(new ShimConfig(Map.of()));
    assertEquals(List.of(Map.of()), seen);
    assertEquals(1, shim.running().size());
    assertEquals(ref("auto"), shim.running().get(0).component());
    shim.configShim(new ShimConfig(Map.of()));
    assertEquals(1, shim.running().size());
  }

  @Test
  void je_d3_an_auto_start_component_registered_later_is_started() throws Exception {
    EmbeddedShim shim = configured();
    shim.register(EmbeddedComponent.of("auto", Greeter.class, null, null, true, false, c -> (Greeter) () -> "auto"));
    assertEquals(1, shim.running().size());
    assertEquals("auto", ((Greeter) shim.resolve(shim.running().get(0))).greet());
  }

  @Test
  void je_d8_a_constructor_that_throws_at_the_auto_start_is_a_failing_candidate() throws Exception {
    IllegalStateException boom = new IllegalStateException("boom");
    EmbeddedComponent failing = EmbeddedComponent.of("auto", Greeter.class, null, null, true, false, c -> {
      throw boom;
    });
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(failing);
    shim.configShim(new ShimConfig(Map.of()));
    assertTrue(shim.running().isEmpty());
    assertEquals(List.of(ref("auto")), shim.discover(null).components());
    ComponentFailedException d = assertThrows(ComponentFailedException.class, () -> shim.describe(ref("auto")));
    assertTrue(d.reason().contains("boom"));
    assertSame(boom, d.getCause());
    ComponentFailedException s = assertThrows(ComponentFailedException.class, () -> shim.start(ref("auto"), null));
    assertSame(boom, s.getCause());
    // registered later, with the shim configured
    shim.register(EmbeddedComponent.of("auto2", Greeter.class, null, null, true, false, c -> {
      throw new IllegalStateException("boom");
    }));
    assertTrue(shim.running().isEmpty());
    assertEquals(2, shim.discover(null).components().size());
    assertThrows(ComponentFailedException.class, () -> shim.describe(ref("auto2")));
    // a healthy component beside it is not touched
    shim.register(greeter("ok"));
    assertEquals("ok", shim.describe(ref("ok")).component().componentId());
    // removing the component clears the fault
    shim.remove("auto");
    shim.register(EmbeddedComponent.of("auto", Greeter.class, null, null, false, false, c -> (Greeter) () -> "fixed"));
    assertEquals("auto", shim.describe(ref("auto")).component().componentId());
  }

  @Test
  void je_d8_an_invalid_config_at_the_auto_start_is_a_failing_candidate() throws Exception {
    List<ConfigEntryDescription> entries = List.of(new ConfigEntryDescription("name", "A name", ConfigEntryKind.text,
      true, false, null, null, null, null));
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(EmbeddedComponent.of("auto", Greeter.class, null, entries, true, false, c -> (Greeter) () -> "a"));
    shim.configShim(new ShimConfig(Map.of()));
    assertTrue(shim.running().isEmpty());
    assertEquals(List.of(ref("auto")), shim.discover(null).components());
    ComponentFailedException d = assertThrows(ComponentFailedException.class, () -> shim.describe(ref("auto")));
    assertTrue(d.reason().contains("name"));
    assertThrows(ComponentFailedException.class,
      () -> shim.start(ref("auto"), new ComponentConfig(Map.of("name", "x"))));
  }

  @Test
  void je_d8_an_io_failure_at_the_auto_start_warns_and_the_next_start_tries_again() throws Exception {
    int[] calls = {0};
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(EmbeddedComponent.of("auto", Greeter.class, null, null, true, false, c -> {
      if (++calls[0] == 1) throw new java.io.UncheckedIOException(new java.io.IOException("port busy"));
      return (Greeter) () -> "up";
    }));
    shim.configShim(new ShimConfig(Map.of()));
    assertEquals(1, calls[0]);
    assertTrue(shim.running().isEmpty());
    assertEquals("auto", shim.describe(ref("auto")).component().componentId());
    InstanceRef started = shim.start(ref("auto"), null);
    assertEquals(2, calls[0]);
    assertEquals("up", ((Greeter) shim.resolve(started)).greet());
  }

  @Test
  void je_d8_a_registration_whose_capabilities_break_the_contract_raises() throws Exception {
    Map<String, CapabilityValue> broken = Map.of("low", new CapabilityValue(null, 5L, null, null), "high",
      new CapabilityValue(null, 1L, null, null));
    EmbeddedShim shim = configured();
    assertThrows(com.diamondq.tengri.TengriInvalidCallException.class,
      () -> shim.register(EmbeddedComponent.of("a", RuleApi.class, broken, null, false, false, c -> new Object())));
    assertTrue(shim.discover(null).components().isEmpty());
  }

  // ---- removal ----

  @Test
  void je_d2_remove_closes_the_instances_of_the_component() throws Exception {
    Closing owned = new Closing("owned");
    EmbeddedShim shim = configured(
      EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> owned), greeter("b"));
    InstanceRef a = shim.start(ref("a"), null);
    shim.start(ref("b"), null);
    shim.remove("a");
    assertEquals(1, owned.closed);
    assertEquals(1, shim.running().size());
    assertThrows(InstanceNotFoundException.class, () -> shim.resolve(a));
    assertThrows(ComponentNotFoundException.class, () -> shim.start(ref("a"), null));
  }

  // ---- through the builder of the Tengri object ----

  /** A filter that matches every component that has no capability zz. */
  private static final String ALL = "(!(zz=true))";

  private static Tengri.Builder builder(Path folder) {
    return Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())));
  }

  @Test
  void je_d2_through_the_builder_a_host_gets_and_stops_an_instance(@TempDir Path folder) {
    Closing object = new Closing("hello");
    Tengri tengri = builder(folder).embeddedComponent(EmbeddedComponent.of("hello", Greeter.class,
      Map.of("gpu", new CapabilityValue(true, null, null, null)), null, false, true, c -> object)).build();
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    assertTrue(finder.find(ALL).isEmpty());
    Optional<InstanceEntry<Greeter>> got = finder.acquire("(&(gpu=true))", StartPolicy.ALWAYS);
    assertTrue(got.isPresent());
    assertSame(object, TengriProxy.unwrap(got.get().instance()));
    assertEquals("hello", got.get().instance().greet());
    assertEquals(1, finder.find(ALL).size());
    finder.stop(got.get());
    assertEquals(1, object.closed);
    assertTrue(finder.find(ALL).isEmpty());
  }

  @Test
  void je_d2_through_the_builder_a_later_registration_and_removal_reach_the_shim(@TempDir Path folder) {
    Tengri tengri = builder(folder).embeddedComponent(greeter("first")).build();
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    tengri.embeddedComponent(greeter("second"));
    assertTrue(finder.acquire(ALL, StartPolicy.NEVER).isEmpty());
    assertTrue(finder.acquire(ALL, StartPolicy.ALWAYS).isPresent());
    assertEquals(1, finder.find(ALL).size());
    tengri.removeEmbeddedComponent("first");
    tengri.removeEmbeddedComponent("second");
    assertTrue(finder.find(ALL).isEmpty());
  }

  @Test
  void je_d3_through_the_builder_an_auto_start_component_is_running_at_build_and_after_a_later_registration(
    @TempDir Path folder) {
    Tengri tengri = builder(folder).embeddedComponent(
      EmbeddedComponent.of("auto", Greeter.class, null, null, true, false, c -> (Greeter) () -> "auto")).build();
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    List<InstanceEntry<Greeter>> found = finder.find(ALL);
    assertEquals(1, found.size());
    assertEquals("auto", found.get(0).instance().greet());
    assertEquals("auto", found.get(0).ref().component().componentId());
    tengri.embeddedComponent(
      EmbeddedComponent.of("late", Greeter.class, null, null, true, false, c -> (Greeter) () -> "late"));
    assertEquals(2, finder.find(ALL).size());
  }

  @Test
  void je_d3_through_the_builder_reconfigure_keeps_the_old_object_when_it_fails(@TempDir Path folder) {
    Tengri tengri = builder(folder).embeddedComponent(EmbeddedComponent.of("a", Greeter.class, null, null, false, false, c -> {
      if ("bad".equals(c.settings().get("name"))) throw new IllegalStateException("no");
      return (Greeter) () -> c.settings().getOrDefault("name", "none");
    })).build();
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    InstanceEntry<Greeter> started = finder.acquire(ALL, StartPolicy.ALWAYS, config("name", "one")).orElseThrow();
    assertThrows(TengriException.class, () -> finder.reconfigure(started, config("name", "bad")));
    assertEquals("one", finder.find(ALL).get(0).instance().greet());
    finder.reconfigure(started, config("name", "two"));
    assertEquals("two", finder.find(ALL).get(0).instance().greet());
  }
}
