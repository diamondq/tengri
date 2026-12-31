package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.configsource.ConfigSource;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.configsource.Requester;
import com.diamondq.tengri.configsource.RequesterKind;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;

/** EO-D19 and JH-D21: the host fills config from the ConfigSource stores, with fake stores. */
class ConfigurationLookupTest {

  /** A fake store: it answers from a map by entry name, and records what it was asked. */
  static class FakeStore implements ConfigSource {
    final Map<String, String> values = new LinkedHashMap<>();
    final List<Requester> requesters = new ArrayList<>();
    final List<List<String>> asked = new ArrayList<>();
    final List<List<ConfigEntryDescription>> askedEntries = new ArrayList<>();

    FakeStore with(String name, String value) {
      values.put(name, value);
      return this;
    }

    @Override
    public Map<String, String> lookup(Requester requester, List<ConfigEntryDescription> entries) {
      requesters.add(requester);
      askedEntries.add(entries);
      asked.add(entries.stream().map(ConfigEntryDescription::name).toList());
      Map<String, String> answer = new LinkedHashMap<>();
      // an unknown entry is absent, and an extra value that was not asked for is also in the answer, to be ignored
      for (ConfigEntryDescription entry : entries) {
        if (values.containsKey(entry.name())) {
          answer.put(entry.name(), values.get(entry.name()));
        }
      }
      answer.put("unasked", "extra");
      return answer;
    }
  }

  private static InstanceRef store(FakeShim shim, FakeStore store, Long priority) {
    Map<String, CapabilityValue> values =
      priority == null ? Map.of() : Map.of("priority", new CapabilityValue(null, priority, null, null));
    InstanceRef made = shim.running("store" + (shim.counter + 1), "com.diamondq.tengri.configsource.ConfigSource", values, "unused");
    shim.objects.put(made.instanceId(), store);
    return made;
  }

  private static ConfigEntryDescription entry(String name, boolean required,
    boolean secret, String defaultValue) {
    return new ConfigEntryDescription(name, name, ConfigEntryKind.text, required, secret,
      defaultValue, null, null, null);
  }

  private static FakeShim greeterShim() {
    FakeShim shim = new FakeShim("g");
    shim.component("p", "com.diamondq.tengri.test.Greeter", Map.of());
    return shim;
  }

  private static Tengri host(FakeShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  @Test
  void jh_d46_a_store_answers_lookup_for_the_entries_of_a_component_with_the_same_entry_objects() {
    FakeShim shim = greeterShim();
    ConfigEntryDescription declared = entry("name", true, false, null);
    shim.componentEntries.add(declared);
    FakeStore store = new FakeStore().with("name", "fromStore");
    store(shim, store, null);
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS, new ComponentConfig(Map.of()));
    // the store gets the very object the shim described, with no copy of it
    assertSame(declared, store.askedEntries.get(0).get(0));
    assertEquals(Map.of("name", "fromStore"), shim.lastStartConfig.settings());
  }

  @Test
  void jh_d46_a_store_answers_lookup_for_the_entries_of_a_shim_with_the_same_entry_objects() {
    FakeShim stores = new FakeShim("s");
    FakeStore store = new FakeStore().with("folder", "fromStore");
    store(stores, store, null);
    FakeShim later = new FakeShim("l");
    ConfigEntryDescription declared = entry("folder", true, false, null);
    later.shimEntries.add(declared);
    TengriImpl.builder().shimForTest("stores", stores, new ShimConfig(Map.of()))
      .shimForTest("later", later, new ShimConfig(Map.of())).build();
    assertSame(declared, store.askedEntries.get(0).get(0));
    assertEquals(Map.of("folder", "fromStore"), later.shimConfig.settings());
  }

  @Test
  void eo_d19_a_value_comes_from_a_store_for_a_component_started_with_an_empty_config() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    FakeStore store = new FakeStore().with("name", "fromStore");
    store(shim, store, null);
    var found = host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS, new ComponentConfig(Map.of()));
    assertTrue(found.isPresent());
    assertEquals(Map.of("name", "fromStore"), shim.lastStartConfig.settings());
    assertEquals(new Requester(RequesterKind.component, "p"), store.requesters.get(0));
    assertEquals(List.of("name"), store.asked.get(0));
  }

  @Test
  void eo_d19_a_value_of_the_caller_wins_and_is_not_asked_for() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    shim.componentEntries.add(entry("other", false, false, null));
    FakeStore store = new FakeStore().with("name", "fromStore").with("other", "o");
    store(shim, store, null);
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS, new ComponentConfig(Map.of("name", "mine")));
    assertEquals(Map.of("name", "mine", "other", "o"), shim.lastStartConfig.settings());
    assertEquals(List.of("other"), store.asked.get(0));
  }

  @Test
  void eo_d19_a_store_is_not_asked_when_the_caller_gave_every_entry_and_the_config_is_passed_as_given() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    FakeStore store = new FakeStore().with("name", "fromStore");
    store(shim, store, null);
    ComponentConfig given = new ComponentConfig(Map.of("name", "mine"));
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS, given);
    assertTrue(store.asked.isEmpty());
    assertSame(given, shim.lastStartConfig);
  }

  @Test
  void eo_d19_a_store_beats_the_default_and_the_default_is_used_last() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("a", true, false, "defA"));
    shim.componentEntries.add(entry("b", true, false, "defB"));
    store(shim, new FakeStore().with("a", "storeA"), null);
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    // a comes from the store; b has no value from a store, so it has none in the config and the shim uses its default
    assertEquals(Map.of("a", "storeA"), shim.lastStartConfig.settings());
  }

  @Test
  void eo_d19_two_stores_merge_by_priority_and_then_by_order_found() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("a", false, false, null));
    shim.componentEntries.add(entry("b", false, false, null));
    shim.componentEntries.add(entry("c", false, false, null));
    store(shim, new FakeStore().with("a", "low-a").with("b", "low-b"), 1L);
    store(shim, new FakeStore().with("a", "high-a").with("c", "high-c"), 5L);
    store(shim, new FakeStore().with("b", "first-none-b"), null);
    store(shim, new FakeStore().with("b", "second-none-b").with("z", "ignored"), null);
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    // priority 5 first, then 1, then the two with no value (priority 0) in the order found
    assertEquals(Map.of("a", "high-a", "b", "low-b", "c", "high-c"), shim.lastStartConfig.settings());
  }

  @Test
  void eo_d19_equal_priority_keeps_the_order_found() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("b", false, false, null));
    store(shim, new FakeStore().with("b", "first"), 2L);
    store(shim, new FakeStore().with("b", "second"), 2L);
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    assertEquals(Map.of("b", "first"), shim.lastStartConfig.settings());
  }

  @Test
  void eo_d19_a_required_entry_that_no_store_has_is_still_config_invalid() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    store(shim, new FakeStore(), null);
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    TengriException e = assertThrows(TengriException.class, () -> finder.acquire(null, StartPolicy.ALWAYS));
    assertEquals("name", ((ConfigInvalidException) e.getCause()).entry());
    assertFalse(shim.calls.contains("start"));
  }

  @Test
  void eo_d19_with_no_instance_the_host_behaves_as_before() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, "dflt"));
    ComponentConfig given = new ComponentConfig(Map.of());
    host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS, given);
    assertSame(given, shim.lastStartConfig);
  }

  @Test
  void jh_d21_the_option_off_does_not_query_a_store() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    FakeStore store = new FakeStore().with("name", "fromStore");
    store(shim, store, null);
    Tengri tengri = TengriImpl.builder().configurationLookup(false)
      .shimForTest("fake", shim, new ShimConfig(Map.of())).build();
    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    assertThrows(TengriException.class, () -> finder.acquire(null, StartPolicy.ALWAYS));
    assertTrue(store.asked.isEmpty());
  }

  @Test
  void jh_d21_the_lookup_is_on_by_default_and_a_store_is_asked_each_time_with_no_cache() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    FakeStore store = new FakeStore().with("name", "one");
    store(shim, store, null);
    ComponentFinder<Greeter> finder = host(shim).finder(Greeter.class);
    finder.acquire(null, StartPolicy.ALWAYS);
    store.with("name", "two");
    finder.acquire(null, StartPolicy.ALWAYS);
    assertEquals(2, store.asked.size());
    assertEquals(Map.of("name", "two"), shim.lastStartConfig.settings());
  }

  @Test
  void jh_d21_reconfigure_fills_the_entries_the_caller_left_out() {
    FakeShim shim = greeterShim();
    shim.componentEntries.add(entry("name", true, false, null));
    store(shim, new FakeStore().with("name", "fromStore"), null);
    InstanceRef made = shim.running("p", "com.diamondq.tengri.test.Greeter", Map.of(), "hi");
    Tengri tengri = host(shim);
    InstanceEntry<Greeter> hosted = tengri.finder(Greeter.class).find(null).get(0);
    tengri.finder(Greeter.class).reconfigure(hosted, new ComponentConfig(Map.of()));
    assertEquals(Map.of("name", "fromStore"), shim.lastReconfigure.settings());
    assertTrue(shim.calls.contains("reconfigure " + made.instanceId()));
  }

  @Test
  void jh_d21_configShim_is_filled_from_a_store_of_an_earlier_shim() {
    FakeShim stores = new FakeShim("s");
    FakeStore store = new FakeStore().with("folder", "fromStore");
    store(stores, store, null);
    FakeShim later = new FakeShim("l");
    later.shimEntries.add(entry("folder", true, false, null));
    TengriImpl.builder().shimForTest("stores", stores, new ShimConfig(Map.of()))
      .shimForTest("later", later, new ShimConfig(Map.of())).build();
    assertEquals(Map.of("folder", "fromStore"), later.shimConfig.settings());
    assertEquals(new Requester(RequesterKind.shim, "later"), store.requesters.get(0));
  }

  @Test
  void jh_d21_a_shim_is_not_asked_for_its_instances_before_it_is_configured() {
    FakeShim only = new FakeShim("o");
    only.shimEntries.add(entry("folder", true, false, "dflt"));
    TengriImpl.builder().shimForTest("only", only, new ShimConfig(Map.of())).build();
    assertTrue(only.calls.indexOf("running") < 0 || only.calls.indexOf("running") > only.calls.indexOf("configShim"));
  }

  @Test
  void eo_d19_the_config_of_a_configuration_component_is_never_looked_up() {
    FakeShim shim = new FakeShim("c");
    shim.component("cfgcomponent", "com.diamondq.tengri.configsource.ConfigSource", Map.of());
    shim.componentEntries.add(entry("path", true, false, null));
    FakeStore other = new FakeStore().with("path", "fromStore");
    store(shim, other, null);
    Tengri tengri = host(shim);
    ComponentFinder<ConfigSource> finder = tengri.finder(ConfigSource.class);
    TengriException e =
      assertThrows(TengriException.class, () -> finder.acquire(null, StartPolicy.ALWAYS, new ComponentConfig(Map.of())));
    assertEquals("path", ((ConfigInvalidException) e.getCause()).entry());
    assertTrue(other.asked.isEmpty());
  }

  @Test
  void eo_d19_a_secret_value_does_not_reach_a_log() {
    List<String> logged = new ArrayList<>();
    Handler handler = new Handler() {
      @Override
      public void publish(LogRecord record) {
        logged.add(record.getLoggerName() + " " + record.getMessage() + " " + java.util.Arrays.toString(record.getParameters())
          + " " + record.getThrown());
      }

      @Override
      public void flush() {
      }

      @Override
      public void close() {
      }
    };
    java.util.logging.Logger logger = java.util.logging.Logger.getLogger(Tengri.class.getName());
    Level old = logger.getLevel();
    logger.setLevel(Level.ALL);
    logger.addHandler(handler);
    try {
      FakeShim shim = greeterShim();
      shim.componentEntries.add(entry("password", true, true, null));
      store(shim, new FakeStore().with("password", "s3cret-value"), null);
      host(shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
      assertEquals(Map.of("password", "s3cret-value"), shim.lastStartConfig.settings());
      // a lookup that fails to complete names the entry, not the value
      FakeShim failing = greeterShim();
      failing.componentEntries.add(entry("password", true, true, null));
      store(failing, new FakeStore(), null);
      ComponentFinder<Greeter> finder = host(failing).finder(Greeter.class);
      TengriException e = assertThrows(TengriException.class, () -> finder.acquire(null, StartPolicy.ALWAYS));
      assertFalse(String.valueOf(e.getMessage()).contains("s3cret"));
    }
    finally {
      logger.removeHandler(handler);
      logger.setLevel(old);
    }
    assertFalse(logged.isEmpty(), "the lookup logs which entries were filled");
    assertTrue(logged.stream().anyMatch(line -> line.contains("password")));
    assertTrue(logged.stream().noneMatch(line -> line.contains("s3cret-value")), logged.toString());
  }
}
