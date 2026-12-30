package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.Contract;
import java.util.Map;

/**
 * The Service contract in the shape that the host generates from {@code tengri-schemas} (EX-D4 point 2): one
 * method, {@code endpoints()}.
 */
@Contract("com.diamondq.tengri.service.Service")
public interface ServiceApi {

  Map<String, String> endpoints();
}
