package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.CloseOrderTest.OrderShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** EO-D44, JH-D66 and JH-D71: the restart of the typed finder, run with a fake shim. */
class RestartTest {

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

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

  /** What the shim records for a restart: the host id has the prefix of the shim, which the shim does not see. */
  private static String restarted(InstanceEntry<Greeter> entry) {
    return "restart " + entry.ref().instanceId().substring("fake:".length());
  }

  @Test
  void eo_d44_jh_d66_restart_reaches_the_shim_and_the_proxy_stays() {
    OrderShim shim = shim();
    TengriImpl tengri = host(shim);
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    InstanceEntry<Greeter> first = start(tengri, "a");
    finder.restart(first);
    assertEquals(restarted(first), shim.calls.get(shim.calls.size() - 1));
    assertSame(first.instance(), finder.find("(componentId=a)").get(0).instance(), "the proxy stays");
  }

  @Test
  void jh_d66_a_null_entry_or_an_entry_of_another_contract_is_an_invalid_call() {
    OrderShim shim = shim();
    TengriImpl tengri = host(shim);
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    InstanceEntry<Greeter> first = start(tengri, "a");
    InstanceRef otherRef =
      new InstanceRef(first.ref().instanceId(), new ComponentRef("a", "com.diamondq.tengri.test.Other"), Map.of());
    assertThrows(TengriInvalidCallException.class, () -> finder.restart(null));
    assertThrows(TengriInvalidCallException.class, () -> finder.restart(new InstanceEntry<>(otherRef, null)));
    assertTrue(shim.calls.stream().noneMatch(c -> c.startsWith("restart")), "the shim was not called");
  }

  @Test
  void jh_d66_a_handle_restarts_what_it_started_and_what_was_handed_over_only() {
    OrderShim shim = shim();
    shim.withHandle.add("a");
    shim.withHandle.add("c");
    TengriImpl tengri = host(shim);
    start(tengri, "a");
    TengriHandle handle = shim.handles.get("i1");
    InstanceEntry<Greeter> hostStarted = start(tengri, "c");
    ComponentFinder<Greeter> finder = handle.finder(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> finder.restart(hostStarted));
    InstanceEntry<Greeter> own = finder.acquire("(componentId=b)", StartPolicy.ALWAYS).orElseThrow();
    finder.restart(own);
    assertEquals(restarted(own), shim.calls.get(shim.calls.size() - 1));
    // another handle controls it only after it was handed over
    ComponentFinder<Greeter> otherFinder = shim.handles.get("i2").finder(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> otherFinder.restart(own));
    handle.handOver(own.instance());
    otherFinder.restart(own);
    assertEquals(restarted(own), shim.calls.get(shim.calls.size() - 1));
  }

  @Test
  void eo_d44_the_finder_of_the_host_restarts_any_instance() {
    OrderShim shim = shim();
    shim.withHandle.add("a");
    TengriImpl tengri = host(shim);
    start(tengri, "a");
    InstanceEntry<Greeter> made =
      shim.handles.get("i1").finder(Greeter.class).acquire("(componentId=b)", StartPolicy.ALWAYS).orElseThrow();
    tengri.finder(Greeter.class).restart(made);
    assertEquals(restarted(made), shim.calls.get(shim.calls.size() - 1));
  }

  @Test
  void jh_d66_a_failed_restart_is_a_tengri_exception_with_the_cause_and_removes_the_instance() {
    OrderShim shim = shim();
    TengriImpl tengri = host(shim);
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    InstanceEntry<Greeter> first = start(tengri, "a");
    shim.failRestart = true;
    TengriException e = assertThrows(TengriException.class, () -> finder.restart(first));
    assertInstanceOf(ComponentFailedException.class, e.getCause());
    assertTrue(finder.find("(componentId=a)").isEmpty(), "JH-D69: the instance is gone");
    // the instance is gone, so a second restart says so
    assertThrows(TengriException.class, () -> finder.restart(first));
    finder.stop(first);
  }

  @Test
  void jh_d71_a_restart_passes_no_config_and_acquires_and_starts_no_provider() {
    OrderShim shim = shim();
    shim.entriesOf.put("b", List.of(new ConfigEntryDescription("dep", "A provider", ConfigEntryKind.instance, true, false,
      null, GREETER, "(componentId=c)", null)));
    TengriImpl tengri = host(shim);
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    InstanceEntry<Greeter> consumer = start(tengri, "b");
    // the provider c started for b (EO-D42); it stops while b stays
    InstanceEntry<Greeter> provider = finder.find("(componentId=c)").get(0);
    finder.stop(provider);
    shim.calls.clear();
    finder.restart(consumer);
    assertEquals(List.of(restarted(consumer)), shim.calls,
      "only the restart reaches the shim: no describe, no start of a provider");
    assertTrue(finder.find("(componentId=c)").isEmpty(), "no provider was started");
  }
}
