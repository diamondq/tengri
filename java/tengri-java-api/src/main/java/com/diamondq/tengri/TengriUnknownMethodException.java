package com.diamondq.tengri;

/**
 * Raised at once when a call names a method that the contract does not have (JH-D7). It is unchecked.
 */
public class TengriUnknownMethodException extends TengriException {

  private static final long serialVersionUID = 1L;

  private final String contractName;

  private final String methodName;

  /**
   * @param contractName the name of the contract
   * @param methodName the unknown method
   */
  public TengriUnknownMethodException(String contractName, String methodName) {
    super("The contract " + contractName + " has no method " + methodName);
    this.contractName = contractName;
    this.methodName = methodName;
  }

  /**
   * @return the name of the contract
   */
  public String getInterfaceName() {
    return contractName;
  }

  /**
   * @return the unknown method
   */
  public String getMethodName() {
    return methodName;
  }
}
