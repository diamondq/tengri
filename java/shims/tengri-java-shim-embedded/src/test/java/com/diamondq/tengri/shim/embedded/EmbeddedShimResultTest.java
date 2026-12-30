package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.lang.reflect.Proxy;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The embedded shim gives a result that is data or the proxy of a known instance, and an instance that another makes
 * is independent (EO-D35, EO-D36, JH-D49).
 */
class EmbeddedShimResultTest {

  /** A filter that matches every instance. */
  private static final String ALL = "(!(zz=true))";

  @TempDir
  Path mTemp;

  /** What the test objects record, in order. */
  static final List<String> EVENTS = new ArrayList<>();

  /** An instance whose {@code withModel} returns a new object, itself, or an object that the test gives it. */
  static class Node
    implements HandleApi, TengriCapabilityReporter<HandleApi.HandleApiCapabilities>, AutoCloseable {

    final String name;

    /** What {@code withModel} returns for the model "other", set by the test. */
    Object other;

    /** The values that {@code reported} was asked with. */
    final List<HandleApi.HandleApiCapabilities> asked = new ArrayList<>();

    Node(String name) {
      this.name = name;
    }

    @Override
    public HandleApi.HandleApiCapabilities reported(HandleApi.HandleApiCapabilities described) {
      asked.add(described);
      return null;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public HandleApi withModel(String model) {
      if (model.equals("self")) return this;
      if (model.equals("other")) return (HandleApi) other;
      return new Node("made-" + model);
    }

    @Override
    public Optional<HandleApi> maybeModel(String model) {
      return Optional.of(withModel(model));
    }

    @Override
    public void close() {
      EVENTS.add("close " + name);
    }
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new HandleApi.HandleApiCapabilities(streaming, limit).toValues();
  }

  private static EmbeddedComponent instance(String id, Function<ComponentConfig, Object> factory) {
    return EmbeddedComponent.of(id, HandleApi.class, values(false, 1), null, false, true, factory);
  }

  private EmbeddedShim shim(EmbeddedComponent... components)
    throws Exception {
    EVENTS.clear();
    EmbeddedShim shim = new EmbeddedShim();
    for (EmbeddedComponent p : components)
      shim.register(p);
    shim.configShim(new ShimConfig(Map.of()));
    return shim;
  }

  private static InstanceRef start(EmbeddedShim shim, String id) throws Exception {
    return shim.start(new ComponentRef(id, "com.diamondq.tengri.test.HandleApi"), new ComponentConfig(Map.of()));
  }

  private Tengri tengri(EmbeddedComponent... components) {
    EVENTS.clear();
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mTemp.toString())));
    for (EmbeddedComponent p : components)
      builder.embeddedComponent(p);
    return builder.build();
  }

  @Test
  void je_d4_a_marked_contract_and_an_unmarked_one_both_get_the_stable_proxy() throws Exception {
    Node node = new Node("p");
    EmbeddedShim shim = shim(instance("p", c -> node));
    Object object = shim.resolve(start(shim, "p"));
    assertNotSame(node, object);
    assertTrue(Proxy.isProxyClass(object.getClass()));

    CapApi real = new EmbeddedShimCapabilitiesTest.Silent();
    EmbeddedShim plain = shim(EmbeddedComponent.of("c", CapApi.class, new CapApi.CapApiCapabilities(false, 1)
      .toValues(), null, false, false, c -> real));
    Object plainObject = plain.resolve(plain.start(new ComponentRef("c", "com.diamondq.tengri.test.CapApi"), new ComponentConfig(Map.of())));
    assertTrue(Proxy.isProxyClass(plainObject.getClass()));
    assertSame(real, TengriProxy.unwrap(plainObject));
  }

  @Test
  void eo_d36_a_result_that_is_not_a_known_component_raises_component_failed_and_makes_no_instance() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    HandleApi object = (HandleApi) shim.resolve(start(shim, "p"));
    UndeclaredThrowableException thrown = assertThrows(UndeclaredThrowableException.class, () -> object.withModel("m"));
    assertInstanceOf(ComponentFailedException.class, thrown.getCause());
    assertThrows(UndeclaredThrowableException.class, () -> object.maybeModel("m"));
    // the shim made no instance of the object that the method returned
    assertEquals(1, shim.running().size());
    assertEquals("p", object.name());
  }

  @Test
  void eo_d26_a_component_that_returns_itself_gives_its_own_proxy() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    HandleApi object = (HandleApi) shim.resolve(start(shim, "p"));
    assertSame(object, object.withModel("self"));
    assertSame(object, object.maybeModel("self").orElseThrow());
    assertEquals(1, shim.running().size());
  }

  @Test
  void jh_d49_a_known_instance_that_a_method_returns_is_handed_out_as_its_proxy() {
    Node producer = new Node("p");
    Tengri tengri = tengri(instance("p", c -> producer), instance("o", c -> new Node("o")));
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> other = finder.acquire("(componentId=o)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<HandleApi> creator = finder.acquire("(componentId=p)", StartPolicy.ALWAYS).orElseThrow();
    producer.other = other.instance();

    HandleApi returned = creator.instance().withModel("other");
    assertSame(other.instance(), returned);
    assertEquals(other.ref().instanceId(), tengri.instanceOf(returned).orElseThrow().instanceId());
  }

  @Test
  void eo_d35_an_instance_that_another_makes_is_listed_found_and_independent_of_its_creator() {
    Tengri tengri = tengri(instance("p", c -> new Node("p")), instance("o", c -> new Node("o")));
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> creator = finder.acquire("(componentId=p)", StartPolicy.ALWAYS).orElseThrow();
    // the creator asks the finder for another component, which is an ordinary instance
    InstanceEntry<HandleApi> made = finder.acquire("(componentId=o)", StartPolicy.ALWAYS).orElseThrow();
    assertEquals(2, finder.find(ALL).size());
    assertEquals(1, finder.find("(componentId=o)").size());
    assertEquals(made.ref().instanceId(), finder.acquire("(componentId=o)", StartPolicy.NEVER).orElseThrow().ref()
      .instanceId());

    // the stop of the creator stops no other instance
    finder.stop(creator);
    assertEquals(List.of("close p"), EVENTS);
    assertEquals(1, finder.find(ALL).size());
    assertEquals("o", made.instance().name());
  }

  @Test
  void eo_d35_restart_and_reconfigure_of_one_instance_stop_no_other() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")), instance("o", c -> new Node("o")));
    InstanceRef creator = start(shim, "p");
    InstanceRef other = start(shim, "o");
    HandleApi otherObject = (HandleApi) shim.resolve(other);

    shim.restart(creator);
    assertEquals(List.of("close p"), EVENTS);
    shim.reconfigure(creator, new ComponentConfig(Map.of("x", "y")));
    assertEquals(List.of("close p", "close p"), EVENTS);
    assertEquals(2, shim.running().size());
    assertEquals("o", otherObject.name());
    assertSame(otherObject, shim.resolve(other));
  }

  @Test
  void eo_d35_the_stop_of_an_instance_stops_no_other_and_the_close_of_the_shim_stops_every_one() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")), instance("o", c -> new Node("o")));
    InstanceRef creator = start(shim, "p");
    start(shim, "o");
    shim.stop(creator);
    assertEquals(List.of("close p"), EVENTS);
    assertEquals(1, shim.running().size());
    shim.close();
    assertEquals(List.of("close p", "close o"), EVENTS);
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d36_an_instance_is_asked_for_its_capabilities_with_its_own_described_values() throws Exception {
    Node node = new Node("p");
    EmbeddedShim shim = shim(instance("p", c -> node));
    InstanceRef ref = start(shim, "p");
    assertEquals(values(false, 1), ref.capabilities());
    assertEquals(List.of(new HandleApi.HandleApiCapabilities(false, 1)), node.asked);
  }
}
