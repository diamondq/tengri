package com.diamondq.tengri.shim.process.lib;

/**
 * A member of the family of {@link BoomException}, in the package of the imported contract {@code Lib}. The methods of
 * the test contract do not list it (EX-D19).
 */
public final class BoomChildException extends BoomException {

  private static final long serialVersionUID = 1L;

  /**
   * Makes the error.
   *
   * @param message the message of this occurrence
   * @param cause the cause
   */
  public BoomChildException(String message, Throwable cause) {
    super(message, cause);
  }
}
