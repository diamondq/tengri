package com.diamondq.tengri.shim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * EO-D10, EO-D12, EO-D14 and EO-D15: the Java plugin shim interface, run by a fake shim and fake plugins.
 */
class PluginShimTest {

  /** A fake shim that runs fake plugins in memory. */
  static final class FakeShim implements PluginShim {
    /** The plugins that exist now, by plugin id. */
    final Map<String, PluginRef> plugins = new LinkedHashMap<>();
    /** The snapshots of the plugin ids that an earlier discover returned, by seed. */
    final Map<String, Set<String>> snapshots = new HashMap<>();
    /** The instances that run, by instance id. */
    final Map<String, PluginInstance> instances = new LinkedHashMap<>();
    /** The config of each instance, by instance id. */
    final Map<String, PluginConfig> configs = new HashMap<>();
    final List<String> calls = new ArrayList<>();
    final Set<String> locked;
    boolean configured;
    int counter;
    int shimStarts;
    int shimStops;

    FakeShim(Set<String> locked) {
      this.locked = locked;
    }

    private void configured() {
      if (!configured)
        throw new ShimNotConfiguredException();
    }

    private void known(PluginRef plugin) throws PluginNotFoundException {
      if (!plugins.containsKey(plugin.pluginId()))
        throw new PluginNotFoundException(plugin.pluginId());
      if (locked.contains(plugin.pluginId()))
        throw new AuthenticationFailedException(plugin.pluginId());
    }

    private PluginInstance instance(PluginInstance instance) throws PluginInstanceNotFoundException {
      PluginInstance found = instances.get(instance.instanceId());
      if (found == null)
        throw new PluginInstanceNotFoundException(instance.instanceId());
      if (locked.contains(found.plugin().pluginId()))
        throw new AuthenticationFailedException(found.plugin().pluginId());
      return found;
    }

    private static final ConfigEntryDescription NAME =
      new ConfigEntryDescription("name", "The name to greet", ConfigEntryKind.text, true, false, null);
    private static final ConfigEntryDescription COUNT =
      new ConfigEntryDescription("count", "How many times", ConfigEntryKind.number, false, false, "1");

    /** The values of an instance: those of the descriptor, with the tier adjusted from the config (EO-D17). */
    private static Map<String, CapabilityValue> values(PluginConfig config) {
      return Map.of("kind", new CapabilityValue(null, null, "greeter", null), "tier",
        new CapabilityValue(null, null, config.settings().getOrDefault("tier", "standard"), null));
    }

    private static void check(PluginConfig config) throws ConfigInvalidException {
      String name = config.settings().get("name");
      if (name == null || name.isEmpty())
        throw new ConfigInvalidException("name", "required");
      String count = config.settings().get("count");
      if (count != null) {
        try {
          Integer.parseInt(count);
        } catch (NumberFormatException e) {
          throw new ConfigInvalidException("count", "not a whole number");
        }
      }
    }

    @Override
    public PluginShimConfigDescription describeShim() {
      return new PluginShimConfigDescription(
        List.of(new ConfigEntryDescription("root", "The folder to scan", ConfigEntryKind.text, true, false, null)));
    }

    @Override
    public void configShim(PluginShimConfig config) throws ConfigInvalidException {
      if (!config.settings().containsKey("root"))
        throw new ConfigInvalidException("root", "required");
      configured = true;
    }

    @Override
    public DiscoverResult discover(String seed) {
      configured();
      Set<String> now = new LinkedHashSet<>(plugins.keySet());
      String next = "s" + (++counter);
      snapshots.put(next, now);
      Set<String> before = seed == null ? null : snapshots.get(seed);
      if (before == null)
        return new DiscoverResult(next, new ArrayList<>(plugins.values()), List.of(), true);
      List<PluginRef> added = new ArrayList<>();
      for (String id : now)
        if (!before.contains(id))
          added.add(plugins.get(id));
      List<PluginRef> removed = new ArrayList<>();
      for (String id : before)
        if (!now.contains(id))
          removed.add(new PluginRef(id, "fake.Greeter"));
      return new DiscoverResult(next, added, removed, false);
    }

    @Override
    public PluginDescription describe(PluginRef plugin) throws PluginNotFoundException {
      configured();
      known(plugin);
      return new PluginDescription(plugin, List.of(NAME, COUNT),
        Map.of("kind", new CapabilityValue(null, null, "greeter", null)));
    }

    @Override
    public PluginInstance start(PluginRef plugin, PluginConfig config)
      throws PluginNotFoundException, PluginFailedException, ConfigInvalidException {
      configured();
      known(plugin);
      check(config);
      if (instances.isEmpty())
        shimStarts++;
      PluginInstance made = new PluginInstance("i" + (++counter), plugin, values(config), null);
      instances.put(made.instanceId(), made);
      configs.put(made.instanceId(), config);
      calls.add("start");
      return made;
    }

    @Override
    public void stop(PluginInstance instance) throws PluginFailedException {
      configured();
      if (!instances.containsKey(instance.instanceId()))
        return;
      instances.remove(instance.instanceId());
      configs.remove(instance.instanceId());
      calls.add("stop");
      if (instances.isEmpty())
        shimStops++;
    }

    @Override
    public void restart(PluginInstance instance) throws PluginInstanceNotFoundException, PluginFailedException {
      configured();
      instance(instance);
      calls.add("restart");
    }

    @Override
    public void reconfigure(PluginInstance instance, PluginConfig config)
      throws PluginInstanceNotFoundException, PluginFailedException, ConfigInvalidException {
      configured();
      instance(instance);
      check(config);
      configs.put(instance.instanceId(), config);
      instances.put(instance.instanceId(), new PluginInstance(instance.instanceId(), instance.plugin(), values(config), null));
      calls.add("reconfigure");
    }

    @Override
    public List<PluginInstance> running() {
      configured();
      return new ArrayList<>(instances.values());
    }
  }

  private static final String IFACE = "fake.Greeter";

  private static PluginRef ref(String id) {
    return new PluginRef(id, IFACE);
  }

  private static PluginConfig config(String name) {
    return new PluginConfig(Map.of("name", name));
  }

  private static FakeShim configured(String... pluginIds) throws Exception {
    FakeShim shim = new FakeShim(Set.of("locked"));
    for (String id : pluginIds)
      shim.plugins.put(id, ref(id));
    shim.configShim(new PluginShimConfig(Map.of("root", "/plugins")));
    return shim;
  }

  @Test
  void eo_d10_noLeasingAndTheOperationsOfTheShim() {
    Set<String> names = new java.util.TreeSet<>();
    for (java.lang.reflect.Method method : PluginShim.class.getDeclaredMethods())
      names.add(method.getName());
    assertEquals(
      Set.of("describeShim", "configShim", "discover", "describe", "start", "stop", "restart", "reconfigure", "running"),
      names);
  }

  @Test
  void eo_d10_stopAndRestartRunOnTheInstance() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance instance = shim.start(ref("p1"), config("a"));
    shim.restart(instance);
    shim.stop(instance);
    assertEquals(List.of("start", "restart", "stop"), shim.calls);
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d12_authenticationFailureIsRaisedAsAnError() throws Exception {
    FakeShim shim = configured("locked");
    AuthenticationFailedException error =
      assertThrows(AuthenticationFailedException.class, () -> shim.start(ref("locked"), config("a")));
    assertEquals("locked", error.pluginId());
    assertInstanceOf(RuntimeException.class, error);
    assertThrows(AuthenticationFailedException.class, () -> shim.describe(ref("locked")));
  }

  @Test
  void eo_d12_authenticationFailureOnAnInstance() throws Exception {
    FakeShim shim = configured("locked");
    PluginInstance instance = new PluginInstance("i9", ref("locked"), Map.of(), null);
    shim.instances.put("i9", instance);
    assertThrows(AuthenticationFailedException.class, () -> shim.restart(instance));
    assertThrows(AuthenticationFailedException.class, () -> shim.reconfigure(instance, config("a")));
  }

  @Test
  void eo_d14_aPluginRefHasAPluginIdAndAnInterfaceId() {
    PluginRef plugin = ref("p1");
    assertEquals("p1", plugin.pluginId());
    assertEquals(IFACE, plugin.interfaceId());
  }

  @Test
  void eo_d14_startingTwiceGivesTwoInstancesThatRunTogether() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance first = shim.start(ref("p1"), config("a"));
    PluginInstance second = shim.start(ref("p1"), config("b"));
    assertNotEquals(first.instanceId(), second.instanceId());
    assertEquals(first.plugin(), second.plugin());
    assertEquals(List.of(first, second), shim.running());
  }

  @Test
  void eo_d14_stopRestartAndReconfigureTakeAnInstance() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance first = shim.start(ref("p1"), config("a"));
    PluginInstance second = shim.start(ref("p1"), config("b"));
    shim.reconfigure(first, config("c"));
    assertEquals("c", shim.configs.get(first.instanceId()).settings().get("name"));
    assertEquals("b", shim.configs.get(second.instanceId()).settings().get("name"));
    shim.restart(first);
    assertEquals(List.of(first, second), shim.running());
    assertEquals("c", shim.configs.get(first.instanceId()).settings().get("name"));
    shim.stop(first);
    assertEquals(List.of(second), shim.running());
  }

  @Test
  void eo_d14_stopOfAGoneInstanceRaisesNoError() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance instance = shim.start(ref("p1"), config("a"));
    shim.stop(instance);
    shim.stop(instance);
    shim.stop(new PluginInstance("never", ref("p1"), Map.of(), null));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d14_restartOrReconfigureOfAGoneInstanceIsNotFound() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance gone = new PluginInstance("gone", ref("p1"), Map.of(), null);
    PluginInstanceNotFoundException error = assertThrows(PluginInstanceNotFoundException.class, () -> shim.restart(gone));
    assertEquals("gone", error.instanceId());
    assertThrows(PluginInstanceNotFoundException.class, () -> shim.reconfigure(gone, config("a")));
  }

  @Test
  void eo_d14_aFailedReconfigureKeepsTheOldConfig() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance instance = shim.start(ref("p1"), config("a"));
    assertThrows(ConfigInvalidException.class,
      () -> shim.reconfigure(instance, new PluginConfig(Map.of("name", "x", "count", "many"))));
    assertEquals("a", shim.configs.get(instance.instanceId()).settings().get("name"));
  }

  @Test
  void eo_d14_runningIncludesInstancesTheShimStartedItself() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance own = new PluginInstance("own", ref("p1"), Map.of(), null);
    shim.instances.put("own", own);
    PluginInstance made = shim.start(ref("p1"), config("a"));
    assertEquals(List.of(own, made), shim.running());
  }

  @Test
  void eo_d14_theShimStartsOnItsFirstInstanceAndStopsOnItsLast() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance first = shim.start(ref("p1"), config("a"));
    PluginInstance second = shim.start(ref("p1"), config("b"));
    assertEquals(1, shim.shimStarts);
    shim.stop(first);
    assertEquals(0, shim.shimStops);
    shim.stop(second);
    assertEquals(1, shim.shimStops);
  }

  @Test
  void eo_d14_noReadinessOperationAndNoHandOver() {
    for (java.lang.reflect.Method method : PluginShim.class.getDeclaredMethods()) {
      assertNotEquals("isReady", method.getName());
      assertNotEquals("handOver", method.getName());
    }
  }

  private static PluginConfig tiered(String name, String tier) {
    return new PluginConfig(Map.of("name", name, "tier", tier));
  }

  private static CapabilityValue text(String value) {
    return new CapabilityValue(null, null, value, null);
  }

  @Test
  void eo_d17_twoInstancesOfOnePluginReportDifferentValues() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance gold = shim.start(ref("p1"), tiered("a", "gold"));
    PluginInstance plain = shim.start(ref("p1"), config("b"));
    assertEquals(text("gold"), gold.capabilities().get("tier"));
    assertEquals(text("standard"), plain.capabilities().get("tier"));
    assertEquals(text("greeter"), gold.capabilities().get("kind"));
    List<PluginInstance> running = shim.running();
    assertEquals(List.of(gold, plain), running);
    assertEquals(text("gold"), running.get(0).capabilities().get("tier"));
    assertEquals(text("standard"), running.get(1).capabilities().get("tier"));
  }

  @Test
  void eo_d17_theValuesOfThePluginStayThoseOfItsDescriptor() throws Exception {
    FakeShim shim = configured("p1");
    shim.start(ref("p1"), tiered("a", "gold"));
    assertEquals(Map.of("kind", text("greeter")), shim.describe(ref("p1")).capabilities());
  }

  @Test
  void eo_d17_anInstanceKeepsItsValuesAcrossRestart() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance gold = shim.start(ref("p1"), tiered("a", "gold"));
    shim.restart(gold);
    assertEquals(gold, shim.running().get(0));
    assertEquals(text("gold"), shim.running().get(0).capabilities().get("tier"));
  }

  @Test
  void eo_d17_afterReconfigureRunningGivesTheCurrentValues() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance gold = shim.start(ref("p1"), tiered("a", "gold"));
    shim.reconfigure(gold, tiered("a", "silver"));
    assertEquals(text("silver"), shim.running().get(0).capabilities().get("tier"));
  }

  @Test
  void eo_d17_anOperationIgnoresTheValuesThatACallerPasses() throws Exception {
    FakeShim shim = configured("p1");
    PluginInstance gold = shim.start(ref("p1"), tiered("a", "gold"));
    PluginInstance forged = new PluginInstance(gold.instanceId(), gold.plugin(), Map.of("tier", text("fake")), null);
    shim.restart(forged);
    shim.stop(forged);
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d15_everyOperationButTheTwoRaisesShimNotConfigured() {
    FakeShim shim = new FakeShim(Set.of());
    shim.plugins.put("p1", ref("p1"));
    PluginInstance instance = new PluginInstance("i", ref("p1"), Map.of(), null);
    assertEquals(1, shim.describeShim().entries().size());
    assertThrows(ShimNotConfiguredException.class, () -> shim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> shim.describe(ref("p1")));
    assertThrows(ShimNotConfiguredException.class, () -> shim.start(ref("p1"), config("a")));
    assertThrows(ShimNotConfiguredException.class, () -> shim.stop(instance));
    assertThrows(ShimNotConfiguredException.class, () -> shim.restart(instance));
    assertThrows(ShimNotConfiguredException.class, () -> shim.reconfigure(instance, config("a")));
    assertThrows(ShimNotConfiguredException.class, shim::running);
  }

  @Test
  void eo_d15_configShimRefusesABadConfigAndLaterCallsReplaceIt() throws Exception {
    FakeShim shim = new FakeShim(Set.of());
    ConfigInvalidException error =
      assertThrows(ConfigInvalidException.class, () -> shim.configShim(new PluginShimConfig(Map.of())));
    assertEquals("root", error.entry());
    assertThrows(ShimNotConfiguredException.class, shim::running);
    shim.configShim(new PluginShimConfig(Map.of("root", "/a")));
    shim.configShim(new PluginShimConfig(Map.of("root", "/b")));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d15_discoverWithNoSeedIsFull() throws Exception {
    FakeShim shim = configured("p1", "p2");
    DiscoverResult result = shim.discover(null);
    assertTrue(result.full());
    assertEquals(List.of(ref("p1"), ref("p2")), result.plugins());
    assertTrue(result.removed().isEmpty());
    assertFalse(result.seed().isEmpty());
  }

  @Test
  void eo_d15_discoverWithASeedReturnsOnlyTheChanges() throws Exception {
    FakeShim shim = configured("p1", "p2");
    DiscoverResult first = shim.discover(null);
    shim.plugins.put("p3", ref("p3"));
    shim.plugins.remove("p1");
    DiscoverResult second = shim.discover(first.seed());
    assertFalse(second.full());
    assertEquals(List.of(ref("p3")), second.plugins());
    assertEquals(List.of(ref("p1")), second.removed());
    DiscoverResult third = shim.discover(second.seed());
    assertFalse(third.full());
    assertTrue(third.plugins().isEmpty());
    assertTrue(third.removed().isEmpty());
  }

  @Test
  void eo_d15_aStaleOrUnknownSeedGivesAFullResult() throws Exception {
    FakeShim shim = configured("p1", "p2");
    DiscoverResult first = shim.discover(null);
    shim.snapshots.clear();
    DiscoverResult stale = shim.discover(first.seed());
    assertTrue(stale.full());
    assertEquals(2, stale.plugins().size());
    assertTrue(shim.discover("no-such-seed").full());
  }

  @Test
  void eo_d15_describeGivesTheEntriesAndTheCapabilityValues() throws Exception {
    FakeShim shim = configured("p1");
    PluginDescription description = shim.describe(ref("p1"));
    assertEquals(ref("p1"), description.plugin());
    ConfigEntryDescription name = description.entries().get(0);
    assertEquals("name", name.name());
    assertEquals(ConfigEntryKind.text, name.kind());
    assertTrue(name.required());
    assertFalse(name.secret());
    assertNull(name.defaultValue());
    assertEquals("1", description.entries().get(1).defaultValue());
    CapabilityValue kind = description.capabilities().get("kind");
    assertEquals("greeter", kind.text());
    assertNull(kind.flag());
    assertNull(kind.number());
    assertNull(kind.texts());
    assertThrows(PluginNotFoundException.class, () -> shim.describe(ref("none")));
  }

  @Test
  void eo_d15_aBadValueRaisesConfigInvalidNamingTheEntry() throws Exception {
    FakeShim shim = configured("p1");
    ConfigInvalidException missing =
      assertThrows(ConfigInvalidException.class, () -> shim.start(ref("p1"), new PluginConfig(Map.of())));
    assertEquals("name", missing.entry());
    ConfigInvalidException bad = assertThrows(ConfigInvalidException.class,
      () -> shim.start(ref("p1"), new PluginConfig(Map.of("name", "x", "count", "many"))));
    assertEquals("count", bad.entry());
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void eo_d15_theShimInterfaceHasNoCapabilities() {
    assertThrows(ClassNotFoundException.class, () -> Class.forName("com.diamondq.tengri.shim.PluginShimCapabilities"));
  }

  @Test
  void eo_d15_aRunOfTwoInstancesThroughEveryOperation() throws Exception {
    FakeShim shim = new FakeShim(Set.of());
    shim.plugins.put("p1", ref("p1"));
    assertEquals("root", shim.describeShim().entries().get(0).name());
    shim.configShim(new PluginShimConfig(Map.of("root", "/plugins")));
    DiscoverResult found = shim.discover(null);
    PluginRef plugin = found.plugins().get(0);
    assertEquals(2, shim.describe(plugin).entries().size());
    PluginInstance a = shim.start(plugin, config("a"));
    PluginInstance b = shim.start(plugin, config("b"));
    assertEquals(List.of(a, b), shim.running());
    shim.reconfigure(a, config("c"));
    shim.restart(b);
    shim.stop(a);
    shim.stop(b);
    assertTrue(shim.running().isEmpty());
  }
}
