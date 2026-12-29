package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginFailedException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * JH-D36: the helper that asks a plugin object for the capabilities of its instance.
 */
class PluginCapabilitiesTest {

  /** A typed record of capabilities, as the schema generator writes it (JH-D29). */
  public record Caps(boolean streaming, long limit) {

    public Map<String, CapabilityValue> toValues() {
      Map<String, CapabilityValue> map = new LinkedHashMap<>();
      map.put("streaming", new CapabilityValue(streaming, null, null, null));
      map.put("limit", new CapabilityValue(null, limit, null, null));
      return map;
    }

    public static Caps fromValues(Map<String, CapabilityValue> values) {
      CapabilityValue s = values.get("streaming");
      CapabilityValue l = values.get("limit");
      if (s == null || l == null || s.flag() == null || l.number() == null) throw new TengriInvalidCallException(
        "A capability is missing");
      return new Caps(s.flag(), l.number());
    }
  }

  /** A plugin with no capabilities method. */
  public static class Plain {
  }

  /** A plugin that answers with doubled limit. */
  public static class Answering {

    public Caps capabilities(Caps described) {
      return new Caps(!described.streaming(), described.limit() * 2);
    }
  }

  /** A plugin that answers with an Optional. */
  public static class OptionalAnswer {

    public Optional<Caps> capabilities(Caps described) {
      return Optional.of(new Caps(true, 99));
    }
  }

  /** A plugin whose Optional answer is empty. */
  public static class EmptyOptional {

    public Optional<Caps> capabilities(Caps described) {
      return Optional.empty();
    }
  }

  /** A plugin that answers null. */
  public static class NullAnswer {

    public Caps capabilities(Caps described) {
      return null;
    }
  }

  /** A plugin whose method throws. */
  public static class Throwing {

    public Caps capabilities(Caps described) {
      throw new IllegalStateException("broken");
    }
  }

  private static Map<String, CapabilityValue> passed() {
    return new Caps(false, 5).toValues();
  }

  @Test
  void jh_d36_noMethodGivesPassedValues() throws Exception {
    Map<String, CapabilityValue> passed = passed();
    Map<String, CapabilityValue> result = PluginCapabilities.ask("p", new Plain(), passed);
    assertEquals(passed, result);
    assertNotSame(passed, result);
  }

  @Test
  void jh_d36_answerGivesItsValues() throws Exception {
    assertEquals(new Caps(true, 10).toValues(), PluginCapabilities.ask("p", new Answering(), passed()));
  }

  @Test
  void jh_d36_optionalAnswerGivesItsValues() throws Exception {
    assertEquals(new Caps(true, 99).toValues(), PluginCapabilities.ask("p", new OptionalAnswer(), passed()));
  }

  @Test
  void jh_d36_emptyOptionalGivesPassedValues() throws Exception {
    assertEquals(passed(), PluginCapabilities.ask("p", new EmptyOptional(), passed()));
  }

  @Test
  void jh_d36_nullAnswerGivesPassedValues() throws Exception {
    assertEquals(passed(), PluginCapabilities.ask("p", new NullAnswer(), passed()));
  }

  @Test
  void jh_d36_throwingMethodIsPluginFailed() {
    PluginFailedException ex = assertThrows(PluginFailedException.class, () -> PluginCapabilities.ask("p",
      new Throwing(), passed()));
    assertEquals("p", ex.pluginId());
    assertTrue(ex.reason().contains("broken"));
  }

  @Test
  void jh_d36_recordThatDoesNotFitIsPluginFailed() {
    Map<String, CapabilityValue> misfit = new LinkedHashMap<>();
    misfit.put("other", new CapabilityValue(true, null, null, null));
    assertThrows(PluginFailedException.class, () -> PluginCapabilities.ask("p", new Answering(), misfit));
  }
}
