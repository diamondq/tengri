package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ComponentReturnHostTest.Medialy;
import com.diamondq.tengri.ComponentReturnHostTest.ProxyShim;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ConfigInvalidException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ES-D36: a config entry of kind instance names a running instance of its contract, and the host checks it (JH-D18).
 */
class InstanceReferenceConfigTest {

  private static final String MEDIALY = "com.diamondq.tengri.test.Medialy";

  private static ConfigEntryDescription entry(boolean required, String defaultValue, String contractId) {
    return new ConfigEntryDescription("source", "The instance to read", ConfigEntryKind.instance, required, false,
      defaultValue, contractId, null, null);
  }

  private static ConfigEntryDescription flagged(String name) {
    return new ConfigEntryDescription(name, name, ConfigEntryKind.flag, false, false, null, null, null, null);
  }

  private static ComponentConfig config(String value) {
    return new ComponentConfig(Map.of("source", value));
  }

  private static ConfigInvalidException invalid(Tengri tengri, ComponentConfig config) {
    TengriException e = assertThrows(TengriException.class,
      () -> tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS, config));
    return assertInstanceOf(ConfigInvalidException.class, e.getCause());
  }

  @Test
  void es_d36_the_kind_instance_and_the_contract_id_are_in_the_types_of_the_config_entry() {
    ConfigEntryDescription description = entry(true, null, MEDIALY);
    assertEquals(ConfigEntryKind.instance, description.kind());
    assertEquals(MEDIALY, description.contractId());
    assertEquals(ConfigEntryKind.instance, ConfigEntryKind.fromName("instance"));
    assertEquals(null, flagged("x").contractId());
  }

  @Test
  void es_d36_an_entry_that_names_a_running_instance_of_its_contract_is_accepted() throws Exception {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = ComponentReturnHostTest.host(shim);
    InstanceEntry<Medialy> first = ComponentReturnHostTest.start(tengri);
    shim.entries.add(entry(true, null, MEDIALY));
    shim.starts.clear();
    InstanceEntry<Medialy> second =
      tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS, config(first.ref().instanceId())).orElseThrow();
    // the config reaches the shim with the id as text, and the shim hands over the proxy (EO-D34 point 1)
    assertEquals("fake:i1", shim.starts.get(0).settings().get("source"));
    assertSame(first.instance(), tengri.instanceById(shim.starts.get(0).settings().get("source")).orElseThrow().instance());
    assertEquals("fake:i2", second.ref().instanceId());
  }

  @Test
  void es_d36_a_value_that_names_no_running_instance_is_config_invalid_and_names_the_entry() {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(true, null, MEDIALY));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    ConfigInvalidException e = invalid(tengri, config("fake:nope"));
    assertEquals("source", e.entry());
    assertTrue(e.reason().contains("fake:nope"), e.reason());
    assertTrue(shim.starts.isEmpty(), "the shim is not called");
    assertEquals("source", invalid(tengri, config("no colon")).entry());
    assertEquals("source", invalid(tengri, config("other:i1")).entry());
  }

  @Test
  void es_d36_a_value_that_names_an_instance_of_another_contract_is_config_invalid() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = ComponentReturnHostTest.host(shim);
    InstanceEntry<Medialy> running = ComponentReturnHostTest.start(tengri);
    shim.entries.add(entry(true, null, "com.diamondq.tengri.test.Greeter"));
    ConfigInvalidException e = invalid(tengri, config(running.ref().instanceId()));
    assertEquals("source", e.entry());
    assertTrue(e.reason().contains("com.diamondq.tengri.test.Greeter"), e.reason());
  }

  @Test
  void es_d36_an_entry_of_kind_instance_with_no_contract_id_is_config_invalid() {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(false, null, null));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    assertEquals("source", invalid(tengri, new ComponentConfig(Map.of())).entry());
  }

  @Test
  void es_d36_a_required_entry_with_no_value_is_still_config_invalid_and_an_optional_one_may_be_left_out() {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(true, null, MEDIALY));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    ConfigInvalidException e = invalid(tengri, new ComponentConfig(Map.of()));
    assertEquals("source", e.entry());
    shim.entries.clear();
    shim.entries.add(entry(false, null, MEDIALY));
    tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS, new ComponentConfig(Map.of())).orElseThrow();
  }

  @Test
  void es_d36_the_default_value_of_an_entry_is_checked_like_any_other_value() {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(false, "fake:gone", MEDIALY));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    assertEquals("source", invalid(tengri, new ComponentConfig(Map.of())).entry());
  }

  @Test
  void es_d36_a_reconfigure_checks_the_entry_too() {
    ProxyShim shim = new ProxyShim();
    Tengri tengri = ComponentReturnHostTest.host(shim);
    InstanceEntry<Medialy> running = ComponentReturnHostTest.start(tengri);
    shim.entries.add(entry(true, null, MEDIALY));
    TengriException e = assertThrows(TengriException.class,
      () -> tengri.finder(Medialy.class).reconfigure(running, config("fake:nope")));
    assertEquals("source", assertInstanceOf(ConfigInvalidException.class, e.getCause()).entry());
    tengri.finder(Medialy.class).reconfigure(running, config(running.ref().instanceId()));
    assertEquals(List.of("reconfigure i1"), shim.events);
  }

  @Test
  void es_d36_the_reference_is_not_counted_and_a_stopped_instance_raises_on_the_next_call() {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(false, null, MEDIALY));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    InstanceEntry<Medialy> target = ComponentReturnHostTest.start(tengri);
    tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS, config(target.ref().instanceId())).orElseThrow();
    // the proxy that the shim handed over (EO-D34 point 1)
    Medialy handedOver = (Medialy) tengri.instanceById(shim.starts.get(1).settings().get("source")).orElseThrow().instance();
    // the stop is allowed although another instance names it, and the config that names it stays as it is
    tengri.finder(Medialy.class).stop(target);
    assertEquals("fake:i1", shim.starts.get(1).settings().get("source"));
    assertThrows(IllegalStateException.class, handedOver::name);
    assertTrue(tengri.instanceById("fake:i1").isEmpty());
  }
}
