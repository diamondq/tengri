package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.ContractMethod;
import com.diamondq.tengri.ReturnsInstance;

/** A contract with a method that has a parameter named {@code handle}, which a nested binding may not map (EX-D14). */
@Contract("com.diamondq.tengri.test.HandleParamApi")
@ReturnsInstance
public interface HandleParamApi {

  String name();

  @ContractMethod("withModel")
  HandleParamApi withModel(String model);

  @ContractMethod("byHandle")
  String byHandle(String handle);
}
