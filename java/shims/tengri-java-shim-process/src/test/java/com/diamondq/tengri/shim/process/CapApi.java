package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriMethod;
import com.diamondq.tengri.shim.CapabilityValue;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * An interface with {@code instanceCapabilities} (ES-D18), as the schema generator writes it (JH-D29): the typed record
 * with {@code toValues()} and {@code fromValues(...)}, and the default method {@code capabilities(described)}.
 */
@TengriInterface("CapApi")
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

  /**
   * The capabilities of this instance.
   *
   * @param described the described values
   * @return the values of this instance, or null when the described values stand
   */
  @TengriMethod("capabilities")
  default @Nullable CapApiCapabilities capabilities(CapApiCapabilities described) {
    return null;
  }

  String ping();
}
