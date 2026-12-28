package com.diamondq.tengri.shim.process;

/**
 * A checked error that extends Detailed (ES-D16), as the schema generator makes it.
 */
public final class SubDetailedException extends DetailedException {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "Sub detail";

  /**
   * Makes the error with the declared message.
   *
   * @param detail a field
   * @param code a field
   */
  public SubDetailedException(String detail, long code) {
    this(detail, code, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param detail a field
   * @param code a field
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public SubDetailedException(String detail, long code, String message, Throwable cause) {
    super(cause, message == null ? MESSAGE : message, detail, code);
  }
}
