package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriInterface;
import java.util.Map;

/**
 * The Service interface in the shape that the host generates from {@code tengri-interfaces} (EX-D4 point 2): one
 * method, {@code endpoints()}.
 */
@TengriInterface("Service")
public interface ServiceApi {

  Map<String, String> endpoints();
}
