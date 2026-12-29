package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriMethod;
import com.diamondq.tengri.TengriReturnsPlugin;

/** An interface with a method that has a parameter named {@code handle}, which a nested binding may not map (EH-D9). */
@TengriInterface("HandleParamApi")
@TengriReturnsPlugin
public interface HandleParamApi {

  String name();

  @TengriMethod("withModel")
  HandleParamApi withModel(String model);

  @TengriMethod("byHandle")
  String byHandle(String handle);
}
