package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The embedded shim asks an instance through TengriCapabilityReporter (EO-D33, JH-D43, JE-D4 point 3). */
class EmbeddedShimCapabilitiesTest {

  @TempDir
  Path mTemp;

  /** An object that answers with the limit from the config, and records what it was asked with. */
  static final class Answering
    implements CapApi, TengriCapabilityReporter<CapApi.CapApiCapabilities> {

    final List<CapApi.CapApiCapabilities> asked;

    final CapApi.CapApiCapabilities answer;

    Answering(List<CapApi.CapApiCapabilities> asked, CapApi.CapApiCapabilities answer) {
      this.asked = asked;
      this.answer = answer;
    }

    @Override
    public CapApi.CapApiCapabilities reported(CapApi.CapApiCapabilities described) {
      asked.add(described);
      return answer;
    }

    @Override
    public String ping() {
      return "pong";
    }
  }


  /** An object that does not implement the reporter interface: the described values stand. */
  static final class Silent
    implements CapApi {

    @Override
    public String ping() {
      return "pong";
    }
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new CapApi.CapApiCapabilities(streaming, limit).toValues();
  }

  private static EmbeddedComponent instance(String id, Function<ComponentConfig, Object> factory) {
    return EmbeddedComponent.of(id, CapApi.class, values(false, 1), null, false, false, factory);
  }

  private EmbeddedShim shim(EmbeddedComponent... components)
    throws Exception {
    EmbeddedShim shim = new EmbeddedShim();
    for (EmbeddedComponent p : components)
      shim.register(p);
    shim.configShim(new ShimConfig(Map.of()));
    return shim;
  }

  private static CapApi.CapApiCapabilities answerFor(ComponentConfig config) {
    return new CapApi.CapApiCapabilities(Boolean.parseBoolean(config.settings().get("s")), Long.parseLong(config.settings()
      .get("l")));
  }

  private static ComponentConfig cfg(boolean streaming, long limit) {
    return new ComponentConfig(Map.of("s", Boolean.toString(streaming), "l", Long.toString(limit)));
  }

  @Test
  void eo_d23_an_answer_replaces_the_values_before_start_returns() throws Exception {
    List<CapApi.CapApiCapabilities> asked = new ArrayList<>();
    EmbeddedShim shim = shim(instance("a", c -> new Answering(asked, answerFor(c))));
    InstanceRef started = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), cfg(true, 5));
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), shim.running().get(0).capabilities());
    // the call carried the described values of the component
    assertEquals(1, asked.size());
    assertEquals(new CapApi.CapApiCapabilities(false, 1), asked.get(0));
    // the values of the component stay those of its descriptor
    assertEquals(values(false, 1), shim.describe(new ComponentRef("a", "com.diamondq.tengri.test.CapApi")).capabilities());
  }

  @Test
  void je_d4_a_component_that_does_not_implement_the_reporter_keeps_the_described_values() throws Exception {
    EmbeddedShim shim = shim(instance("a", c -> new Silent()));
    InstanceRef started = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), new ComponentConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), shim.running().get(0).capabilities());
  }

  @Test
  void je_d4_an_contract_without_the_method_gets_no_call() throws Exception {
    EmbeddedShim shim = shim(EmbeddedComponent.of("g", EmbeddedShimTest.Greeter.class, Map.of("k", new CapabilityValue(true, null, null,
      null)), null, false, false, c -> (EmbeddedShimTest.Greeter) () -> "g"));
    InstanceRef started = shim.start(new ComponentRef("g", "com.diamondq.tengri.test.Greeter"), new ComponentConfig(Map.of()));
    assertEquals(Map.of("k", new CapabilityValue(true, null, null, null)), started.capabilities());
  }

  @Test
  void eo_d33_a_method_named_capabilities_is_not_called() throws Exception {
    // JH-D44 point 3: only the interface is asked, so an object with a method of that name keeps the described values
    MethodOnly object = new MethodOnly();
    EmbeddedShim shim = shim(instance("a", c -> object));
    InstanceRef started = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), new ComponentConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(0, object.calls);
  }

  @Test
  void jh_d43_null_from_the_reporter_keeps_the_described_values() throws Exception {
    EmbeddedShim shim = shim(instance("a", c -> new Answering(new ArrayList<>(), null)));
    InstanceRef started = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), new ComponentConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
  }

  /** An object with a method named capabilities, which does not implement the interface. */
  public static final class MethodOnly {

    int calls;

    /**
     * @param described the described values
     * @return an answer that must never be used
     */
    public CapApi.CapApiCapabilities capabilities(CapApi.CapApiCapabilities described) {
      calls++;
      return new CapApi.CapApiCapabilities(true, 99);
    }
  }

  @Test
  void eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again() throws Exception {
    List<CapApi.CapApiCapabilities> asked = new ArrayList<>();
    EmbeddedShim shim = shim(instance("a", c -> new Answering(asked, answerFor(c))));
    InstanceRef started = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), cfg(true, 5));
    shim.reconfigure(started, cfg(false, 9));
    assertEquals(values(false, 9), shim.running().get(0).capabilities());
    shim.restart(started);
    assertEquals(values(false, 9), shim.running().get(0).capabilities());
    assertEquals(3, asked.size());
  }

  @Test
  void eo_d23_a_restart_with_no_answer_goes_back_to_the_described_values() throws Exception {
    boolean[] answer = {true};
    EmbeddedShim shim = shim(instance("a", c -> answer[0] ? new Answering(new ArrayList<>(),
      new CapApi.CapApiCapabilities(true, 5)) : new Silent()));
    InstanceRef started = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), new ComponentConfig(Map.of()));
    assertEquals(values(true, 5), started.capabilities());
    answer[0] = false;
    shim.restart(started);
    assertEquals(values(false, 1), shim.running().get(0).capabilities());
  }

  @Test
  void je_d4_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    class Failing implements CapApi, TengriCapabilityReporter<CapApi.CapApiCapabilities> {

      @Override
      public CapApi.CapApiCapabilities reported(CapApi.CapApiCapabilities described) {
        throw new IllegalStateException("no");
      }

      @Override
      public String ping() {
        return "x";
      }
    }
    CapApi failing = new Failing();
    EmbeddedShim shim = shim(instance("a", c -> failing));
    assertThrows(ComponentFailedException.class, () -> shim.start(new ComponentRef("a", "com.diamondq.tengri.test.CapApi"), new ComponentConfig(Map.of())));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void je_d4_find_sees_the_answer_of_the_instance() throws Exception {
    Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mTemp.toString())))
      .embeddedComponent(instance("a", c -> new Answering(new ArrayList<>(), answerFor(c)))).build();
    ComponentFinder<CapApi> finder = tengri.finder(CapApi.class);
    InstanceEntry<CapApi> started = finder.acquire("(!(zz=true))", StartPolicy.ALWAYS, cfg(true, 7)).orElseThrow();
    assertEquals(values(true, 7), started.ref().capabilities());
    // the filter sees the answer (limit 7), not the described value (limit 1)
    assertEquals(1, finder.find("(limit>=5)").size());
    assertEquals(0, finder.find("(limit<=1)").size());
    assertEquals(values(true, 7), finder.find("(streaming=true)").get(0).ref().capabilities());
  }
}
