package com.diamondq.tengri.shim.http;

/**
 * A checked error as the schema generator makes it (ES-D4): the message is fixed.
 */
public final class InvalidTextException extends Exception {

  private static final long serialVersionUID = 1L;

  /** Makes the error. */
  public InvalidTextException() {
    super("The text is invalid");
  }
}
