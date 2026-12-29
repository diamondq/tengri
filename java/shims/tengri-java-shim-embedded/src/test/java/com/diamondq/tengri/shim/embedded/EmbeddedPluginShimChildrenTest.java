package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriInstance;
import com.diamondq.tengri.TengriProvider;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The embedded shim wraps a plugin that returns plugins (EO-D25, EO-D26, JE-D4 points 1 and 2). */
class EmbeddedPluginShimChildrenTest {

  /** A filter that matches every instance. */
  private static final String ALL = "(!(zz=true))";

  @TempDir
  Path mTemp;

  /** What the test objects record, in order. */
  static final List<String> EVENTS = new ArrayList<>();

  /** A plugin object whose {@code withModel} returns a new object, itself, or an object that the test gives it. */
  static class Node
    implements HandleApi, AutoCloseable {

    final String name;

    /** What {@code withModel} returns for the model "other", set by the test. */
    Object other;

    /** The values that {@code capabilities} was asked with. */
    final List<HandleApi.HandleApiCapabilities> asked = new ArrayList<>();

    Node(String name) {
      this.name = name;
    }

    @Override
    public HandleApi.HandleApiCapabilities capabilities(HandleApi.HandleApiCapabilities described) {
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

  private static EmbeddedPlugin plugin(String id, Function<PluginConfig, Object> factory) {
    return EmbeddedPlugin.of(id, HandleApi.class, values(false, 1), null, false, true, factory);
  }

  private EmbeddedPluginShim shim(EmbeddedPlugin... plugins)
    throws Exception {
    EVENTS.clear();
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    for (EmbeddedPlugin p : plugins)
      shim.register(p);
    shim.configShim(new PluginShimConfig(Map.of()));
    return shim;
  }

  private static PluginInstance start(EmbeddedPluginShim shim, String id) throws Exception {
    return shim.start(new PluginRef(id, "HandleApi"), new PluginConfig(Map.of()));
  }

  private static List<PluginInstance> children(EmbeddedPluginShim shim) {
    return shim.running().stream().filter(i -> i.parentInstanceId() != null).toList();
  }

  @Test
  void je_d4_a_marked_interface_and_an_unmarked_one_both_get_the_stable_proxy() throws Exception {
    Node node = new Node("p");
    EmbeddedPluginShim shim = shim(plugin("p", c -> node));
    Object object = shim.resolve(start(shim, "p"));
    assertNotSame(node, object);
    assertTrue(Proxy.isProxyClass(object.getClass()));

    CapApi real = new EmbeddedPluginShimCapabilitiesTest.Silent();
    EmbeddedPluginShim plain = shim(EmbeddedPlugin.of("c", CapApi.class, new CapApi.CapApiCapabilities(false, 1)
      .toValues(), null, false, false, c -> real));
    Object plainObject = plain.resolve(plain.start(new PluginRef("c", "CapApi"), new PluginConfig(Map.of())));
    assertTrue(Proxy.isProxyClass(plainObject.getClass()));
    assertSame(real, TengriProxy.unwrap(plainObject));
  }

  @Test
  void eo_d25_a_returned_new_object_is_a_child_instance() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", c -> new Node("p")));
    PluginInstance parent = start(shim, "p");
    HandleApi child = ((HandleApi) shim.resolve(parent)).withModel("m");
    assertEquals("child-m", child.name());
    List<PluginInstance> children = children(shim);
    assertEquals(1, children.size());
    PluginInstance instance = children.get(0);
    assertEquals(parent.instanceId(), instance.parentInstanceId());
    assertEquals(new PluginRef("p/withModel", "HandleApi"), instance.plugin());
    assertNotEquals(parent.instanceId(), instance.instanceId());
    assertEquals(2, shim.running().size());
    assertSame(child, shim.resolve(instance));
  }

  @Test
  void eo_d25_a_child_starts_with_the_values_of_its_parent_and_its_own_answer_replaces_them() throws Exception {
    Node node = new Node("p");
    EmbeddedPluginShim shim = shim(plugin("p", c -> node));
    PluginInstance parent = start(shim, "p");
    assertEquals(values(false, 1), parent.capabilities());
    ((HandleApi) shim.resolve(parent)).withModel("m");
    // the child was asked with the values of its parent and answered limit + 100
    assertEquals(values(false, 101), children(shim).get(0).capabilities());
    assertEquals(List.of(new HandleApi.HandleApiCapabilities(false, 1)), node.asked);
  }

  @Test
  void eo_d25_a_child_cannot_be_restarted_or_reconfigured() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", c -> new Node("p")));
    ((HandleApi) shim.resolve(start(shim, "p"))).withModel("m");
    PluginInstance child = children(shim).get(0);
    assertThrows(NotRestartableException.class, () -> shim.restart(child));
    assertThrows(NotRestartableException.class, () -> shim.reconfigure(child, new PluginConfig(Map.of())));
    assertEquals(1, children(shim).size());
  }

  @Test
  void eo_d25_the_stop_of_a_child_closes_its_object_and_leaves_its_parent() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", c -> new Node("p")));
    PluginInstance parent = start(shim, "p");
    HandleApi parentObject = (HandleApi) shim.resolve(parent);
    HandleApi child = parentObject.withModel("m");
    shim.stop(children(shim).get(0));
    assertEquals(List.of("close child-m"), EVENTS);
    assertTrue(children(shim).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("p", parentObject.name());
    assertEquals(1, shim.running().size());
    // stop of a child that is gone raises no error
    shim.stop(new PluginInstance("c-gone", new PluginRef("p/withModel", "HandleApi"), Map.of(), null));
  }

  @Test
  void eo_d25_the_stop_of_a_parent_stops_its_children_first() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", c -> new Node("p")));
    PluginInstance parent = start(shim, "p");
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
  private static Object failing(PluginConfig config) {
    if (config.settings().containsKey("fail")) throw new IllegalStateException("no object");
    return new Node("p");
  }

  @Test
  void eo_d28_a_restart_stops_the_children_deepest_first_and_the_parent_makes_a_new_child() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", EmbeddedPluginShimChildrenTest::failing));
    PluginInstance parent = start(shim, "p");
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
  void eo_d28_a_reconfigure_stops_the_children() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", EmbeddedPluginShimChildrenTest::failing));
    PluginInstance parent = start(shim, "p");
    HandleApi child = ((HandleApi) shim.resolve(parent)).withModel("a");
    shim.reconfigure(parent, new PluginConfig(Map.of("x", "y")));
    assertEquals(List.of("close child-a", "close p"), EVENTS);
    assertTrue(children(shim).isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("child-b", ((HandleApi) shim.resolve(parent)).withModel("b").name());
  }

  @Test
  void eo_d28_a_failed_restart_or_reconfigure_leaves_the_children_running() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", EmbeddedPluginShimChildrenTest::failing));
    PluginInstance parent = start(shim, "p");
    HandleApi parentObject = (HandleApi) shim.resolve(parent);
    HandleApi child = parentObject.withModel("a");
    assertThrows(PluginFailedException.class, () -> shim.reconfigure(parent, new PluginConfig(Map.of("fail", "1"))));
    assertEquals(List.of(), EVENTS);
    assertEquals(1, children(shim).size());
    assertEquals("child-a", child.name());
    assertSame(parentObject, shim.resolve(parent));
    assertEquals("p", parentObject.name());
  }

  @Test
  void eo_d28_a_failed_capabilities_call_on_restart_leaves_the_children_running() throws Exception {
    boolean[] fail = new boolean[1];
    EmbeddedPluginShim shim = shim(plugin("p", c -> fail[0] ? new Node("p") {
      @Override
      public HandleApi.HandleApiCapabilities capabilities(HandleApi.HandleApiCapabilities described) {
        throw new IllegalStateException("no capabilities");
      }
    } : new Node("p")));
    PluginInstance parent = start(shim, "p");
    HandleApi child = ((HandleApi) shim.resolve(parent)).withModel("a");
    fail[0] = true;
    assertThrows(PluginFailedException.class, () -> shim.restart(parent));
    // JH-D42 point 4: the old object was closed first, then the new one that failed to answer
    assertEquals(List.of("close p", "close p"), EVENTS);
    assertEquals(1, children(shim).size());
    assertEquals("child-a", child.name());
  }

  @Test
  void eo_d25_closing_the_shim_stops_the_children_first() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", c -> new Node("p")));
    ((HandleApi) shim.resolve(start(shim, "p"))).withModel("a");
    shim.close();
    assertEquals(List.of("close child-a", "close p"), EVENTS);
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d26_a_plugin_that_returns_itself_makes_no_child() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("p", c -> new Node("p")));
    HandleApi object = (HandleApi) shim.resolve(start(shim, "p"));
    assertSame(object, object.withModel("self"));
    assertTrue(children(shim).isEmpty());
    assertEquals(1, shim.running().size());
  }

  private Tengri tengri(EmbeddedPlugin... plugins) {
    EVENTS.clear();
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new PluginShimConfig(Map.of("folder", mTemp.toString())));
    for (EmbeddedPlugin p : plugins)
      builder.embeddedPlugin(p);
    return builder.build();
  }

  @Test
  void eo_d26_an_instance_from_the_provider_is_returned_as_it_is() {
    Node producer = new Node("p");
    Tengri tengri = tengri(plugin("p", c -> producer), plugin("o", c -> new Node("o")));
    TengriProvider<HandleApi> provider = tengri.provider(HandleApi.class);
    TengriInstance<HandleApi> other = provider.get("(pluginId=o)", StartPolicy.ALWAYS).orElseThrow();
    TengriInstance<HandleApi> parent = provider.get("(pluginId=p)", StartPolicy.ALWAYS).orElseThrow();
    producer.other = other.plugin();

    HandleApi returned = parent.plugin().withModel("other");
    assertSame(other.plugin(), returned);
    PluginInstance known = tengri.instanceOf(returned).orElseThrow();
    assertEquals(other.instance().instanceId(), known.instanceId());
    assertNull(known.parentInstanceId());
    // the producer stops, and the instance that it returned stays public and running
    tengri.stop(parent.instance());
    assertEquals(List.of("close p"), EVENTS);
    List<TengriInstance<HandleApi>> found = provider.find("(pluginId=o)");
    assertEquals(1, found.size());
    assertEquals("o", found.get(0).plugin().name());
  }

  @Test
  void je_d4_a_child_that_stop_closes_is_not_listed_by_find() {
    Tengri tengri = tengri(plugin("p", c -> new Node("p")));
    TengriProvider<HandleApi> provider = tengri.provider(HandleApi.class);
    TengriInstance<HandleApi> parent = provider.get("(pluginId=p)", StartPolicy.ALWAYS).orElseThrow();
    HandleApi child = parent.plugin().withModel("m");
    assertEquals("child-m", child.name());
    PluginInstance instance = tengri.instanceOf(child).orElseThrow();
    assertEquals(parent.instance().instanceId(), instance.parentInstanceId());
    // find lists the parent only
    assertEquals(1, provider.find("(pluginId=p)").size());
    assertEquals(1, provider.find(ALL).size());
    assertFalse(provider.find(ALL).get(0).instance().instanceId().equals(instance.instanceId()));

    tengri.stop(instance);
    assertEquals(List.of("close child-m"), EVENTS);
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("p", parent.plugin().name());
    assertEquals(1, provider.find(ALL).size());
  }
}
