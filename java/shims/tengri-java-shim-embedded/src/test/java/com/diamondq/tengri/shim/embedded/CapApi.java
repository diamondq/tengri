package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.CapabilityValue;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A contract with capabilities that an instance reports, as a hand-written fixture of the typed record
 * with {@code toValues()} and {@code fromValues(...)}. An instance reports through {@code TengriCapabilityReporter}
 * (EO-D33, JH-D43), and the contract has no method for it.
 */
@Contract("com.diamondq.tengri.test.CapApi")
public interface CapApi {

  /** The typed record of the capabilities. */
  record CapApiCapabilities(boolean streaming, long limit) {

    /** @return the values of the wire */
    public Map<String, CapabilityValue> toValues() {
      Map<String, CapabilityValue> map = new LinkedHashMap<>();
      map.put("streaming", new CapabilityValue(streaming, null, null, null));
      map.put("limit", new CapabilityValue(null, limit, null, null));
      return map;
    }

    /**
     * @param values the values of the wire
     * @return the typed form
     */
    public static CapApiCapabilities fromValues(Map<String, CapabilityValue> values) {
      CapabilityValue s = values.get("streaming");
      CapabilityValue l = values.get("limit");
      if (s == null || l == null || s.flag() == null || l.number() == null) throw new TengriInvalidCallException(
        "A capability is missing");
      return new CapApiCapabilities(s.flag(), l.number());
    }
  }

  String ping();
}
