package com.diamondq.tengri.shim;

/**
 * The unchecked error ShimNotConfigured (ES-D4, JH-D7).
 */
public final class ShimNotConfiguredException extends java.lang.RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Makes the error with the declared message.
   *
   */
  public ShimNotConfiguredException() {
    super("The shim has not been configured");
  }
}
