package com.diamondq.tengri.shim.http;

/**
 * A checked error with fields, as the schema generator makes it (ES-D4, JH-D28): a declared message, a constructor with
 * a message and a cause, and a protected one for the errors that extend it.
 */
public class NotFoundException extends Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "Not found";

  private final String id;

  private final long code;

  private final boolean retry;

  /**
   * Makes the error with the declared message.
   *
   * @param id the field of the same name
   * @param code the field of the same name
   * @param retry the field of the same name
   */
  public NotFoundException(String id, long code, boolean retry) {
    this(id, code, retry, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param id the field of the same name
   * @param code the field of the same name
   * @param retry the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public NotFoundException(String id, long code, boolean retry, String message, Throwable cause) {
    this(cause, message == null ? MESSAGE : message, id, code, retry);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param id the field of the same name
   * @param code the field of the same name
   * @param retry the field of the same name
   */
  protected NotFoundException(Throwable cause, String message, String id, long code, boolean retry) {
    super(message);
    if (cause != null) initCause(cause);
    this.id = id;
    this.code = code;
    this.retry = retry;
  }

  /**
   * @return the field id
   */
  public String id() {
    return id;
  }

  /**
   * @return the field code
   */
  public long code() {
    return code;
  }

  /**
   * @return the field retry
   */
  public boolean retry() {
    return retry;
  }
}
