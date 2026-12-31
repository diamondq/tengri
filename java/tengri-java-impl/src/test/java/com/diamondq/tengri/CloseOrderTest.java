package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** JH-D53: the host closes consumers before providers, and a failing close surfaces. */
class CloseOrderTest {

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

  /**
   * A shim whose instances of the components named in {@code withHandle} get a handle of the host when they start, and
   * whose stop records the order and, for such an instance, calls the provider that it acquired, as its close() would.
   */
  static class OrderShim extends FakeShim {
    final Set<String> withHandle = new HashSet<>();
    final Map<String, TengriHandleControl> controls = new HashMap<>();
    final Map<String, TengriHandle> handles = new HashMap<>();
    final List<String> stopped = new ArrayList<>();
    final Set<String> failingClose = new HashSet<>();
    /** The instances whose close() found its provider already stopped. */
    final List<String> brokenCloses = new ArrayList<>();
    final Map<String, String> providerOf = new HashMap<>();
    final Map<String, List<ConfigEntryDescription>> entriesOf = new HashMap<>();
    Tengri tengri;

    OrderShim() {
      super("i");
    }

    @Override
    public ComponentDescription describe(ComponentRef component) {
      return new ComponentDescription(component, entriesOf.getOrDefault(component.componentId(), List.of()),
        componentValues.getOrDefault(component.componentId(), Map.of()));
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) throws ComponentFailedException {
      InstanceRef made = super.start(component, config);
      if (withHandle.contains(component.componentId())) {
        TengriHandleControl control = tengri.newHandle();
        controls.put(made.instanceId(), control);
        handles.put(made.instanceId(), control.handle());
      }
      String dependency = config.settings() == null ? null : config.settings().get("dep");
      if (dependency != null) {
        providerOf.put(made.instanceId(), dependency.substring("fake:".length()));
      }
      return made;
    }

    @Override
    public void stop(InstanceRef instance) {
      String provider = providerOf.get(instance.instanceId());
      if (provider != null && stopped.contains(provider)) {
        brokenCloses.add(instance.instanceId());
      }
      stopped.add(instance.instanceId());
      super.stop(instance);
      TengriHandleControl control = controls.remove(instance.instanceId());
      if (control != null) {
        control.close();
      }
      if (failingClose.contains(instance.instanceId())) {
        throw new IllegalStateException(new ComponentFailedException(instance.instanceId(), "close() failed"));
      }
    }
  }

  private static OrderShim shim() {
    OrderShim shim = new OrderShim();
    shim.component("a", GREETER, Map.of());
    shim.component("b", GREETER, Map.of());
    shim.component("c", GREETER, Map.of());
    return shim;
  }

  private static TengriImpl host(OrderShim shim) {
    TengriImpl tengri = (TengriImpl) TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    shim.tengri = tengri;
    return tengri;
  }

  private static InstanceEntry<Greeter> start(Tengri tengri, String componentId) {
    return tengri.finder(Greeter.class).acquire("(componentId=" + componentId + ")", StartPolicy.ALWAYS).orElseThrow();
  }

  @Test
  void jh_d53_with_no_edges_the_reverse_of_the_start_stops_the_instances() {
    OrderShim shim = shim();
    TengriImpl tengri = host(shim);
    start(tengri, "a");
    start(tengri, "b");
    start(tengri, "c");
    tengri.close();
    assertEquals(List.of("i3", "i2", "i1"), shim.stopped);
  }

  @Test
  void jh_d53_a_provider_that_started_first_stops_after_the_consumer_that_acquired_it() {
    OrderShim shim = shim();
    shim.withHandle.add("b");
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> provider = start(tengri, "a");
    InstanceEntry<Greeter> consumer = start(tengri, "b");
    TengriHandle handle = shim.handles.get("i2");
    // the consumer asks for the provider that already runs: the edge is recorded all the same
    assertEquals(provider.ref().instanceId(),
      handle.finder(Greeter.class).acquire("(componentId=a)", StartPolicy.IF_NONE).orElseThrow().ref().instanceId());
    // an unrelated instance started last, so that the plain reverse of the start would stop the provider before it
    start(tengri, "c");
    tengri.close();
    assertTrue(shim.stopped.indexOf("i2") < shim.stopped.indexOf("i1"), shim.stopped.toString());
    assertTrue(consumer.ref().instanceId().endsWith("i2"));
  }

  @Test
  void jh_d53_a_provider_that_started_late_stops_after_the_consumer_that_acquired_it() {
    OrderShim shim = shim();
    shim.withHandle.add("a");
    TengriImpl tengri = host(shim);
    start(tengri, "a");
    TengriHandle handle = shim.handles.get("i1");
    // the provider starts after the consumer, because the consumer asks for it later
    InstanceEntry<Greeter> provider =
      handle.finder(Greeter.class).acquire("(componentId=b)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals("fake:i2", provider.ref().instanceId());
    tengri.close();
    // the reverse of the start would have stopped the provider (i2) first
    assertEquals(List.of("i1", "i2"), shim.stopped);
  }

  @Test
  void jh_d53_a_provider_that_a_config_reference_names_stops_after_its_consumer() {
    OrderShim shim = shim();
    shim.entriesOf.put("b", List.of(new ConfigEntryDescription("dep", "A provider", ConfigEntryKind.instance, true, false,
      null, GREETER, "(componentId=c)", null)));
    TengriImpl tengri = host(shim);
    start(tengri, "b");
    // the provider c started before b (EO-D42), and a started last
    start(tengri, "a");
    tengri.close();
    assertEquals(3, shim.stopped.size());
    assertTrue(shim.stopped.indexOf("i2") < shim.stopped.indexOf("i1"), shim.stopped.toString());
    assertTrue(shim.brokenCloses.isEmpty(), "the consumer closed while its provider ran");
  }

  @Test
  void jh_d53_a_cycle_falls_back_to_the_reverse_of_the_start() {
    OrderShim shim = shim();
    shim.withHandle.add("a");
    shim.withHandle.add("b");
    TengriImpl tengri = host(shim);
    start(tengri, "a");
    start(tengri, "b");
    shim.handles.get("i1").finder(Greeter.class).acquire("(componentId=b)", StartPolicy.IF_NONE).orElseThrow();
    shim.handles.get("i2").finder(Greeter.class).acquire("(componentId=a)", StartPolicy.IF_NONE).orElseThrow();
    tengri.close();
    assertEquals(List.of("i2", "i1"), shim.stopped);
  }

  @Test
  void jh_d53_the_edges_of_a_stopped_instance_are_forgotten() {
    OrderShim shim = shim();
    shim.withHandle.add("a");
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first = start(tengri, "a");
    shim.handles.get("i1").finder(Greeter.class).acquire("(componentId=b)", StartPolicy.IF_NONE).orElseThrow();
    tengri.finder(Greeter.class).stop(first);
    tengri.close();
    assertEquals(List.of("i1", "i2"), shim.stopped);
  }

  @Test
  void jh_d53_a_failing_close_surfaces_from_stop_and_the_instance_is_gone() {
    OrderShim shim = shim();
    shim.failingClose.add("i1");
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first = start(tengri, "a");
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tengri.finder(Greeter.class).stop(first));
    assertInstanceOf(ComponentFailedException.class, e.getCause());
    assertTrue(tengri.finder(Greeter.class).find("(componentId=a)").isEmpty());
  }

  @Test
  void jh_d53_the_close_of_the_host_collects_a_failing_close_and_stops_the_others() {
    OrderShim shim = shim();
    shim.failingClose.add("i2");
    TengriImpl tengri = host(shim);
    start(tengri, "a");
    start(tengri, "b");
    start(tengri, "c");
    TengriException e = assertThrows(TengriException.class, tengri::close);
    assertInstanceOf(ComponentFailedException.class, e.getCause().getCause().getCause());
    assertEquals(List.of("i3", "i2", "i1"), shim.stopped);
  }
}
