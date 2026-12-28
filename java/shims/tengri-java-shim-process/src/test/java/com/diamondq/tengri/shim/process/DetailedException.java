package com.diamondq.tengri.shim.process;

/**
 * A checked error with declared fields, as the schema generator makes it (ES-D4, JH-D28): the shim reads each field
 * from JSON on stderr, and gives it null or zero otherwise (JX-D10). A family error extends it (ES-D16).
 */
public class DetailedException extends Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "The detail is wrong";

  private final String mDetail;

  private final long mCode;

  /**
   * Makes the error with the declared message.
   *
   * @param detail a field
   * @param code a primitive field
   */
  public DetailedException(String detail, long code) {
    this(detail, code, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param detail a field
   * @param code a primitive field
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public DetailedException(String detail, long code, String message, Throwable cause) {
    this(cause, message == null ? MESSAGE : message, detail, code);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param detail a field
   * @param code a primitive field
   */
  protected DetailedException(Throwable cause, String message, String detail, long code) {
    super(message);
    if (cause != null) initCause(cause);
    mDetail = detail;
    mCode = code;
  }

  /**
   * @return the detail
   */
  public String detail() {
    return mDetail;
  }

  /**
   * @return the code
   */
  public long code() {
    return mCode;
  }
}
