package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.DeclaredDependencyTest.Consumer;
import com.diamondq.tengri.DeclaredDependencyTest.DepShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** EO-D51: a failed start releases what it took, and reconfigure fills dependencies. */
class FailedStartTest {

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

  private static ConfigEntryDescription dependency(String filter) {
    return new ConfigEntryDescription("dep", "A provider", ConfigEntryKind.instance, false, false, null, GREETER, filter,
      null);
  }

  private static DepShim shim() {
    DepShim shim = new DepShim();
    shim.component("prov", GREETER, Map.of());
    shim.component("cons", "com.diamondq.tengri.test.Consumer", Map.of());
    shim.entriesOf.put("cons", List.of(dependency("(componentId=prov)")));
    return shim;
  }

  private static TengriImpl host(DepShim shim) {
    return (TengriImpl) TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  private static InstanceEntry<Consumer> consumer(Tengri tengri, ComponentConfig config) {
    return tengri.finder(Consumer.class).acquire("(componentId=cons)", StartPolicy.ALWAYS, config).orElseThrow();
  }

  private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
    for (Throwable each = error; each != null; each = each.getCause()) {
      if (type.isInstance(each)) {
        return true;
      }
    }
    return false;
  }

  @Test
  void eo_d51_an_instance_that_the_contract_check_refuses_is_stopped_and_not_running() {
    DepShim shim = shim();
    shim.wrong.add("prov");
    TengriImpl tengri = host(shim);
    TengriException e = assertThrows(TengriException.class,
      () -> tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS));
    assertTrue(e.getMessage().contains("JH-D55"), e.getMessage());
    assertTrue(shim.instances.isEmpty(), "the shim stopped it");
    assertTrue(shim.calls.contains("stop i1"));
    assertTrue(tengri.instanceById("fake:i1").isEmpty());
  }

  @Test
  void eo_d51_a_consumer_whose_start_fails_stops_the_provider_it_started() {
    DepShim shim = shim();
    shim.failing.add("cons");
    TengriImpl tengri = host(shim);
    TengriException e = assertThrows(TengriException.class, () -> consumer(tengri, new ComponentConfig(Map.of())));
    assertTrue(hasCause(e, ComponentFailedException.class));
    assertEquals(List.of("prov"), shim.order, "the provider started");
    assertTrue(shim.instances.isEmpty(), "and was stopped");
    assertTrue(tengri.finder(Greeter.class).find("(componentId=prov)").isEmpty());
  }

  @Test
  void eo_d51_a_start_that_fails_closes_the_handles_it_made() {
    DepShim shim = shim();
    shim.failing.add("cons");
    TengriImpl tengri = host(shim);
    shim.handleMaker = tengri::newHandle;
    assertThrows(TengriException.class, () -> consumer(tengri, new ComponentConfig(Map.of())));
    TengriHandleControl failed = shim.handlesMade.get(shim.handlesMade.size() - 1);
    assertThrows(IllegalStateException.class, () -> failed.handle().finder(Greeter.class));
  }

  @Test
  void eo_d51_an_instance_that_the_contract_check_refuses_closes_its_handle() {
    DepShim shim = shim();
    shim.wrong.add("prov");
    TengriImpl tengri = host(shim);
    shim.handleMaker = tengri::newHandle;
    assertThrows(TengriException.class, () -> tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS));
    assertThrows(IllegalStateException.class, () -> shim.handlesMade.get(0).handle().finder(Greeter.class));
  }

  @Test
  void eo_d51_a_provider_that_already_ran_stays_when_the_consumer_fails() {
    DepShim shim = shim();
    shim.failing.add("cons");
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> running =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    assertThrows(TengriException.class, () -> consumer(tengri, new ComponentConfig(Map.of())));
    assertEquals(1, shim.instances.size());
    assertEquals(1, tengri.finder(Greeter.class).find("(componentId=prov)").size());
    assertEquals("fake:i1", running.ref().instanceId());
  }

  @Test
  void eo_d51_reconfigure_fills_a_declared_dependency_that_the_new_config_leaves_out() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Consumer> cons = consumer(tengri, new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    tengri.finder(Greeter.class).stop(first);
    tengri.finder(Consumer.class).reconfigure(cons, new ComponentConfig(Map.of()));
    String filled = shim.lastReconfigure.settings().get("dep");
    assertEquals("fake:i3", filled, "a new provider started for the entry");
    assertEquals(List.of(filled), tengri.providersOf(cons.ref().instanceId()));
  }

  @Test
  void eo_d51_reconfigure_keeps_a_value_of_the_caller() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Consumer> cons = consumer(tengri, new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    shim.order.clear();
    tengri.finder(Consumer.class).reconfigure(cons, new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    assertEquals(first.ref().instanceId(), shim.lastReconfigure.settings().get("dep"));
    assertTrue(shim.order.isEmpty(), "no provider started");
  }

  @Test
  void eo_d51_reconfigure_with_a_missing_provider_is_config_invalid_and_keeps_the_instance() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Consumer> cons = consumer(tengri, new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    shim.entriesOf.put("cons", List.of(dependency("(componentId=nobody)")));
    TengriException e = assertThrows(TengriException.class,
      () -> tengri.finder(Consumer.class).reconfigure(cons, new ComponentConfig(Map.of())));
    assertEquals("dep", assertInstanceOf(ConfigInvalidException.class, e.getCause()).entry());
    assertNull(shim.lastReconfigure, "the shim was not called");
    assertEquals(1, tengri.finder(Consumer.class).find("(componentId=cons)").size());
    assertEquals(first.ref().instanceId(), shim.configOf.get("cons").settings().get("dep"), "the old config");
  }

  @Test
  void eo_d51_reconfigure_with_a_provider_that_fails_raises_its_failure_and_keeps_the_instance() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Consumer> cons = consumer(tengri, new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    tengri.finder(Greeter.class).stop(first);
    shim.failing.add("prov");
    TengriException e = assertThrows(TengriException.class,
      () -> tengri.finder(Consumer.class).reconfigure(cons, new ComponentConfig(Map.of())));
    assertTrue(hasCause(e, ComponentFailedException.class));
    assertNull(shim.lastReconfigure);
    assertEquals(1, tengri.finder(Consumer.class).find("(componentId=cons)").size());
  }

  @Test
  void eo_d51_a_reconfigure_that_fails_stops_the_providers_it_started() {
    DepShim shim = shim();
    TengriImpl tengri = host(shim);
    InstanceEntry<Greeter> first =
      tengri.finder(Greeter.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Consumer> cons = consumer(tengri, new ComponentConfig(Map.of("dep", first.ref().instanceId())));
    tengri.finder(Greeter.class).stop(first);
    shim.failReconfigure = true;
    assertThrows(IllegalStateException.class,
      () -> tengri.finder(Consumer.class).reconfigure(cons, new ComponentConfig(Map.of())));
    assertTrue(tengri.finder(Greeter.class).find("(componentId=prov)").isEmpty(), "the new provider stopped");
    assertEquals(1, tengri.finder(Consumer.class).find("(componentId=cons)").size());
  }
}
