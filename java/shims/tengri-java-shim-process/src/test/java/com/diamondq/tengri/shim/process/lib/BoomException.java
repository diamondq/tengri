package com.diamondq.tengri.shim.process.lib;

/**
 * A checked error of an imported contract {@code Lib}, in the package of that contract, as the schema generator makes it
 * (JH-D45 point 4).
 */
public final class BoomException extends Exception {

  private static final long serialVersionUID = 1L;

  /**
   * Makes the error.
   *
   * @param message the message of this occurrence
   * @param cause the cause
   */
  public BoomException(String message, Throwable cause) {
    super(message, cause);
  }
}
