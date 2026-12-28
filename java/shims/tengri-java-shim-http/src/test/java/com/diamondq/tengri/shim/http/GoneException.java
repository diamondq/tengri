package com.diamondq.tengri.shim.http;

/**
 * A checked error that extends NotFound (ES-D16), as the schema generator makes it.
 */
public final class GoneException extends NotFoundException {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "Gone";

  /**
   * Makes the error with the declared message.
   *
   * @param id the field of the same name
   * @param code the field of the same name
   * @param retry the field of the same name
   */
  public GoneException(String id, long code, boolean retry) {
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
  public GoneException(String id, long code, boolean retry, String message, Throwable cause) {
    super(cause, message == null ? MESSAGE : message, id, code, retry);
  }
}
