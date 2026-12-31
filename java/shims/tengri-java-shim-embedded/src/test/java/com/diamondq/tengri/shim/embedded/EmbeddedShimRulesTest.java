package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.ComponentFinder;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** The embedded shim checks the rules of the capabilities (ES-D25 point 3, ES-D26, EO-D30). */
class EmbeddedShimRulesTest {

  @TempDir
  Path mTemp;

  /** An object that answers with the bounds in its config. */
  static final class Answering
    implements RuleApi, TengriCapabilityReporter<RuleApi.RuleApiCapabilities> {

    final ComponentConfig config;

    Answering(ComponentConfig config) {
      this.config = config;
    }

    @Override
    public RuleApiCapabilities reported(RuleApiCapabilities described) {
      Map<String, String> s = config.settings();
      return new RuleApiCapabilities(Long.parseLong(s.get("lo")), Long.parseLong(s.get("hi")), s.get("label"));
    }

    @Override
    public String ping() {
      return "pong";
    }
  }

  private static ComponentConfig cfg(long lo, long hi, String label) {
    return label == null ? new ComponentConfig(Map.of("lo", Long.toString(lo), "hi", Long.toString(hi))) : new ComponentConfig(
      Map.of("lo", Long.toString(lo), "hi", Long.toString(hi), "label", label));
  }

  private static EmbeddedComponent instance(String id, Map<String, CapabilityValue> described) {
    Function<ComponentConfig, Object> factory = Answering::new;
    return EmbeddedComponent.of(id, RuleApi.class, described, null, false, false, factory);
  }

  private static EmbeddedShim shim(EmbeddedComponent... components)
    throws Exception {
    EmbeddedShim shim = new EmbeddedShim();
    for (EmbeddedComponent p : components)
      shim.register(p);
    shim.configShim(new ShimConfig(Map.of()));
    return shim;
  }

  private static Map<String, CapabilityValue> values(long lo, long hi, String label) {
    return new RuleApi.RuleApiCapabilities(lo, hi, label).toValues();
  }

  private static final ComponentRef REF = new ComponentRef("a", "com.diamondq.tengri.test.RuleApi");

  @Test
  void es_d25_a_descriptor_that_breaks_a_rule_raises_at_the_registration() throws Exception {
    Map<String, CapabilityValue> broken = Map.of("low", new CapabilityValue(null, 5L, null, null), "high",
      new CapabilityValue(null, 1L, null, null));
    EmbeddedShim shim = new EmbeddedShim();
    assertThrows(com.diamondq.tengri.TengriInvalidCallException.class, () -> shim.register(instance("a", broken)));
    shim.register(instance("ok", values(1, 5, null)));
    shim.configShim(new ShimConfig(Map.of()));
    assertEquals(1, shim.discover(null).components().size());
    assertEquals("ok", shim.discover(null).components().get(0).componentId());
    assertThrows(ComponentNotFoundException.class, () -> shim.describe(REF));
    assertThrows(ComponentNotFoundException.class, () -> shim.start(REF, cfg(1, 2, null)));
  }

  @Test
  void es_d25_a_descriptor_that_keeps_the_rule_is_offered() throws Exception {
    EmbeddedShim shim = shim(instance("a", values(1, 5, null)));
    assertEquals(values(1, 5, null), shim.describe(REF).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_start() throws Exception {
    EmbeddedShim shim = shim(instance("a", values(1, 5, null)));
    assertThrows(ComponentFailedException.class, () -> shim.start(REF, cfg(9, 2, null)));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_restart_and_reconfigure_and_keeps_the_old_values() throws Exception {
    EmbeddedShim shim = shim(instance("a", values(1, 5, null)));
    InstanceRef started = shim.start(REF, cfg(2, 3, "x"));
    assertEquals(values(2, 3, "x"), started.capabilities());
    assertThrows(ComponentFailedException.class, () -> shim.reconfigure(started, cfg(9, 2, "y")));
    assertEquals(values(2, 3, "x"), shim.running().get(0).capabilities());
    // the old config stands, so a restart asks again with it and works
    shim.restart(started);
    assertEquals(values(2, 3, "x"), shim.running().get(0).capabilities());
  }

  @Test
  void jh_d69_an_answer_that_breaks_a_rule_fails_a_restart_and_removes_the_instance() throws Exception {
    boolean[] broken = {false};
    EmbeddedComponent p = EmbeddedComponent.of("a", RuleApi.class, values(1, 5, null), null, false, false, c -> new Breaking(broken));
    EmbeddedShim shim = shim(p);
    InstanceRef started = shim.start(REF, new ComponentConfig(Map.of()));
    broken[0] = true;
    assertThrows(ComponentFailedException.class, () -> shim.restart(started));
    assertTrue(shim.running().isEmpty());
    assertThrows(InstanceNotFoundException.class, () -> shim.restart(started));
    assertThrows(InstanceNotFoundException.class, () -> shim.reconfigure(started, new ComponentConfig(Map.of())));
    shim.stop(started);
    broken[0] = false;
    shim.start(REF, new ComponentConfig(Map.of()));
    assertEquals(1, shim.running().size());
  }

  /** An object whose answer breaks the rule once the test says so. */
  static final class Breaking
    implements RuleApi, TengriCapabilityReporter<RuleApi.RuleApiCapabilities> {

    private final boolean[] mBroken;

    Breaking(boolean[] broken) {
      mBroken = broken;
    }

    @Override
    public RuleApiCapabilities reported(RuleApiCapabilities described) {
      return mBroken[0] ? new RuleApiCapabilities(9, 2, null) : new RuleApiCapabilities(2, 3, "x");
    }

    @Override
    public String ping() {
      return "pong";
    }
  }

  @Test
  void es_d26_an_absent_optional_value_in_an_answer_is_left_out_and_the_filter_is_false_on_it() throws Exception {
    EmbeddedShim shim = shim(instance("a", values(1, 5, "d")));
    InstanceRef started = shim.start(REF, cfg(2, 3, null));
    assertFalse(started.capabilities().containsKey("label"));
    assertEquals(values(2, 3, null), started.capabilities());
  }

  @Test
  void es_d26_the_filter_is_false_on_an_instance_without_the_optional_value() throws Exception {
    Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mTemp.toString())))
      .embeddedComponent(instance("a", values(1, 5, "d"))).build();
    ComponentFinder<RuleApi> finder = tengri.finder(RuleApi.class);
    finder.acquire("(low>=0)", StartPolicy.ALWAYS, cfg(2, 3, null)).orElseThrow();
    assertEquals(0, finder.find("(label=d)").size());
    assertEquals(0, finder.find("(label=*)").size());
    assertEquals(1, finder.find("(!(label=*))").size());
    assertEquals(1, finder.find("(!(label=d))").size());
    assertEquals(1, finder.find("(low=2)").size());
  }
}
