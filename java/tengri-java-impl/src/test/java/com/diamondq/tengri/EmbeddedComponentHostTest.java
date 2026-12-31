package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * JE-D1, JE-D2 and JH-D22: the embedded components in the host, run with a fake embedded shim that also implements the
 * registry.
 */
class EmbeddedComponentHostTest {

  /** A fake embedded shim: it keeps the registered components and the instances, and records its calls in order. */
  static final class FakeEmbeddedShim
    extends TengriHostApiTest.FakeShim
    implements EmbeddedComponentRegistry {

    final List<String> events = new ArrayList<>();
    final List<EmbeddedComponent> registered = new ArrayList<>();

    FakeEmbeddedShim() {
      super("e");
    }

    @Override
    public void register(EmbeddedComponent component) {
      events.add("register " + component.componentId());
      // like the embedded shim, the registry is the record of the ids (JE-D1 point 3)
      for (EmbeddedComponent other : registered)
        if (other.componentId().equals(component.componentId()))
          throw new TengriInvalidCallException("The embedded component " + component.componentId() + " is already registered");
      registered.add(component);
    }

    @Override
    public void remove(String componentId) {
      events.add("remove " + componentId);
      registered.removeIf(p -> p.componentId().equals(componentId));
    }

    @Override
    public void configShim(ShimConfig config) {
      events.add("configShim");
      super.configShim(config);
    }

    @Override
    public void stop(InstanceRef instance) {
      events.add("stop " + instance.instanceId());
      super.stop(instance);
    }
  }

  private static EmbeddedComponent instance(String id) {
    return EmbeddedComponent.of(id, Greeter.class, null, null, false, false, config -> (Greeter) () -> id);
  }

  private static TengriImpl.Builder builder(FakeEmbeddedShim shim) {
    return TengriImpl.builder().shimForTest(TengriImpl.EMBEDDED_SHIM_NAME, shim, new ShimConfig(Map.of()));
  }

  @Test
  void je_d1_helper_fills_the_contract_id_from_the_annotation() {
    EmbeddedComponent made = EmbeddedComponent.of("p", Greeter.class, Map.of("a", new CapabilityValue(true, null, null, null)),
      null, true, true, config -> "x");
    assertEquals("com.diamondq.tengri.test.Greeter", made.contractId());
    assertEquals("p", made.componentId());
    assertTrue(made.autoStart());
    assertTrue(made.ownsObject());
    assertTrue(made.entries().isEmpty());
    assertEquals(1, made.capabilities().size());
  }

  @Test
  void je_d1_helper_and_record_reject_bad_arguments() {
    assertThrows(TengriInvalidCallException.class,
      () -> EmbeddedComponent.of("p", Runnable.class, null, null, false, false, config -> "x"));
    assertThrows(TengriInvalidCallException.class,
      () -> EmbeddedComponent.of("p", null, null, null, false, false, config -> "x"));
    assertThrows(TengriInvalidCallException.class, () -> new EmbeddedComponent("", "com.diamondq.tengri.test.G", null, null, false, false, c -> "x"));
    assertThrows(TengriInvalidCallException.class, () -> new EmbeddedComponent("p", "com.diamondq.tengri.test.G", null, null, false, false, null));
    assertThrows(TengriInvalidCallException.class, () -> TengriImpl.builder().embeddedComponent(null));
  }

  @Test
  void je_d2_builder_registers_each_component_before_config_shim() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    builder(shim).embeddedComponent(instance("one")).embeddedComponent(instance("two")).build();
    assertEquals(List.of("register one", "register two", "configShim"), shim.events);
  }

  @Test
  void je_d1_duplicate_component_id_fails_at_build() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    TengriImpl.Builder builder = builder(shim).embeddedComponent(instance("one")).embeddedComponent(instance("one"));
    TengriException e = assertThrows(TengriException.class, builder::build);
    assertTrue(e.getMessage().contains("one"), e.getMessage());
    assertTrue(shim.events.isEmpty(), "nothing is registered or configured: " + shim.events);
  }

  @Test
  void je_d2_later_registration_and_removal_reach_the_registry() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    Tengri tengri = builder(shim).build();
    shim.events.clear();
    tengri.embeddedComponent(instance("late"));
    assertEquals(List.of("register late"), shim.events);
    tengri.removeEmbeddedComponent("late");
    assertEquals(List.of("register late", "remove late"), shim.events);
    assertTrue(shim.registered.isEmpty());
    // the id is free again
    tengri.embeddedComponent(instance("late"));
    assertEquals(1, shim.registered.size());
  }

  @Test
  void je_d1_duplicate_at_a_later_call_raises_and_registers_nothing() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    Tengri tengri = builder(shim).embeddedComponent(instance("one")).build();
    TengriException e = assertThrows(TengriException.class, () -> tengri.embeddedComponent(instance("one")));
    assertTrue(e.getMessage().contains("one"), e.getMessage());
    assertEquals(1, shim.registered.size());
    assertThrows(TengriInvalidCallException.class, () -> tengri.embeddedComponent(null));
    assertThrows(TengriInvalidCallException.class, () -> tengri.removeEmbeddedComponent(null));
  }

  @Test
  void je_d1_removal_stops_the_running_instances_of_that_component_first() {
    FakeEmbeddedShim shim = new FakeEmbeddedShim();
    Tengri tengri = builder(shim).embeddedComponent(instance("one")).embeddedComponent(instance("two")).build();
    InstanceRef a = shim.running("one", "com.diamondq.tengri.test.Greeter", Map.of(), "a");
    InstanceRef b = shim.running("one", "com.diamondq.tengri.test.Greeter", Map.of(), "b");
    InstanceRef c = shim.running("two", "com.diamondq.tengri.test.Greeter", Map.of(), "c");
    shim.events.clear();
    tengri.removeEmbeddedComponent("one");
    assertEquals(List.of("stop " + a.instanceId(), "stop " + b.instanceId(), "remove one"), shim.events);
    assertEquals(List.of(c), shim.running());
    // an unknown id is ignored: the registry has no component of it, and stops no instance
    shim.events.clear();
    tengri.removeEmbeddedComponent("none");
    assertEquals(List.of("remove none"), shim.events);
    assertEquals(List.of(c), shim.running());
  }

  @Test
  void jh_d22_without_an_embedded_shim_a_later_registration_raises() {
    FakeShimOnly other = new FakeShimOnly();
    Tengri tengri = TengriImpl.builder().shimForTest("other", other, new ShimConfig(Map.of())).build();
    assertThrows(TengriException.class, () -> tengri.embeddedComponent(instance("one")));
    assertThrows(TengriException.class, () -> tengri.removeEmbeddedComponent("one"));
    assertThrows(TengriException.class,
      () -> TengriImpl.builder().shimForTest("other", other, new ShimConfig(Map.of())).embeddedComponent(instance("one"))
        .build());
  }

  @Test
  void jh_d22_build_without_the_embedded_class_and_with_a_component_raises() {
    // the shim classes are not on the class path of the core API (JH-D37)
    TengriException e = assertThrows(TengriException.class, () -> TengriImpl.builder().embeddedComponent(instance("one")).build());
    assertTrue(e.getMessage().contains("com.diamondq.tengri.shim.embedded.EmbeddedShim"), e.getMessage());
  }

  @Test
  void jh_d22_find_lists_the_embedded_instances_first_and_the_same_component_id_is_no_clash() throws Exception {
    FakeEmbeddedShim embedded = new FakeEmbeddedShim();
    TengriHostApiTest.FakeShim jar = new TengriHostApiTest.FakeShim("j");
    // the jar shim is added first on purpose: the embedded shim still comes first
    Tengri tengri = TengriImpl.builder().shimForTest("jar", jar, new ShimConfig(Map.of()))
      .shimForTest(TengriImpl.EMBEDDED_SHIM_NAME, embedded, new ShimConfig(Map.of())).build();
    Map<String, CapabilityValue> values = Map.of("a", new CapabilityValue(true, null, null, null));
    jar.running("p", "com.diamondq.tengri.test.Greeter", values, "from jar");
    embedded.running("p", "com.diamondq.tengri.test.Greeter", values, "from embedded");
    List<InstanceEntry<Greeter>> found = tengri.finder(Greeter.class).find("(a=true)");
    assertEquals(2, found.size());
    assertEquals("from embedded", found.get(0).instance().greet());
    assertTrue(found.get(0).ref().instanceId().startsWith("embedded:"));
    assertEquals("from jar", found.get(1).instance().greet());
    assertTrue(found.get(1).ref().instanceId().startsWith("jar:"));
    assertFalse(found.get(0).ref().instanceId().equals(found.get(1).ref().instanceId()));
    assertEquals(new ComponentRef("p", "com.diamondq.tengri.test.Greeter"), found.get(0).ref().component());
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
    ComponentConfig seen = new ComponentConfig(Map.of("k", "v"));
    List<ComponentConfig> given = new ArrayList<>();
    EmbeddedComponent made = EmbeddedComponent.of("p", Greeter.class, null, null, false, false, config -> {
      given.add(config);
      return (Greeter) () -> "x";
    });
    made.factory().apply(seen);
    assertEquals(List.of(seen), given);
  }
}
