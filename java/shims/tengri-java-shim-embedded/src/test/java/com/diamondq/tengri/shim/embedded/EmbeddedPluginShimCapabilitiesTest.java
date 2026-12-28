package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriInstance;
import com.diamondq.tengri.TengriProvider;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The embedded shim asks an instance for its capabilities (EO-D23, JE-D4 point 3). */
class EmbeddedPluginShimCapabilitiesTest {

  @TempDir
  Path mTemp;

  /** An object that answers with the limit from the config, and records what it was asked with. */
  static final class Answering
    implements CapApi {

    final List<CapApi.CapApiCapabilities> asked;

    final CapApi.CapApiCapabilities answer;

    Answering(List<CapApi.CapApiCapabilities> asked, CapApi.CapApiCapabilities answer) {
      this.asked = asked;
      this.answer = answer;
    }

    @Override
    public CapApi.CapApiCapabilities capabilities(CapApi.CapApiCapabilities described) {
      asked.add(described);
      return answer;
    }

    @Override
    public String ping() {
      return "pong";
    }
  }


  /** An object that answers with an Optional-free null: the default method of the interface. */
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

  private static EmbeddedPlugin plugin(String id, Function<PluginConfig, Object> factory) {
    return EmbeddedPlugin.of(id, CapApi.class, values(false, 1), null, false, false, factory);
  }

  private EmbeddedPluginShim shim(EmbeddedPlugin... plugins)
    throws Exception {
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    for (EmbeddedPlugin p : plugins)
      shim.register(p);
    shim.configShim(new PluginShimConfig(Map.of()));
    return shim;
  }

  private static CapApi.CapApiCapabilities answerFor(PluginConfig config) {
    return new CapApi.CapApiCapabilities(Boolean.parseBoolean(config.settings().get("s")), Long.parseLong(config.settings()
      .get("l")));
  }

  private static PluginConfig cfg(boolean streaming, long limit) {
    return new PluginConfig(Map.of("s", Boolean.toString(streaming), "l", Long.toString(limit)));
  }

  @Test
  void eo_d23_an_answer_replaces_the_values_before_start_returns() throws Exception {
    List<CapApi.CapApiCapabilities> asked = new ArrayList<>();
    EmbeddedPluginShim shim = shim(plugin("a", c -> new Answering(asked, answerFor(c))));
    PluginInstance started = shim.start(new PluginRef("a", "CapApi"), cfg(true, 5));
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), shim.running().get(0).capabilities());
    // the call carried the described values of the plugin
    assertEquals(1, asked.size());
    assertEquals(new CapApi.CapApiCapabilities(false, 1), asked.get(0));
    // the values of the plugin stay those of its descriptor
    assertEquals(values(false, 1), shim.describe(new PluginRef("a", "CapApi")).capabilities());
  }

  @Test
  void je_d4_a_plugin_that_does_not_override_the_method_keeps_the_described_values() throws Exception {
    EmbeddedPluginShim shim = shim(plugin("a", c -> new Silent()));
    PluginInstance started = shim.start(new PluginRef("a", "CapApi"), new PluginConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), shim.running().get(0).capabilities());
  }

  @Test
  void je_d4_an_interface_without_the_method_gets_no_call() throws Exception {
    EmbeddedPluginShim shim = shim(EmbeddedPlugin.of("g", EmbeddedPluginShimTest.Greeter.class, Map.of("k", new CapabilityValue(true, null, null,
      null)), null, false, false, c -> (EmbeddedPluginShimTest.Greeter) () -> "g"));
    PluginInstance started = shim.start(new PluginRef("g", "Greeter"), new PluginConfig(Map.of()));
    assertEquals(Map.of("k", new CapabilityValue(true, null, null, null)), started.capabilities());
  }

  @Test
  void eo_d23_an_empty_optional_gives_no_answer() throws Exception {
    // the capabilities method may return an Optional (JH-D29): the described values stand
    Object object = new OptionalAnswer();
    EmbeddedPluginShim shim = shim(plugin("a", c -> object));
    PluginInstance started = shim.start(new PluginRef("a", "CapApi"), new PluginConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
  }

  /** An object whose capabilities method answers with an empty Optional. */
  public static final class OptionalAnswer {

    /**
     * @param described the described values
     * @return no answer
     */
    public Optional<CapApi.CapApiCapabilities> capabilities(CapApi.CapApiCapabilities described) {
      return Optional.empty();
    }
  }

  @Test
  void eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again() throws Exception {
    List<CapApi.CapApiCapabilities> asked = new ArrayList<>();
    EmbeddedPluginShim shim = shim(plugin("a", c -> new Answering(asked, answerFor(c))));
    PluginInstance started = shim.start(new PluginRef("a", "CapApi"), cfg(true, 5));
    shim.reconfigure(started, cfg(false, 9));
    assertEquals(values(false, 9), shim.running().get(0).capabilities());
    shim.restart(started);
    assertEquals(values(false, 9), shim.running().get(0).capabilities());
    assertEquals(3, asked.size());
  }

  @Test
  void eo_d23_a_restart_with_no_answer_goes_back_to_the_described_values() throws Exception {
    boolean[] answer = {true};
    EmbeddedPluginShim shim = shim(plugin("a", c -> answer[0] ? new Answering(new ArrayList<>(),
      new CapApi.CapApiCapabilities(true, 5)) : new Silent()));
    PluginInstance started = shim.start(new PluginRef("a", "CapApi"), new PluginConfig(Map.of()));
    assertEquals(values(true, 5), started.capabilities());
    answer[0] = false;
    shim.restart(started);
    assertEquals(values(false, 1), shim.running().get(0).capabilities());
  }

  @Test
  void je_d4_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    CapApi failing = new CapApi() {

      @Override
      public CapApi.CapApiCapabilities capabilities(CapApi.CapApiCapabilities described) {
        throw new IllegalStateException("no");
      }

      @Override
      public String ping() {
        return "x";
      }
    };
    EmbeddedPluginShim shim = shim(plugin("a", c -> failing));
    assertThrows(PluginFailedException.class, () -> shim.start(new PluginRef("a", "CapApi"), new PluginConfig(Map.of())));
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void je_d4_find_sees_the_answer_of_the_instance() throws Exception {
    Tengri tengri = Tengri.builder().jarShimConfig(new PluginShimConfig(Map.of("folder", mTemp.toString())))
      .embeddedPlugin(plugin("a", c -> new Answering(new ArrayList<>(), answerFor(c)))).build();
    TengriProvider<CapApi> provider = tengri.provider(CapApi.class);
    TengriInstance<CapApi> started = provider.get("(!(zz=true))", StartPolicy.ALWAYS, cfg(true, 7)).orElseThrow();
    assertEquals(values(true, 7), started.instance().capabilities());
    // the filter sees the answer (limit 7), not the described value (limit 1)
    assertEquals(1, provider.find("(limit>=5)").size());
    assertEquals(0, provider.find("(limit<=1)").size());
    assertEquals(values(true, 7), provider.find("(streaming=true)").get(0).instance().capabilities());
  }
}
