package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * ES-D20, EO-D25, EO-D26 and JH-D31: a method that returns an instance, with the proxy, the child instances and the stop
 * of children of the core API, run with a fake in-JVM shim that is built on {@link InstanceChildren} as the real shims
 * are.
 */
class ComponentReturnHostTest {

  /** A medialy-style contract: a method that returns an instance of the contract itself. */
  @Contract("com.diamondq.tengri.test.Medialy")
  @ReturnsInstance
  interface Medialy {

    String name();

    @ContractMethod("withModel")
    Medialy withModel(String model);

    @ContractMethod("self")
    Medialy self();

    @ContractMethod("given")
    Medialy given();

    @ContractMethod("maybe")
    Optional<Medialy> maybe(String name);

    @ContractMethod("nothing")
    Medialy nothing();
  }

  /** The real instance. */
  static class Impl
    implements Medialy, AutoCloseable {

    final String name;

    final List<String> events;

    /** What {@code given()} returns, set by a test. */
    Medialy given;

    Impl(String name, List<String> events) {
      this.name = name;
      this.events = events;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public Medialy withModel(String model) {
      return new Impl(model, events);
    }

    @Override
    public Medialy self() {
      return this;
    }

    @Override
    public Medialy given() {
      return given;
    }

    @Override
    public Optional<Medialy> maybe(String n) {
      return n.isEmpty() ? Optional.empty() : Optional.of(new Impl(n, events));
    }

    @Override
    public Medialy nothing() {
      return null;
    }

    @Override
    public void close() {
      events.add("close " + name);
    }
  }

  private static final ComponentRef REF = new ComponentRef("m", "com.diamondq.tengri.test.Medialy");

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  /** A fake in-JVM shim with one component, built on InstanceChildren. */
  static class ChildShim
    implements JavaShim, TengriAware, AutoCloseable {

    record Own(InstanceRef instance, Impl impl, Object proxy) {
    }

    final List<String> events = new ArrayList<>();

    final Map<String, Own> own = new LinkedHashMap<>();

    volatile Tengri tengri;

    int counter;

    int childCounter;

    final InstanceChildren children;

    ChildShim() {
      this(null);
    }

    ChildShim(java.util.function.BiFunction<Object, Map<String, CapabilityValue>, Map<String, CapabilityValue>> caps) {
      children = caps == null ? new InstanceChildren(() -> tengri, () -> "c" + (++childCounter))
        : new InstanceChildren(() -> tengri, () -> "c" + (++childCounter), caps);
    }

    @Override
    public void attach(Tengri attached) {
      tengri = attached;
    }

    @Override
    public ShimConfigDescription describeShim() {
      return new ShimConfigDescription(List.of());
    }

    @Override
    public void configShim(ShimConfig config) {
    }

    @Override
    public DiscoverResult discover(String seed) {
      return new DiscoverResult("s", List.of(REF), List.of(), true);
    }

    @Override
    public ComponentDescription describe(ComponentRef component) {
      return new ComponentDescription(component, List.of(), Map.of("x", flag(true)));
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) {
      String id = "i" + (++counter);
      InstanceRef instance = new InstanceRef(id, REF, Map.of("x", flag(true)), null);
      Impl impl = new Impl("parent" + counter, events);
      Object proxy = children.wrap(Medialy.class, impl, () -> own.containsKey(id) ? own.get(id).instance() : null);
      own.put(id, new Own(instance, impl, proxy));
      return instance;
    }

    @Override
    public void stop(InstanceRef instance) {
      children.stopChildrenOf(instance.instanceId());
      if (children.stop(instance.instanceId())) {
        return;
      }
      Own removed = own.remove(instance.instanceId());
      if (removed != null) {
        removed.impl().close();
      }
    }

    @Override
    public void restart(InstanceRef instance) throws NotRestartableException {
      children.requireRestartable(instance.instanceId());
    }

    @Override
    public void reconfigure(InstanceRef instance, ComponentConfig config) throws NotRestartableException {
      children.requireRestartable(instance.instanceId());
    }

    @Override
    public List<InstanceRef> running() {
      List<InstanceRef> result = new ArrayList<>();
      for (Own o : own.values()) {
        result.add(o.instance());
      }
      result.addAll(children.running());
      return result;
    }

    @Override
    public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
      Optional<Object> child = children.resolve(instance.instanceId());
      if (child.isPresent()) {
        return child.get();
      }
      Own o = own.get(instance.instanceId());
      if (o == null) {
        throw new InstanceNotFoundException(instance.instanceId());
      }
      return o.proxy();
    }

    @Override
    public void close() {
      children.closeAll();
      for (Own o : new ArrayList<>(own.values())) {
        own.remove(o.instance().instanceId());
        o.impl().close();
      }
    }
  }

  private static Tengri host(ChildShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  private static InstanceEntry<Medialy> start(Tengri tengri) {
    return tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
  }

  @Test
  void jh_d31_a_medialy_style_with_model_returns_a_stoppable_child_that_find_does_not_list() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy child = parent.instance().withModel("model one");
    assertEquals("model one", child.name());
    InstanceRef instance = tengri.instanceOf(child).orElseThrow();
    assertEquals(parent.ref().instanceId(), instance.parentInstanceId());
    // find and get skip it (EO-D25 point 5), and the shim lists it
    ComponentFinder<Medialy> finder = tengri.finder(Medialy.class);
    assertEquals(1, finder.find("(x=true)").size());
    assertEquals(parent.ref().instanceId(), finder.find("(x=true)").get(0).ref().instanceId());
    assertEquals(parent.ref().instanceId(), finder.acquire("(x=true)", StartPolicy.NEVER).orElseThrow().ref().instanceId());
    assertEquals(2, shim.running().size());
    // the caller stops it, and it is gone
    tengri.finder(Medialy.class).stop(new InstanceEntry<>(instance, null));
    assertEquals(List.of("close model one"), shim.events);
    assertEquals(1, shim.running().size());
    assertTrue(tengri.instanceOf(child).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
  }

  @Test
  void es_d20_a_returned_component_is_the_contract_itself() {
    ChildShim shim = new ChildShim();
    InstanceEntry<Medialy> parent = start(host(shim));
    Medialy child = parent.instance().withModel("a");
    assertInstanceOf(Medialy.class, child);
    assertNotSame(parent.instance(), child);
  }

  @Test
  void eo_d25_the_child_has_its_own_id_a_component_ref_and_the_values_of_its_parent() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    InstanceRef one = tengri.instanceOf(parent.instance().withModel("a")).orElseThrow();
    InstanceRef two = tengri.instanceOf(parent.instance().withModel("b")).orElseThrow();
    assertNotEquals(parent.ref().instanceId(), one.instanceId());
    assertNotEquals(one.instanceId(), two.instanceId());
    assertEquals("m/withModel", one.component().componentId());
    assertEquals("com.diamondq.tengri.test.Medialy", one.component().contractId());
    assertEquals(Map.of("x", flag(true)), one.capabilities());
    assertEquals("fake:c1", one.instanceId());
    assertEquals("fake:i1", one.parentInstanceId());
    assertEquals("m/maybe", tengri.instanceOf(parent.instance().maybe("z").orElseThrow()).orElseThrow().component().componentId());
  }

  @Test
  void eo_d25_the_values_of_a_child_can_be_replaced_by_the_shim() {
    ChildShim shim = new ChildShim((object, values) -> {
      Map<String, CapabilityValue> own = new LinkedHashMap<>(values);
      own.put("name", new CapabilityValue(null, null, ((Medialy) object).name(), null));
      return own;
    });
    Tengri tengri = host(shim);
    InstanceRef child = tengri.instanceOf(start(tengri).instance().withModel("lion")).orElseThrow();
    assertEquals("lion", child.capabilities().get("name").text());
    assertEquals(flag(true), child.capabilities().get("x"));
  }

  @Test
  void eo_d25_a_child_of_a_child_has_its_child_as_the_parent() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    Medialy child = start(tengri).instance().withModel("a");
    Medialy grandchild = child.withModel("b");
    assertEquals(tengri.instanceOf(child).orElseThrow().instanceId(),
      tengri.instanceOf(grandchild).orElseThrow().parentInstanceId());
    assertEquals("m/withModel/withModel", tengri.instanceOf(grandchild).orElseThrow().component().componentId());
  }

  @Test
  void eo_d25_the_stop_of_a_parent_stops_its_children_first() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy child = parent.instance().withModel("child");
    Medialy grandchild = child.withModel("grandchild");
    Medialy sibling = parent.instance().withModel("sibling");
    tengri.finder(Medialy.class).stop(parent);
    assertEquals(3, shim.events.indexOf("close parent1"));
    assertEquals(4, shim.events.size());
    assertTrue(shim.events.indexOf("close grandchild") < shim.events.indexOf("close child"));
    assertThrows(IllegalStateException.class, grandchild::name);
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, sibling::name);
    assertThrows(IllegalStateException.class, () -> parent.instance().name());
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d25_the_stop_of_a_child_stops_its_own_children_and_not_its_parent() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy child = parent.instance().withModel("child");
    Medialy grandchild = child.withModel("grandchild");
    tengri.finder(Medialy.class).stop(tengri.finder(Medialy.class).instanceOf(child).orElseThrow());
    assertEquals(List.of("close grandchild", "close child"), shim.events);
    assertThrows(IllegalStateException.class, grandchild::name);
    assertEquals("parent1", parent.instance().name());
  }

  @Test
  void jh_d40_a_child_is_found_by_the_finder_instance_of_and_stopped() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy child = parent.instance().withModel("child");
    ComponentFinder<Medialy> finder = tengri.finder(Medialy.class);
    InstanceEntry<Medialy> entry = finder.instanceOf(child).orElseThrow();
    assertEquals(parent.ref().instanceId(), entry.ref().parentInstanceId());
    assertTrue(tengri.finder(TengriHostApiTest.Greeter.class).instanceOf(child).isEmpty());
    finder.stop(entry);
    assertEquals(List.of("close child"), shim.events);
    assertTrue(finder.instanceOf(child).isEmpty());
  }

  @Test
  void eo_d25_the_stop_of_a_child_twice_raises_no_error() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    Medialy child = start(tengri).instance().withModel("child");
    InstanceRef instance = tengri.instanceOf(child).orElseThrow();
    tengri.finder(Medialy.class).stop(new InstanceEntry<>(instance, null));
    tengri.finder(Medialy.class).stop(new InstanceEntry<>(instance, null));
    assertEquals(List.of("close child"), shim.events);
  }

  @Test
  void eo_d25_closing_the_shim_stops_every_child() {
    ChildShim shim = new ChildShim();
    InstanceEntry<Medialy> parent = start(host(shim));
    Medialy child = parent.instance().withModel("child");
    shim.close();
    assertEquals(List.of("close child", "close parent1"), shim.events);
    assertThrows(IllegalStateException.class, child::name);
  }

  @Test
  void eo_d25_a_call_after_the_stop_raises_the_error_of_the_language_for_a_gone_object() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    tengri.finder(Medialy.class).stop(parent);
    assertThrows(IllegalStateException.class, () -> parent.instance().withModel("late"));
    // the methods of Object still work on a stopped proxy
    assertEquals(parent.instance(), parent.instance());
    assertNotEquals(null, parent.instance().toString());
    assertEquals(parent.instance().hashCode(), parent.instance().hashCode());
  }

  @Test
  void eo_d25_restart_and_reconfigure_of_a_child_raise_not_restartable() throws Exception {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    Medialy child = start(tengri).instance().withModel("child");
    InstanceRef instance = tengri.instanceOf(child).orElseThrow();
    InstanceRef unqualified = new InstanceRef("c1", instance.component(), instance.capabilities(), "i1");
    NotRestartableException restart = assertThrows(NotRestartableException.class, () -> shim.restart(unqualified));
    assertEquals("c1", restart.instanceId());
    assertThrows(NotRestartableException.class, () -> shim.reconfigure(unqualified, new ComponentConfig(Map.of())));
    // the host raises it without describing a component id that no shim knows
    TengriException host = assertThrows(TengriException.class,
      () -> tengri.finder(Medialy.class).reconfigure(new InstanceEntry<>(instance, null), new ComponentConfig(Map.of())));
    assertInstanceOf(NotRestartableException.class, host.getCause());
    // the parent is not a child
    shim.restart(new InstanceRef("i1", REF, Map.of(), null));
    tengri.finder(Medialy.class).reconfigure(new InstanceEntry<>(new InstanceRef("fake:i1", REF, Map.of(), null), null), new ComponentConfig(Map.of()));
  }

  @Test
  void eo_d26_a_component_that_returns_itself_makes_no_child() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy result = parent.instance().self();
    assertSame(parent.instance(), result);
    assertEquals(1, shim.running().size());
    InstanceRef instance = tengri.instanceOf(result).orElseThrow();
    assertEquals(parent.ref().instanceId(), instance.instanceId());
    assertNull(instance.parentInstanceId());
    // it is public, and whoever started it still owns it
    assertEquals(1, tengri.finder(Medialy.class).find("(x=true)").size());
  }

  private static void assertNull(Object value) {
    org.junit.jupiter.api.Assertions.assertNull(value);
  }

  @Test
  void eo_d26_a_component_that_returns_an_instance_from_the_provider_returns_it_as_it_is() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> producer = start(tengri);
    InstanceEntry<Medialy> other = start(tengri);
    shim.own.get("i1").impl().given = other.instance();
    Medialy result = producer.instance().given();
    assertSame(other.instance(), result);
    assertEquals(2, shim.running().size());
    assertNull(tengri.instanceOf(result).orElseThrow().parentInstanceId());
    assertEquals(2, tengri.finder(Medialy.class).find("(x=true)").size());
    // the stop of the producer does not stop it
    tengri.finder(Medialy.class).stop(producer);
    assertEquals("parent2", other.instance().name());
    assertEquals(List.of("close parent1"), shim.events);
  }

  @Test
  void eo_d26_a_component_that_returns_the_real_object_of_a_known_instance_gives_the_instance() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> producer = start(tengri);
    InstanceEntry<Medialy> other = start(tengri);
    // the real object, not the proxy that the host hands out
    shim.own.get("i1").impl().given = shim.own.get("i2").impl();
    Medialy result = producer.instance().given();
    assertSame(other.instance(), result);
    assertEquals(2, shim.running().size());
  }

  @Test
  void eo_d26_a_component_that_returns_its_child_again_returns_the_same_child() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> producer = start(tengri);
    Medialy child = producer.instance().withModel("child");
    shim.own.get("i1").impl().given = ((Impl) shim.children.child("c1").orElseThrow().target());
    assertSame(child, producer.instance().given());
    assertEquals(2, shim.running().size());
  }

  @Test
  void jh_d31_a_null_or_an_empty_result_makes_no_child() {
    ChildShim shim = new ChildShim();
    InstanceEntry<Medialy> parent = start(host(shim));
    assertNull(parent.instance().nothing());
    assertNull(parent.instance().given());
    assertTrue(parent.instance().maybe("").isEmpty());
    assertEquals(1, shim.running().size());
  }

  @Test
  void jh_d31_a_method_that_does_not_return_a_component_goes_through_to_the_real_object() {
    ChildShim shim = new ChildShim();
    InstanceEntry<Medialy> parent = start(host(shim));
    assertEquals("parent1", parent.instance().name());
  }

  @Test
  void jh_d41_an_contract_that_is_not_marked_gets_the_stable_proxy() {
    InstanceChildren children = new InstanceChildren(() -> null, () -> "c1");
    TengriHostApiTest.Greeter real = () -> "hi";
    TengriHostApiTest.Greeter proxy = children.wrap(TengriHostApiTest.Greeter.class, real, () -> null);
    assertNotSame(real, proxy);
    assertSame(real, TengriProxy.unwrap(proxy));
    assertFalse(TengriProxy.isMarked(TengriHostApiTest.Greeter.class));
    assertTrue(TengriProxy.isMarked(Medialy.class));
    assertThrows(IllegalStateException.class, proxy::greet);
    assertEquals("hi", TengriProxy.wrap(TengriHostApiTest.Greeter.class, real, () -> true, (m, p) -> p).greet());
  }

  @Test
  void jh_d31_instance_of_an_unknown_object_or_null_is_empty() {
    Tengri tengri = host(new ChildShim());
    assertTrue(tengri.instanceOf(null).isEmpty());
    assertTrue(tengri.instanceOf(new Impl("x", new ArrayList<>())).isEmpty());
    assertTrue(tengri.instanceOf("not a component").isEmpty());
  }

  @Test
  void jh_d31_instance_of_gives_the_instance_for_the_proxy_and_for_the_real_object() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    assertEquals(parent.ref(), tengri.instanceOf(parent.instance()).orElseThrow());
    assertEquals(parent.ref(), tengri.instanceOf(shim.own.get("i1").impl()).orElseThrow());
    assertSame(parent.instance(), tengri.knownInstance(shim.own.get("i1").impl()).orElseThrow().instance());
  }

  @Test
  void jh_d31_the_host_stops_the_children_of_a_shim_that_does_not_do_it_itself() {
    FakeShim shim = new FakeShim("a");
    InstanceRef parent = shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of(), "parent");
    InstanceRef child = new InstanceRef("a2", new ComponentRef("p/with", "com.diamondq.tengri.test.Greeter"), Map.of(), parent.instanceId());
    InstanceRef grandchild = new InstanceRef("a3", new ComponentRef("p/with/with", "com.diamondq.tengri.test.Greeter"), Map.of(), "a2");
    shim.instances.put("a3", grandchild);
    shim.instances.put("a2", child);
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    tengri.finder(TengriHostApiTest.Greeter.class)
      .stop(new InstanceEntry<>(new InstanceRef("fake:a1", parent.component(), Map.of(), null), null));
    List<String> stops = new ArrayList<>();
    for (String call : shim.calls) {
      if (call.startsWith("stop")) {
        stops.add(call);
      }
    }
    assertEquals(List.of("stop a3", "stop a2", "stop a1"), stops);
    assertTrue(shim.instances.isEmpty());
  }

  @Test
  void eo_d25_a_listed_child_carries_its_parent_with_the_name_of_the_shim() {
    FakeShim shim = new FakeShim("a");
    InstanceRef parent = shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of(), "parent");
    shim.instances.put("a2", new InstanceRef("a2", new ComponentRef("p/with", "com.diamondq.tengri.test.Greeter"), Map.of(), parent.instanceId()));
    shim.objects.put("a2", (TengriHostApiTest.Greeter) () -> "child");
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    // find skips the child, which is private
    List<InstanceEntry<TengriHostApiTest.Greeter>> found =
      tengri.finder(TengriHostApiTest.Greeter.class).find("(!(componentId=none))");
    assertEquals(1, found.size());
    assertEquals("parent", found.get(0).instance().greet());
    // instanceOf gives the child with the qualified ids
    TengriHostApiTest.Greeter object = (TengriHostApiTest.Greeter) shim.objects.get("a2");
    InstanceRef instance = tengri.instanceOf(object).orElseThrow();
    assertEquals("fake:a2", instance.instanceId());
    assertEquals("fake:a1", instance.parentInstanceId());
  }
}
