package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * EO-D34, EO-D35, EO-D36 and JH-D49: a component that is a proxy, a component that another component made, and a
 * result that is data or a component, run with a fake in-JVM shim that puts the {@link TengriProxy} around its objects as
 * the real shims do.
 */
class ComponentReturnHostTest {

  /** A medialy-style contract: methods that return and take components of the contract itself. */
  @Contract("com.diamondq.tengri.test.Medialy")
  @ReturnsInstance
  interface Medialy {

    String name();

    @ContractMethod("create")
    Medialy create();

    @ContractMethod("self")
    Medialy self();

    @ContractMethod("given")
    Medialy given();

    @ContractMethod("pass")
    Medialy pass(Medialy other);

    @ContractMethod("withModel")
    Medialy withModel(String model) throws ComponentFailedException;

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

    final Supplier<Tengri> tengri;

    /** What {@code given()} returns, set by a test. */
    Medialy given;

    /** What the last {@code pass} was given. */
    Medialy received;

    Impl(String name, List<String> events, Supplier<Tengri> tengri) {
      this.name = name;
      this.events = events;
      this.tengri = tengri;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public Medialy create() {
      // EO-D35 point 1: a component is made through the finder, with a start that the shim does
      return tengri.get().finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow().instance();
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
    public Medialy pass(Medialy other) {
      received = other;
      return other;
    }

    @Override
    public Medialy withModel(String model) {
      // a plain object that the host does not know (EO-D36 point 2)
      return new Impl(model, events, tengri);
    }

    @Override
    public Optional<Medialy> maybe(String n) {
      return n.isEmpty() ? Optional.empty() : Optional.of(new Impl(n, events, tengri));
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

  /** A fake in-JVM shim with one component, which puts the proxy of the core API around its objects. */
  static class ProxyShim
    implements JavaShim, TengriAware, AutoCloseable {

    /** An instance of the shim: the object behind its proxy is replaced by a restart. */
    static final class Own {
      final InstanceRef instance;

      Impl impl;

      final Object proxy;

      Own(InstanceRef instance, Impl impl, Object proxy) {
        this.instance = instance;
        this.impl = impl;
        this.proxy = proxy;
      }
    }

    final List<String> events = new ArrayList<>();

    final Map<String, Own> own = new LinkedHashMap<>();

    final List<ConfigEntryDescription> entries = new ArrayList<>();

    final List<ComponentConfig> starts = new ArrayList<>();

    volatile Tengri tengri;

    int counter;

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
      return new ComponentDescription(component, entries, Map.of("x", flag(true)));
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) {
      starts.add(config);
      String id = "i" + (++counter);
      InstanceRef instance = new InstanceRef(id, REF, Map.of("x", flag(true)));
      Impl impl = new Impl("m" + counter, events, () -> tengri);
      Object proxy = TengriProxy.wrap(Medialy.class, impl, () -> own.containsKey(id), TengriProxy.known(() -> tengri));
      own.put(id, new Own(instance, impl, proxy));
      return instance;
    }

    @Override
    public void stop(InstanceRef instance) {
      Own removed = own.remove(instance.instanceId());
      if (removed != null) {
        removed.impl.close();
      }
    }

    @Override
    public void restart(InstanceRef instance) {
      Own o = own.get(instance.instanceId());
      Impl replacement = new Impl(o.impl.name + "r", events, () -> tengri);
      Impl old = o.impl;
      TengriProxy.handle(o.proxy).orElseThrow().swap(replacement);
      o.impl = replacement;
      old.close();
    }

    @Override
    public void reconfigure(InstanceRef instance, ComponentConfig config) {
      events.add("reconfigure " + instance.instanceId());
    }

    @Override
    public List<InstanceRef> running() {
      List<InstanceRef> result = new ArrayList<>();
      for (Own o : own.values()) {
        result.add(o.instance);
      }
      return result;
    }

    @Override
    public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
      Own o = own.get(instance.instanceId());
      if (o == null) {
        throw new InstanceNotFoundException(instance.instanceId());
      }
      return o.proxy;
    }

    @Override
    public void close() {
      for (Own o : new ArrayList<>(own.values())) {
        own.remove(o.instance.instanceId());
        o.impl.close();
      }
    }
  }

  static Tengri host(ProxyShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  static InstanceEntry<Medialy> start(Tengri tengri) {
    return tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
  }

  @Test
  void eo_d34_one_instance_has_one_proxy_that_the_host_hands_out_every_time() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> entry = start(tengri);
    Medialy proxy = entry.instance();
    assertNotSame(shim.own.get("i1").impl, proxy);
    assertSame(proxy, tengri.finder(Medialy.class).find("(x=true)").get(0).instance());
    assertSame(proxy, tengri.knownInstance(shim.own.get("i1").impl).orElseThrow().instance());
    assertSame(proxy, tengri.knownInstance(proxy).orElseThrow().instance());
    assertSame(proxy, tengri.instanceById(entry.ref().instanceId()).orElseThrow().instance());
    assertEquals(entry.ref(), tengri.instanceById("fake:i1").orElseThrow().ref());
  }

  @Test
  void eo_d34_this_is_converted_into_the_proxy_of_its_instance() {
    ProxyShim shim = new ProxyShim();
    InstanceEntry<Medialy> entry = start(host(shim));
    assertSame(entry.instance(), entry.instance().self());
    assertEquals(entry.instance(), entry.instance().self());
    assertEquals(1, shim.running().size());
  }

  @Test
  void eo_d34_the_proxy_stays_the_same_across_a_restart() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> entry = start(tengri);
    shim.restart(new InstanceRef("i1", REF, Map.of()));
    assertEquals("m1r", entry.instance().name());
    assertSame(entry.instance(), entry.instance().self());
    assertSame(entry.instance(), tengri.finder(Medialy.class).find("(x=true)").get(0).instance());
  }

  @Test
  void jh_d49_a_result_that_the_host_knows_is_its_proxy() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> producer = start(tengri);
    InstanceEntry<Medialy> other = start(tengri);
    // the proxy that the host hands out, and the real object behind it, both give the one proxy
    shim.own.get("i1").impl.given = other.instance();
    assertSame(other.instance(), producer.instance().given());
    shim.own.get("i1").impl.given = shim.own.get("i2").impl;
    assertSame(other.instance(), producer.instance().given());
    assertEquals(2, shim.running().size());
    assertEquals(2, tengri.finder(Medialy.class).find("(x=true)").size());
  }

  @Test
  void jh_d49_an_argument_that_the_host_knows_is_given_to_the_component_as_its_proxy() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> first = start(tengri);
    InstanceEntry<Medialy> second = start(tengri);
    // the caller holds the real object of the second instance, and hands it over
    Medialy result = first.instance().pass(shim.own.get("i2").impl);
    assertSame(second.instance(), shim.own.get("i1").impl.received);
    assertSame(second.instance(), result);
    // the proxy itself, and an argument that is null, go through
    assertSame(second.instance(), first.instance().pass(second.instance()));
    assertNull(first.instance().pass(null));
  }

  @Test
  void jh_d49_an_optional_result_that_the_host_knows_is_its_proxy() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> producer = start(tengri);
    assertTrue(producer.instance().maybe("").isEmpty());
    // an unknown object in an optional is refused
    assertThrows(UndeclaredThrowableException.class, () -> producer.instance().maybe("stranger"));
  }

  @Test
  void eo_d36_a_result_that_the_host_does_not_know_raises_component_failed_and_registers_nothing() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> producer = start(tengri);
    ComponentFailedException e =
      assertThrows(ComponentFailedException.class, () -> producer.instance().withModel("model"));
    assertTrue(e.reason().contains("withModel"), e.reason());
    assertEquals(Medialy.class.getName(), e.componentId());
    assertEquals(1, shim.running().size());
    assertEquals(1, tengri.finder(Medialy.class).find("(x=true)").size());
    assertTrue(shim.events.isEmpty());
  }

  @Test
  void eo_d36_a_null_result_and_a_data_result_are_not_converted() {
    ProxyShim shim = new ProxyShim();
    InstanceEntry<Medialy> producer = start(host(shim));
    assertNull(producer.instance().nothing());
    assertNull(producer.instance().given());
    assertEquals("m1", producer.instance().name());
    assertEquals(1, shim.running().size());
  }

  @Test
  void eo_d35_a_component_that_another_made_is_an_ordinary_instance() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> creator = start(tengri);
    Medialy created = creator.instance().create();
    assertNotSame(creator.instance(), created);
    InstanceRef instance = tengri.instanceOf(created).orElseThrow();
    assertEquals("fake:i2", instance.instanceId());
    assertNotEquals(creator.ref().instanceId(), instance.instanceId());
    assertEquals(REF, instance.component());
    // the values start from its own described values (EO-D35 point 2)
    assertEquals(Map.of("x", flag(true)), instance.capabilities());
    // listed by running, found by find and acquire
    assertEquals(2, shim.running().size());
    ComponentFinder<Medialy> finder = tengri.finder(Medialy.class);
    assertEquals(List.of("fake:i1", "fake:i2"), finder.find("(x=true)").stream().map(e -> e.ref().instanceId()).toList());
    assertSame(created, finder.find("(x=true)").get(1).instance());
    assertSame(created, finder.instanceOf(created).orElseThrow().instance());
    assertEquals("fake:i1", finder.acquire("(x=true)", StartPolicy.NEVER).orElseThrow().ref().instanceId());
  }

  @Test
  void eo_d35_a_created_instance_is_returned_by_the_creator_as_its_proxy() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> creator = start(tengri);
    Medialy created = creator.instance().create();
    shim.own.get("i1").impl.given = shim.own.get("i2").impl;
    assertSame(created, creator.instance().given());
    assertEquals(2, shim.running().size());
  }

  @Test
  void eo_d35_a_created_instance_is_restarted_and_reconfigured_like_any_other() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    Medialy created = start(tengri).instance().create();
    InstanceEntry<Medialy> entry = tengri.finder(Medialy.class).instanceOf(created).orElseThrow();
    tengri.finder(Medialy.class).reconfigure(entry, new ComponentConfig(Map.of()));
    assertEquals(List.of("reconfigure i2"), shim.events);
  }

  @Test
  void eo_d35_the_stop_of_the_creator_does_not_stop_the_created_instance() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> creator = start(tengri);
    Medialy created = creator.instance().create();
    tengri.finder(Medialy.class).stop(creator);
    assertEquals(List.of("close m1"), shim.events);
    assertEquals("m2", created.name());
    assertThrows(IllegalStateException.class, () -> creator.instance().name());
    assertEquals(1, shim.running().size());
    assertEquals(1, tengri.finder(Medialy.class).find("(x=true)").size());
  }

  @Test
  void eo_d35_the_restart_and_the_reconfigure_of_the_creator_do_not_stop_the_created_instance() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> creator = start(tengri);
    Medialy created = creator.instance().create();
    shim.restart(new InstanceRef("i1", REF, Map.of()));
    tengri.finder(Medialy.class).reconfigure(creator, new ComponentConfig(Map.of()));
    assertEquals(List.of("close m1", "reconfigure i1"), shim.events);
    assertEquals("m2", created.name());
    assertEquals(2, shim.running().size());
  }

  @Test
  void eo_d35_only_the_stop_of_the_created_instance_ends_it() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> creator = start(tengri);
    Medialy created = creator.instance().create();
    ComponentFinder<Medialy> finder = tengri.finder(Medialy.class);
    finder.stop(finder.instanceOf(created).orElseThrow());
    assertEquals(List.of("close m2"), shim.events);
    // EO-D34 point 4: a call on the proxy of a stopped instance raises the error of the language
    assertThrows(IllegalStateException.class, created::name);
    assertTrue(tengri.instanceOf(created).isEmpty());
    assertEquals("m1", creator.instance().name());
    // a second stop raises no error
    finder.stop(new InstanceEntry<>(tengri.instanceById("fake:i1").orElseThrow().ref(), null));
    finder.stop(new InstanceEntry<>(new InstanceRef("fake:i2", REF, Map.of()), null));
    assertEquals(List.of("close m2", "close m1"), shim.events);
  }

  @Test
  void eo_d35_closing_the_host_stops_every_instance_with_no_order_between_them() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    Medialy created = start(tengri).instance().create();
    tengri.close();
    assertEquals(2, shim.events.size());
    assertTrue(shim.events.containsAll(List.of("close m1", "close m2")));
    assertTrue(shim.running().isEmpty());
    assertThrows(IllegalStateException.class, created::name);
  }

  @Test
  void eo_d34_a_call_after_the_stop_raises_the_error_of_the_language_for_a_gone_object() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    tengri.finder(Medialy.class).stop(parent);
    assertThrows(IllegalStateException.class, () -> parent.instance().create());
    // the methods of Object still work on a stopped proxy
    assertEquals(parent.instance(), parent.instance());
    assertNotEquals(null, parent.instance().toString());
    assertEquals(parent.instance().hashCode(), parent.instance().hashCode());
  }

  @Test
  void jh_d41_a_contract_that_is_not_marked_gets_the_stable_proxy() {
    TengriHostApiTest.Greeter real = () -> "hi";
    TengriHostApiTest.Greeter proxy =
      TengriProxy.wrap(TengriHostApiTest.Greeter.class, real, () -> true, o -> Optional.empty());
    assertNotSame(real, proxy);
    assertSame(real, TengriProxy.unwrap(proxy));
    assertFalse(TengriProxy.isMarked(TengriHostApiTest.Greeter.class));
    assertTrue(TengriProxy.isMarked(Medialy.class));
    assertEquals("hi", proxy.greet());
  }

  @Test
  void jh_d50_instance_by_id_gives_the_reference_and_the_proxy_and_is_empty_for_none() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> entry = start(tengri);
    InstanceEntry<Object> found = tengri.instanceById(entry.ref().instanceId()).orElseThrow();
    assertSame(entry.instance(), found.instance());
    assertEquals(entry.ref(), found.ref());
    assertTrue(tengri.instanceById(null).isEmpty());
    assertTrue(tengri.instanceById("fake:nope").isEmpty());
    assertTrue(tengri.instanceById("nocolon").isEmpty());
  }

  @Test
  void jh_d31_instance_of_an_unknown_object_or_null_is_empty() {
    Tengri tengri = host(new ProxyShim());
    assertTrue(tengri.instanceOf(null).isEmpty());
    assertTrue(tengri.instanceOf(new Impl("x", new ArrayList<>(), () -> tengri)).isEmpty());
    assertTrue(tengri.instanceOf("not a component").isEmpty());
    assertTrue(tengri.instanceById(null).isEmpty());
    assertTrue(tengri.instanceById("fake:nope").isEmpty());
    assertTrue(tengri.instanceById("nocolon").isEmpty());
    assertTrue(tengri.instanceById("other:i1").isEmpty());
  }

  @Test
  void jh_d31_instance_of_gives_the_instance_for_the_proxy_and_for_the_real_object() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    assertEquals(parent.ref(), tengri.instanceOf(parent.instance()).orElseThrow());
    assertEquals(parent.ref(), tengri.instanceOf(shim.own.get("i1").impl).orElseThrow());
    assertSame(parent.instance(), tengri.knownInstance(shim.own.get("i1").impl).orElseThrow().instance());
  }
}
