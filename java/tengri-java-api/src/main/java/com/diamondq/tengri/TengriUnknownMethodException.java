package com.diamondq.tengri;

/**
 * Raised at once when a call names a method that the plugin interface does not have (JH-D7). It is unchecked.
 */
public class TengriUnknownMethodException extends TengriException {

  private static final long serialVersionUID = 1L;

  private final String interfaceName;

  private final String methodName;

  /**
   * @param interfaceName the name of the plugin interface
   * @param methodName the unknown method
   */
  public TengriUnknownMethodException(String interfaceName, String methodName) {
    super("The interface " + interfaceName + " has no method " + methodName);
    this.interfaceName = interfaceName;
    this.methodName = methodName;
  }

  /**
   * @return the name of the plugin interface
   */
  public String getInterfaceName() {
    return interfaceName;
  }

  /**
   * @return the unknown method
   */
  public String getMethodName() {
    return methodName;
  }
}
