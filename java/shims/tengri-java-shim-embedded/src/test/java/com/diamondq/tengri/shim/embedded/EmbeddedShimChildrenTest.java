package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The embedded shim wraps a component that returns instances (EO-D35, EO-D26, JE-D4 points 1 and 2). */
class EmbeddedShimChildrenTest {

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
      return name.startsWith("child") ? new HandleApi.HandleApiCapabilities(described.streaming(), described.limit()
        + 100) : null;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public HandleApi withModel(String model) {
      if (model.equals("self")) return this;
      if (model.equals("other")) return (HandleApi) other;
      return new Node("child-" + model);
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

  private static List<InstanceRef> children(EmbeddedShim shim) {
    return shim.running().stream().filter(i -> i.parentInstanceId() != null).toList();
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
  void eo_d35_a_returned_new_object_is_a_child_instance() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    InstanceRef parent = start(shim, "p");
    HandleApi child = ((HandleApi) shim.resolve(parent)).withModel("m");
    assertEquals("child-m", child.name());
    List<InstanceRef> children = children(shim);
    assertEquals(1, children.size());
    InstanceRef instance = children.get(0);
    assertEquals(parent.instanceId(), instance.parentInstanceId());
    assertEquals(new ComponentRef("p/withModel", "com.diamondq.tengri.test.HandleApi"), instance.component());
    assertNotEquals(parent.instanceId(), instance.instanceId());
    assertEquals(2, shim.running().size());
    assertSame(child, shim.resolve(instance));
  }

  @Test
  void eo_d35_a_child_starts_with_the_values_of_its_parent_and_its_own_answer_replaces_them() throws Exception {
    Node node = new Node("p");
    EmbeddedShim shim = shim(instance("p", c -> node));
    InstanceRef parent = start(shim, "p");
    assertEquals(values(false, 1), parent.capabilities());
    ((HandleApi) shim.resolve(parent)).withModel("m");
    // the child was asked with the values of its parent and answered limit + 100
    assertEquals(values(false, 101), children(shim).get(0).capabilities());
    assertEquals(List.of(new HandleApi.HandleApiCapabilities(false, 1)), node.asked);
  }

  @Test
  void eo_d35_a_child_cannot_be_restarted_or_reconfigured() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    ((HandleApi) shim.resolve(start(shim, "p"))).withModel("m");
    InstanceRef child = children(shim).get(0);
    assertThrows(NotRestartableException.class, () -> shim.restart(child));
    assertThrows(NotRestartableException.class, () -> shim.reconfigure(child, new ComponentConfig(Map.of())));
    assertEquals(1, children(shim).size());
  }

  @Test
  void eo_d35_the_stop_of_a_child_closes_its_object_and_leaves_its_parent() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    InstanceRef parent = start(shim, "p");
    HandleApi parentObject = (HandleApi) shim.resolve(parent);
    HandleApi child = parentObject.withModel("m");
    shim.stop(children(shim).get(0));
    assertEquals(List.of("close child-m"), EVENTS);
    assertTrue(children(shim).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("p", parentObject.name());
    assertEquals(1, shim.running().size());
    // stop of a child that is gone raises no error
    shim.stop(new InstanceRef("c-gone", new ComponentRef("p/withModel", "com.diamondq.tengri.test.HandleApi"), Map.of(), null));
  }

  @Test
  void eo_d35_the_stop_of_a_parent_stops_its_children_first() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    InstanceRef parent = start(shim, "p");
    HandleApi parentObject = (HandleApi) shim.resolve(parent);
    HandleApi first = parentObject.withModel("a");
    HandleApi second = parentObject.withModel("b");
    shim.stop(parent);
    assertEquals(List.of("close child-a", "close child-b", "close p"), EVENTS);
    assertTrue(shim.running().isEmpty());
    assertThrows(IllegalStateException.class, first::name);
    assertThrows(IllegalStateException.class, second::name);
    assertThrows(IllegalStateException.class, parentObject::name);
  }

  /** A factory that fails when the config has the setting {@code fail}. */
  private static Object failing(ComponentConfig config) {
    if (config.settings().containsKey("fail")) throw new IllegalStateException("no object");
    return new Node("p");
  }

  @Test
  void eo_d35_a_restart_stops_the_children_deepest_first_and_the_parent_makes_a_new_child() throws Exception {
    EmbeddedShim shim = shim(instance("p", EmbeddedShimChildrenTest::failing));
    InstanceRef parent = start(shim, "p");
    HandleApi parentObject = (HandleApi) shim.resolve(parent);
    HandleApi child = parentObject.withModel("a");
    HandleApi grandchild = child.withModel("b");
    assertEquals(2, children(shim).size());
    shim.restart(parent);
    // JH-D42 point 4: the old object closes first, and the children stop once the new object has answered
    assertEquals(List.of("close p", "close child-b", "close child-a"), EVENTS);
    assertTrue(children(shim).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, grandchild::name);
    // the parent stays, with its id, and makes a new child
    assertEquals(1, shim.running().size());
    HandleApi again = ((HandleApi) shim.resolve(parent)).withModel("a");
    assertEquals("child-a", again.name());
    assertEquals(1, children(shim).size());
  }

  @Test
  void eo_d35_a_reconfigure_stops_the_children() throws Exception {
    EmbeddedShim shim = shim(instance("p", EmbeddedShimChildrenTest::failing));
    InstanceRef parent = start(shim, "p");
    HandleApi child = ((HandleApi) shim.resolve(parent)).withModel("a");
    shim.reconfigure(parent, new ComponentConfig(Map.of("x", "y")));
    assertEquals(List.of("close child-a", "close p"), EVENTS);
    assertTrue(children(shim).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("child-b", ((HandleApi) shim.resolve(parent)).withModel("b").name());
  }

  @Test
  void eo_d35_a_failed_restart_or_reconfigure_leaves_the_children_running() throws Exception {
    EmbeddedShim shim = shim(instance("p", EmbeddedShimChildrenTest::failing));
    InstanceRef parent = start(shim, "p");
    HandleApi parentObject = (HandleApi) shim.resolve(parent);
    HandleApi child = parentObject.withModel("a");
    assertThrows(ComponentFailedException.class, () -> shim.reconfigure(parent, new ComponentConfig(Map.of("fail", "1"))));
    assertEquals(List.of(), EVENTS);
    assertEquals(1, children(shim).size());
    assertEquals("child-a", child.name());
    assertSame(parentObject, shim.resolve(parent));
    assertEquals("p", parentObject.name());
  }

  @Test
  void eo_d35_a_failed_capabilities_call_on_restart_leaves_the_children_running() throws Exception {
    boolean[] fail = new boolean[1];
    EmbeddedShim shim = shim(instance("p", c -> fail[0] ? new Node("p") {
      @Override
      public HandleApi.HandleApiCapabilities reported(HandleApi.HandleApiCapabilities described) {
        throw new IllegalStateException("no capabilities");
      }
    } : new Node("p")));
    InstanceRef parent = start(shim, "p");
    HandleApi child = ((HandleApi) shim.resolve(parent)).withModel("a");
    fail[0] = true;
    assertThrows(ComponentFailedException.class, () -> shim.restart(parent));
    // JH-D42 point 4: the old object was closed first, then the new one that failed to answer
    assertEquals(List.of("close p", "close p"), EVENTS);
    assertEquals(1, children(shim).size());
    assertEquals("child-a", child.name());
  }

  @Test
  void eo_d35_closing_the_shim_stops_the_children_first() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    ((HandleApi) shim.resolve(start(shim, "p"))).withModel("a");
    shim.close();
    assertEquals(List.of("close child-a", "close p"), EVENTS);
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d26_a_component_that_returns_itself_makes_no_child() throws Exception {
    EmbeddedShim shim = shim(instance("p", c -> new Node("p")));
    HandleApi object = (HandleApi) shim.resolve(start(shim, "p"));
    assertSame(object, object.withModel("self"));
    assertTrue(children(shim).isEmpty());
    assertEquals(1, shim.running().size());
  }

  private Tengri tengri(EmbeddedComponent... components) {
    EVENTS.clear();
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mTemp.toString())));
    for (EmbeddedComponent p : components)
      builder.embeddedComponent(p);
    return builder.build();
  }

  @Test
  void eo_d26_an_instance_from_the_provider_is_returned_as_it_is() {
    Node producer = new Node("p");
    Tengri tengri = tengri(instance("p", c -> producer), instance("o", c -> new Node("o")));
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> other = finder.acquire("(componentId=o)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<HandleApi> parent = finder.acquire("(componentId=p)", StartPolicy.ALWAYS).orElseThrow();
    producer.other = other.instance();

    HandleApi returned = parent.instance().withModel("other");
    assertSame(other.instance(), returned);
    InstanceRef known = tengri.instanceOf(returned).orElseThrow();
    assertEquals(other.ref().instanceId(), known.instanceId());
    assertNull(known.parentInstanceId());
    // the producer stops, and the instance that it returned stays public and running
    finder.stop(parent);
    assertEquals(List.of("close p"), EVENTS);
    List<InstanceEntry<HandleApi>> found = finder.find("(componentId=o)");
    assertEquals(1, found.size());
    assertEquals("o", found.get(0).instance().name());
  }

  @Test
  void je_d4_a_child_that_stop_closes_is_not_listed_by_find() {
    Tengri tengri = tengri(instance("p", c -> new Node("p")));
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> parent = finder.acquire("(componentId=p)", StartPolicy.ALWAYS).orElseThrow();
    HandleApi child = parent.instance().withModel("m");
    assertEquals("child-m", child.name());
    InstanceEntry<HandleApi> instance = finder.instanceOf(child).orElseThrow();
    assertEquals(parent.ref().instanceId(), instance.ref().parentInstanceId());
    // find lists the parent only
    assertEquals(1, finder.find("(componentId=p)").size());
    assertEquals(1, finder.find(ALL).size());
    assertFalse(finder.find(ALL).get(0).ref().instanceId().equals(instance.ref().instanceId()));

    finder.stop(instance);
    assertEquals(List.of("close child-m"), EVENTS);
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("p", parent.instance().name());
    assertEquals(1, finder.find(ALL).size());
  }
}
