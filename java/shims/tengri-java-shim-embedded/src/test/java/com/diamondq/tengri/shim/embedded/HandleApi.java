package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.ContractMethod;
import com.diamondq.tengri.ReturnsInstance;
import com.diamondq.tengri.shim.CapabilityValue;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * A contract whose methods return an instance of the contract itself (ES-D20, JH-D31), with {@code instanceCapabilities}
 * (ES-D18), as the schema generator writes it. It is the medialy-style {@code withModel}.
 */
@Contract("HandleApi")
@ReturnsInstance
public interface HandleApi {

  /** The typed record of the capabilities. */
  record HandleApiCapabilities(boolean streaming, long limit) {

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
    public static HandleApiCapabilities fromValues(Map<String, CapabilityValue> values) {
      CapabilityValue s = values.get("streaming");
      CapabilityValue l = values.get("limit");
      if (s == null || l == null || s.flag() == null || l.number() == null) throw new TengriInvalidCallException(
        "A capability is missing");
      return new HandleApiCapabilities(s.flag(), l.number());
    }
  }

  /**
   * @param described the described values
   * @return the values of this instance, or null when the described values stand
   */
  @ContractMethod("capabilities")
  default @Nullable HandleApiCapabilities capabilities(HandleApiCapabilities described) {
    return null;
  }

  String name();

  @ContractMethod("withModel")
  HandleApi withModel(String model);

  @ContractMethod("maybeModel")
  Optional<HandleApi> maybeModel(String model);
}
