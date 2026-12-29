package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriProvider;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** The embedded shim checks the rules of the capabilities (ES-D25 point 3, ES-D26, EO-D30). */
class EmbeddedPluginShimRulesTest {

  @TempDir
  Path mTemp;

  /** An object that answers with the bounds in its config. */
  static final class Answering
    implements RuleApi {

    final PluginConfig config;

    Answering(PluginConfig config) {
      this.config = config;
    }

    @Override
    public RuleApiCapabilities capabilities(RuleApiCapabilities described) {
      Map<String, String> s = config.settings();
      return new RuleApiCapabilities(Long.parseLong(s.get("lo")), Long.parseLong(s.get("hi")), s.get("label"));
    }

    @Override
    public String ping() {
      return "pong";
    }
  }

  private static PluginConfig cfg(long lo, long hi, String label) {
    return label == null ? new PluginConfig(Map.of("lo", Long.toString(lo), "hi", Long.toString(hi))) : new PluginConfig(
      Map.of("lo", Long.toString(lo), "hi", Long.toString(hi), "label", label));
  }

  private static EmbeddedPlugin plugin(String id, Map<String, CapabilityValue> described) {
    Function<PluginConfig, Object> factory = Answering::new;
    return EmbeddedPlugin.of(id, RuleApi.class, described, null, false, false, factory);
  }

  private static EmbeddedPluginShim shim(EmbeddedPlugin... plugins)
    throws Exception {
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    for (EmbeddedPlugin p : plugins)
      shim.register(p);
    shim.configShim(new PluginShimConfig(Map.of()));
    return shim;
  }

  private static Map<String, CapabilityValue> values(long lo, long hi, String label) {
    return new RuleApi.RuleApiCapabilities(lo, hi, label).toValues();
  }

  private static final PluginRef REF = new PluginRef("a", "RuleApi");

  @Test
  void es_d25_a_descriptor_that_breaks_a_rule_is_not_offered() throws Exception {
    Map<String, CapabilityValue> broken = Map.of("low", new CapabilityValue(null, 5L, null, null), "high",
      new CapabilityValue(null, 1L, null, null));
    EmbeddedPluginShim shim = shim(plugin("a", broken), plugin("ok", values(1, 5, null)));
    assertEquals(1, shim.discover(null).plugins().size());
    assertEquals("ok", shim.discover(null).plugins().get(0).pluginId());
    assertThrows(PluginNotFoundException.class, () -> shim.describe(REF));
    assertThrows(PluginNotFoundException.class, () -> shim.start(REF, cfg(1, 2, null)));
  }

  @Test
  void es_d25_a_descriptor_that_keeps_the_rule_is_offered() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("a", values(1, 5, null)));
    assertEquals(values(1, 5, null), shim.describe(REF).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_start() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("a", values(1, 5, null)));
    assertThrows(PluginFailedException.class, () -> shim.start(REF, cfg(9, 2, null)));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_restart_and_reconfigure_and_keeps_the_old_values() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("a", values(1, 5, null)));
    PluginInstance started = shim.start(REF, cfg(2, 3, "x"));
    assertEquals(values(2, 3, "x"), started.capabilities());
    assertThrows(PluginFailedException.class, () -> shim.reconfigure(started, cfg(9, 2, "y")));
    assertEquals(values(2, 3, "x"), shim.running().get(0).capabilities());
    // the old config stands, so a restart asks again with it and works
    shim.restart(started);
    assertEquals(values(2, 3, "x"), shim.running().get(0).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_a_restart_and_keeps_the_old_values() throws Exception {
    boolean[] broken = {false};
    EmbeddedPlugin p = EmbeddedPlugin.of("a", RuleApi.class, values(1, 5, null), null, false, false, c -> new RuleApi() {

      @Override
      public RuleApiCapabilities capabilities(RuleApiCapabilities described) {
        return broken[0] ? new RuleApiCapabilities(9, 2, null) : new RuleApiCapabilities(2, 3, "x");
      }

      @Override
      public String ping() {
        return "pong";
      }
    });
    EmbeddedPluginShim shim = shim(p);
    PluginInstance started = shim.start(REF, new PluginConfig(Map.of()));
    broken[0] = true;
    assertThrows(PluginFailedException.class, () -> shim.restart(started));
    assertEquals(values(2, 3, "x"), shim.running().get(0).capabilities());
  }

  @Test
  void es_d26_an_absent_optional_value_in_an_answer_is_left_out_and_the_filter_is_false_on_it() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("a", values(1, 5, "d")));
    PluginInstance started = shim.start(REF, cfg(2, 3, null));
    assertFalse(started.capabilities().containsKey("label"));
    assertEquals(values(2, 3, null), started.capabilities());
  }

  @Test
  void es_d26_the_filter_is_false_on_an_instance_without_the_optional_value() throws Exception {
    Tengri tengri = Tengri.builder().jarShimConfig(new PluginShimConfig(Map.of("folder", mTemp.toString())))
      .embeddedPlugin(plugin("a", values(1, 5, "d"))).build();
    TengriProvider<RuleApi> provider = tengri.provider(RuleApi.class);
    provider.get("(low>=0)", StartPolicy.ALWAYS, cfg(2, 3, null)).orElseThrow();
    assertEquals(0, provider.find("(label=d)").size());
    assertEquals(0, provider.find("(label=*)").size());
    assertEquals(1, provider.find("(!(label=*))").size());
    assertEquals(1, provider.find("(!(label=d))").size());
    assertEquals(1, provider.find("(low=2)").size());
  }
}
