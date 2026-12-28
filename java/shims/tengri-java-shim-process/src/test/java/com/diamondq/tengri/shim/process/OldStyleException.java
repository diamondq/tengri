package com.diamondq.tengri.shim.process;

/**
 * An error with only one constructor and no cause: it cannot be made by the shim (JX-D10 point 1).
 */
public final class OldStyleException extends Exception {

  private static final long serialVersionUID = 1L;

  /** Makes the error. */
  public OldStyleException() {
    super("Old style");
  }
}
