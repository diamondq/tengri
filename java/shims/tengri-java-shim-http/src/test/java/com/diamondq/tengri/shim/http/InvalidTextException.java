package com.diamondq.tengri.shim.http;

/**
 * A checked error as the schema generator makes it (ES-D4, JH-D28).
 */
public final class InvalidTextException extends Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "The text is invalid";

  /** Makes the error with the declared message. */
  public InvalidTextException() {
    this((String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public InvalidTextException(String message, Throwable cause) {
    this(cause, message == null ? MESSAGE : message);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   */
  protected InvalidTextException(Throwable cause, String message) {
    super(message);
    if (cause != null) initCause(cause);
  }
}
