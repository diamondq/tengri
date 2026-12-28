package com.diamondq.tengri.shim;

/**
 * The checked error NotRestartable (ES-D4, JH-D7).
 */
public final class NotRestartableException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  private final java.lang.String instanceId;

  /**
   * Makes the error with the declared message.
   *
   * @param instanceId the field of the same name
   */
  public NotRestartableException(java.lang.String instanceId) {
    super("The instance cannot be restarted or reconfigured");
    this.instanceId = instanceId;
  }

  /**
   * @return the field instanceId
   */
  public java.lang.String instanceId() {
    return instanceId;
  }
}
