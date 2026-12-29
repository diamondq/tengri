package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriMethod;
import com.diamondq.tengri.shim.CapabilityValue;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An interface with {@code instanceCapabilities}, a rule ({@code low <= high}, ES-D25) and an optional capability
 * {@code label} (ES-D26), as the schema generator writes it: the record checks the rule in its constructor, leaves an
 * absent value out of {@code toValues()} and reads it as absent in {@code fromValues(...)}.
 */
@TengriInterface("RuleApi")
public interface RuleApi {

  /**
   * The typed record of the capabilities.
   *
   * @param low the low bound
   * @param high the high bound
   * @param label an optional label
   */
  record RuleApiCapabilities(long low, long high, String label) {

    /** @throws TengriInvalidCallException when the rule {@code ordered} is broken */
    public RuleApiCapabilities {
      if (!(low <= high)) throw new TengriInvalidCallException("The capability rule 'ordered' is broken");
    }

    /** @return the values of the wire, with no entry for an absent label */
    public Map<String, CapabilityValue> toValues() {
      Map<String, CapabilityValue> map = new LinkedHashMap<>();
      map.put("low", new CapabilityValue(null, low, null, null));
      map.put("high", new CapabilityValue(null, high, null, null));
      if (label != null) map.put("label", new CapabilityValue(null, null, label, null));
      return map;
    }

    /**
     * @param values the values of the wire
     * @return the typed form
     */
    public static RuleApiCapabilities fromValues(Map<String, CapabilityValue> values) {
      CapabilityValue l = values.get("low");
      CapabilityValue h = values.get("high");
      CapabilityValue t = values.get("label");
      if (l == null || h == null || l.number() == null || h.number() == null) throw new TengriInvalidCallException(
        "A capability is missing");
      return new RuleApiCapabilities(l.number(), h.number(), t == null ? null : t.text());
    }
  }

  /**
   * The capabilities of this instance.
   *
   * @param described the described values
   * @return the values of this instance, or null when the described values stand
   */
  @TengriMethod("capabilities")
  default RuleApiCapabilities capabilities(RuleApiCapabilities described) {
    return null;
  }

  /** @return a text */
  String ping();
}
