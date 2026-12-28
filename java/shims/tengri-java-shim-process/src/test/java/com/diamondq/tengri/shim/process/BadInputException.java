package com.diamondq.tengri.shim.process;

/**
 * A checked error as the schema generator makes it (ES-D4): the message is fixed, and it has no field.
 */
public final class BadInputException extends Exception {

  private static final long serialVersionUID = 1L;

  /** Makes the error. */
  public BadInputException() {
    super("The input is bad");
  }
}
