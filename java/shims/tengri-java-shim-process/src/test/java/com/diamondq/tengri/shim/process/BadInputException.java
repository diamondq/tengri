package com.diamondq.tengri.shim.process;

/**
 * A checked error as the schema generator makes it (ES-D4, JH-D28): it has no field, a declared message, and a
 * constructor with a message and a cause.
 */
public final class BadInputException extends Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "The input is bad";

  /** Makes the error with the declared message. */
  public BadInputException() {
    this((String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public BadInputException(String message, Throwable cause) {
    super(message == null ? MESSAGE : message);
    if (cause != null) initCause(cause);
  }
}
