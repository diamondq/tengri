package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * JH-D36, JH-D43, EO-D33: the helper that asks an instance for the capabilities of its instance, through the interface
 * {@link TengriCapabilityReporter}.
 */
class ComponentCapabilitiesTest {

  /** A contract whose typed record of capabilities, as the schema generator writes it (JH-D43), is declared inside. */
  public interface Contract {

    /** The typed record. A negative limit breaks a rule on the way out (ES-D25 point 3). */
    record Caps(boolean streaming, long limit) {

      public Map<String, CapabilityValue> toValues() {
        if (limit < 0) throw new TengriInvalidCallException("limit must not be negative");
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
  }

  /** A component with the contract and no interface of the report. */
  public static class Plain implements Contract {
  }

  /** A component that answers with a doubled limit. */
  public static class Answering implements Contract, TengriCapabilityReporter<Contract.Caps> {

    @Override
    public Contract.Caps reported(Contract.Caps described) {
      return new Contract.Caps(!described.streaming(), described.limit() * 2);
    }
  }

  /** A component that answers null. */
  public static class NullAnswer implements Contract, TengriCapabilityReporter<Contract.Caps> {

    @Override
    public Contract.Caps reported(Contract.Caps described) {
      return null;
    }
  }

  /** A component whose method throws. */
  public static class Throwing implements Contract, TengriCapabilityReporter<Contract.Caps> {

    @Override
    public Contract.Caps reported(Contract.Caps described) throws Exception {
      throw new IllegalStateException("broken");
    }
  }

  /** A component with both interfaces, TengriReconfigurable and TengriCapabilityReporter (JH-D42, JH-D43). */
  public static class Both implements Contract, TengriReconfigurable, TengriCapabilityReporter<Contract.Caps> {

    @Override
    public void reconfigure(ComponentConfig config) {
    }

    @Override
    public Contract.Caps reported(Contract.Caps described) {
      return new Contract.Caps(true, 77);
    }
  }

  /** A component whose answer breaks a rule of the contract. */
  public static class RuleBreaking implements Contract, TengriCapabilityReporter<Contract.Caps> {

    @Override
    public Contract.Caps reported(Contract.Caps described) {
      return new Contract.Caps(true, -1);
    }
  }

  private static Map<String, CapabilityValue> passed() {
    return new Contract.Caps(false, 5).toValues();
  }

  @Test
  void jh_d43_noInterfaceGivesPassedValues() throws Exception {
    Map<String, CapabilityValue> passed = passed();
    Map<String, CapabilityValue> result = ComponentCapabilities.ask("p", new Plain(), passed);
    assertEquals(passed, result);
    assertNotSame(passed, result);
  }

  @Test
  void eo_d33_answerReplacesTheValues() throws Exception {
    assertEquals(new Contract.Caps(true, 10).toValues(), ComponentCapabilities.ask("p", new Answering(), passed()));
  }

  @Test
  void jh_d43_bothInterfacesAnswer() throws Exception {
    assertEquals(new Contract.Caps(true, 77).toValues(), ComponentCapabilities.ask("p", new Both(), passed()));
  }

  @Test
  void jh_d43_nullAnswerGivesPassedValues() throws Exception {
    assertEquals(passed(), ComponentCapabilities.ask("p", new NullAnswer(), passed()));
  }

  @Test
  void eo_d30_throwingMethodIsComponentFailed() {
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> ComponentCapabilities.ask("p",
      new Throwing(), passed()));
    assertEquals("p", ex.componentId());
    assertTrue(ex.reason().contains("broken"));
  }

  @Test
  void eo_d30_answerThatBreaksARuleIsComponentFailed() {
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> ComponentCapabilities.ask("p",
      new RuleBreaking(), passed()));
    assertEquals("p", ex.componentId());
  }

  @Test
  void eo_d30_recordThatDoesNotFitIsComponentFailed() {
    Map<String, CapabilityValue> misfit = new LinkedHashMap<>();
    misfit.put("other", new CapabilityValue(true, null, null, null));
    assertThrows(ComponentFailedException.class, () -> ComponentCapabilities.ask("p", new Answering(), misfit));
  }

  @Test
  void jh_d43_checkFindsTheRecordOfTheContract() {
    assertNull(ComponentCapabilities.check(Contract.class, passed()));
    Map<String, CapabilityValue> misfit = new LinkedHashMap<>();
    misfit.put("other", new CapabilityValue(true, null, null, null));
    assertNotNull(ComponentCapabilities.check(Contract.class, misfit));
  }
}
