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
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginDescription;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginInstanceNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.PluginShimConfigDescription;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * ES-D20, EO-D25, EO-D26 and JH-D31: a method that returns a plugin, with the proxy, the child instances and the stop
 * of children of the core API, run with a fake in-JVM shim that is built on {@link PluginChildren} as the real shims
 * are.
 */
class PluginReturnHostTest {

  /** A medialy-style plugin interface: a method that returns a plugin of the interface itself. */
  @TengriInterface("Medialy")
  @TengriReturnsPlugin
  interface Medialy {

    String name();

    @TengriMethod("withModel")
    Medialy withModel(String model);

    @TengriMethod("self")
    Medialy self();

    @TengriMethod("given")
    Medialy given();

    @TengriMethod("maybe")
    Optional<Medialy> maybe(String name);

    @TengriMethod("nothing")
    Medialy nothing();
  }

  /** The real plugin object. */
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

  private static final PluginRef REF = new PluginRef("m", "Medialy");

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  /** A fake in-JVM shim with one plugin, built on PluginChildren. */
  static class ChildShim
    implements JavaPluginShim, TengriAware, AutoCloseable {

    record Own(PluginInstance instance, Impl impl, Object proxy) {
    }

    final List<String> events = new ArrayList<>();

    final Map<String, Own> own = new LinkedHashMap<>();

    volatile Tengri tengri;

    int counter;

    int childCounter;

    final PluginChildren children;

    ChildShim() {
      this(null);
    }

    ChildShim(java.util.function.BiFunction<Object, Map<String, CapabilityValue>, Map<String, CapabilityValue>> caps) {
      children = caps == null ? new PluginChildren(() -> tengri, () -> "c" + (++childCounter))
        : new PluginChildren(() -> tengri, () -> "c" + (++childCounter), caps);
    }

    @Override
    public void attach(Tengri attached) {
      tengri = attached;
    }

    @Override
    public PluginShimConfigDescription describeShim() {
      return new PluginShimConfigDescription(List.of());
    }

    @Override
    public void configShim(PluginShimConfig config) {
    }

    @Override
    public DiscoverResult discover(String seed) {
      return new DiscoverResult("s", List.of(REF), List.of(), true);
    }

    @Override
    public PluginDescription describe(PluginRef plugin) {
      return new PluginDescription(plugin, List.of(), Map.of("x", flag(true)));
    }

    @Override
    public PluginInstance start(PluginRef plugin, PluginConfig config) {
      String id = "i" + (++counter);
      PluginInstance instance = new PluginInstance(id, REF, Map.of("x", flag(true)), null);
      Impl impl = new Impl("parent" + counter, events);
      Object proxy = children.wrap(Medialy.class, impl, () -> own.containsKey(id) ? own.get(id).instance() : null);
      own.put(id, new Own(instance, impl, proxy));
      return instance;
    }

    @Override
    public void stop(PluginInstance instance) {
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
    public void restart(PluginInstance instance) throws NotRestartableException {
      children.requireRestartable(instance.instanceId());
    }

    @Override
    public void reconfigure(PluginInstance instance, PluginConfig config) throws NotRestartableException {
      children.requireRestartable(instance.instanceId());
    }

    @Override
    public List<PluginInstance> running() {
      List<PluginInstance> result = new ArrayList<>();
      for (Own o : own.values()) {
        result.add(o.instance());
      }
      result.addAll(children.running());
      return result;
    }

    @Override
    public Object resolve(PluginInstance instance) throws PluginInstanceNotFoundException {
      Optional<Object> child = children.resolve(instance.instanceId());
      if (child.isPresent()) {
        return child.get();
      }
      Own o = own.get(instance.instanceId());
      if (o == null) {
        throw new PluginInstanceNotFoundException(instance.instanceId());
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
    return TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
  }

  private static TengriInstance<Medialy> start(Tengri tengri) {
    return tengri.provider(Medialy.class).get("(x=true)", StartPolicy.ALWAYS).orElseThrow();
  }

  @Test
  void jh_d31_a_medialy_style_with_model_returns_a_stoppable_child_that_find_does_not_list() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    Medialy child = parent.plugin().withModel("model one");
    assertEquals("model one", child.name());
    PluginInstance instance = tengri.instanceOf(child).orElseThrow();
    assertEquals(parent.instance().instanceId(), instance.parentInstanceId());
    // find and get skip it (EO-D25 point 5), and the shim lists it
    TengriProvider<Medialy> provider = tengri.provider(Medialy.class);
    assertEquals(1, provider.find("(x=true)").size());
    assertEquals(parent.instance().instanceId(), provider.find("(x=true)").get(0).instance().instanceId());
    assertEquals(parent.instance().instanceId(), provider.get("(x=true)", StartPolicy.NEVER).orElseThrow().instance().instanceId());
    assertEquals(2, shim.running().size());
    // the caller stops it, and it is gone
    tengri.stop(instance);
    assertEquals(List.of("close model one"), shim.events);
    assertEquals(1, shim.running().size());
    assertTrue(tengri.instanceOf(child).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
  }

  @Test
  void es_d20_a_returned_plugin_is_the_interface_itself() {
    ChildShim shim = new ChildShim();
    TengriInstance<Medialy> parent = start(host(shim));
    Medialy child = parent.plugin().withModel("a");
    assertInstanceOf(Medialy.class, child);
    assertNotSame(parent.plugin(), child);
  }

  @Test
  void eo_d25_the_child_has_its_own_id_a_plugin_ref_and_the_values_of_its_parent() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    PluginInstance one = tengri.instanceOf(parent.plugin().withModel("a")).orElseThrow();
    PluginInstance two = tengri.instanceOf(parent.plugin().withModel("b")).orElseThrow();
    assertNotEquals(parent.instance().instanceId(), one.instanceId());
    assertNotEquals(one.instanceId(), two.instanceId());
    assertEquals("m/withModel", one.plugin().pluginId());
    assertEquals("Medialy", one.plugin().interfaceId());
    assertEquals(Map.of("x", flag(true)), one.capabilities());
    assertEquals("fake:c1", one.instanceId());
    assertEquals("fake:i1", one.parentInstanceId());
    assertEquals("m/maybe", tengri.instanceOf(parent.plugin().maybe("z").orElseThrow()).orElseThrow().plugin().pluginId());
  }

  @Test
  void eo_d25_the_values_of_a_child_can_be_replaced_by_the_shim() {
    ChildShim shim = new ChildShim((object, values) -> {
      Map<String, CapabilityValue> own = new LinkedHashMap<>(values);
      own.put("name", new CapabilityValue(null, null, ((Medialy) object).name(), null));
      return own;
    });
    Tengri tengri = host(shim);
    PluginInstance child = tengri.instanceOf(start(tengri).plugin().withModel("lion")).orElseThrow();
    assertEquals("lion", child.capabilities().get("name").text());
    assertEquals(flag(true), child.capabilities().get("x"));
  }

  @Test
  void eo_d25_a_child_of_a_child_has_its_child_as_the_parent() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    Medialy child = start(tengri).plugin().withModel("a");
    Medialy grandchild = child.withModel("b");
    assertEquals(tengri.instanceOf(child).orElseThrow().instanceId(),
      tengri.instanceOf(grandchild).orElseThrow().parentInstanceId());
    assertEquals("m/withModel/withModel", tengri.instanceOf(grandchild).orElseThrow().plugin().pluginId());
  }

  @Test
  void eo_d25_the_stop_of_a_parent_stops_its_children_first() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    Medialy child = parent.plugin().withModel("child");
    Medialy grandchild = child.withModel("grandchild");
    Medialy sibling = parent.plugin().withModel("sibling");
    tengri.stop(parent.instance());
    assertEquals(3, shim.events.indexOf("close parent1"));
    assertEquals(4, shim.events.size());
    assertTrue(shim.events.indexOf("close grandchild") < shim.events.indexOf("close child"));
    assertThrows(IllegalStateException.class, grandchild::name);
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, sibling::name);
    assertThrows(IllegalStateException.class, () -> parent.plugin().name());
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d25_the_stop_of_a_child_stops_its_own_children_and_not_its_parent() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    Medialy child = parent.plugin().withModel("child");
    Medialy grandchild = child.withModel("grandchild");
    tengri.stop(tengri.instanceOf(child).orElseThrow());
    assertEquals(List.of("close grandchild", "close child"), shim.events);
    assertThrows(IllegalStateException.class, grandchild::name);
    assertEquals("parent1", parent.plugin().name());
  }

  @Test
  void eo_d25_the_stop_of_a_child_twice_raises_no_error() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    Medialy child = start(tengri).plugin().withModel("child");
    PluginInstance instance = tengri.instanceOf(child).orElseThrow();
    tengri.stop(instance);
    tengri.stop(instance);
    assertEquals(List.of("close child"), shim.events);
  }

  @Test
  void eo_d25_closing_the_shim_stops_every_child() {
    ChildShim shim = new ChildShim();
    TengriInstance<Medialy> parent = start(host(shim));
    Medialy child = parent.plugin().withModel("child");
    shim.close();
    assertEquals(List.of("close child", "close parent1"), shim.events);
    assertThrows(IllegalStateException.class, child::name);
  }

  @Test
  void eo_d25_a_call_after_the_stop_raises_the_error_of_the_language_for_a_gone_object() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    tengri.stop(parent.instance());
    assertThrows(IllegalStateException.class, () -> parent.plugin().withModel("late"));
    // the methods of Object still work on a stopped proxy
    assertEquals(parent.plugin(), parent.plugin());
    assertNotEquals(null, parent.plugin().toString());
    assertEquals(parent.plugin().hashCode(), parent.plugin().hashCode());
  }

  @Test
  void eo_d25_restart_and_reconfigure_of_a_child_raise_not_restartable() throws Exception {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    Medialy child = start(tengri).plugin().withModel("child");
    PluginInstance instance = tengri.instanceOf(child).orElseThrow();
    PluginInstance unqualified = new PluginInstance("c1", instance.plugin(), instance.capabilities(), "i1");
    NotRestartableException restart = assertThrows(NotRestartableException.class, () -> shim.restart(unqualified));
    assertEquals("c1", restart.instanceId());
    assertThrows(NotRestartableException.class, () -> shim.reconfigure(unqualified, new PluginConfig(Map.of())));
    // the host raises it without describing a plugin id that no shim knows
    TengriException host = assertThrows(TengriException.class,
      () -> tengri.reconfigure(instance, new PluginConfig(Map.of())));
    assertInstanceOf(NotRestartableException.class, host.getCause());
    // the parent is not a child
    shim.restart(new PluginInstance("i1", REF, Map.of(), null));
    tengri.reconfigure(new PluginInstance("fake:i1", REF, Map.of(), null), new PluginConfig(Map.of()));
  }

  @Test
  void eo_d26_a_plugin_that_returns_itself_makes_no_child() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    Medialy result = parent.plugin().self();
    assertSame(parent.plugin(), result);
    assertEquals(1, shim.running().size());
    PluginInstance instance = tengri.instanceOf(result).orElseThrow();
    assertEquals(parent.instance().instanceId(), instance.instanceId());
    assertNull(instance.parentInstanceId());
    // it is public, and whoever started it still owns it
    assertEquals(1, tengri.provider(Medialy.class).find("(x=true)").size());
  }

  private static void assertNull(Object value) {
    org.junit.jupiter.api.Assertions.assertNull(value);
  }

  @Test
  void eo_d26_a_plugin_that_returns_an_instance_from_the_provider_returns_it_as_it_is() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> producer = start(tengri);
    TengriInstance<Medialy> other = start(tengri);
    shim.own.get("i1").impl().given = other.plugin();
    Medialy result = producer.plugin().given();
    assertSame(other.plugin(), result);
    assertEquals(2, shim.running().size());
    assertNull(tengri.instanceOf(result).orElseThrow().parentInstanceId());
    assertEquals(2, tengri.provider(Medialy.class).find("(x=true)").size());
    // the stop of the producer does not stop it
    tengri.stop(producer.instance());
    assertEquals("parent2", other.plugin().name());
    assertEquals(List.of("close parent1"), shim.events);
  }

  @Test
  void eo_d26_a_plugin_that_returns_the_real_object_of_a_known_instance_gives_the_instance() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> producer = start(tengri);
    TengriInstance<Medialy> other = start(tengri);
    // the real object, not the proxy that the host hands out
    shim.own.get("i1").impl().given = shim.own.get("i2").impl();
    Medialy result = producer.plugin().given();
    assertSame(other.plugin(), result);
    assertEquals(2, shim.running().size());
  }

  @Test
  void eo_d26_a_plugin_that_returns_its_child_again_returns_the_same_child() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> producer = start(tengri);
    Medialy child = producer.plugin().withModel("child");
    shim.own.get("i1").impl().given = ((Impl) shim.children.child("c1").orElseThrow().target());
    assertSame(child, producer.plugin().given());
    assertEquals(2, shim.running().size());
  }

  @Test
  void jh_d31_a_null_or_an_empty_result_makes_no_child() {
    ChildShim shim = new ChildShim();
    TengriInstance<Medialy> parent = start(host(shim));
    assertNull(parent.plugin().nothing());
    assertNull(parent.plugin().given());
    assertTrue(parent.plugin().maybe("").isEmpty());
    assertEquals(1, shim.running().size());
  }

  @Test
  void jh_d31_a_method_that_does_not_return_a_plugin_goes_through_to_the_real_object() {
    ChildShim shim = new ChildShim();
    TengriInstance<Medialy> parent = start(host(shim));
    assertEquals("parent1", parent.plugin().name());
  }

  @Test
  void jh_d41_an_interface_that_is_not_marked_gets_the_stable_proxy() {
    PluginChildren children = new PluginChildren(() -> null, () -> "c1");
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
    assertTrue(tengri.instanceOf("not a plugin").isEmpty());
  }

  @Test
  void jh_d31_instance_of_gives_the_instance_for_the_proxy_and_for_the_real_object() {
    ChildShim shim = new ChildShim();
    Tengri tengri = host(shim);
    TengriInstance<Medialy> parent = start(tengri);
    assertEquals(parent.instance(), tengri.instanceOf(parent.plugin()).orElseThrow());
    assertEquals(parent.instance(), tengri.instanceOf(shim.own.get("i1").impl()).orElseThrow());
    assertSame(parent.plugin(), tengri.knownInstance(shim.own.get("i1").impl()).orElseThrow().plugin());
  }

  @Test
  void jh_d31_the_host_stops_the_children_of_a_shim_that_does_not_do_it_itself() {
    FakeShim shim = new FakeShim("a");
    PluginInstance parent = shim.running("p", "Greeter", Map.of(), "parent");
    PluginInstance child = new PluginInstance("a2", new PluginRef("p/with", "Greeter"), Map.of(), parent.instanceId());
    PluginInstance grandchild = new PluginInstance("a3", new PluginRef("p/with/with", "Greeter"), Map.of(), "a2");
    shim.instances.put("a3", grandchild);
    shim.instances.put("a2", child);
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
    tengri.stop(new PluginInstance("fake:a1", parent.plugin(), Map.of(), null));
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
    PluginInstance parent = shim.running("p", "Greeter", Map.of(), "parent");
    shim.instances.put("a2", new PluginInstance("a2", new PluginRef("p/with", "Greeter"), Map.of(), parent.instanceId()));
    shim.objects.put("a2", (TengriHostApiTest.Greeter) () -> "child");
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
    // find skips the child, which is private
    List<TengriInstance<TengriHostApiTest.Greeter>> found =
      tengri.provider(TengriHostApiTest.Greeter.class).find("(!(pluginId=none))");
    assertEquals(1, found.size());
    assertEquals("parent", found.get(0).plugin().greet());
    // instanceOf gives the child with the qualified ids
    TengriHostApiTest.Greeter object = (TengriHostApiTest.Greeter) shim.objects.get("a2");
    PluginInstance instance = tengri.instanceOf(object).orElseThrow();
    assertEquals("fake:a2", instance.instanceId());
    assertEquals("fake:a1", instance.parentInstanceId());
  }
}
