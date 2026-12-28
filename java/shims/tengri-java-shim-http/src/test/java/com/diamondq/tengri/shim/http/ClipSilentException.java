package com.diamondq.tengri.shim.http;

/**
 * A checked error with one field, as the schema generator makes it (ES-D4, JH-D28).
 */
public final class ClipSilentException extends Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error. */
  public static final String MESSAGE = "The clip is silent (declared)";

  private final String clipId;

  /**
   * Makes the error with the declared message.
   *
   * @param clipId the field of the same name
   */
  public ClipSilentException(String clipId) {
    this(clipId, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param clipId the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public ClipSilentException(String clipId, String message, Throwable cause) {
    this(cause, message == null ? MESSAGE : message, clipId);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param clipId the field of the same name
   */
  protected ClipSilentException(Throwable cause, String message, String clipId) {
    super(message);
    if (cause != null) initCause(cause);
    this.clipId = clipId;
  }

  /**
   * @return the field clipId
   */
  public String clipId() {
    return clipId;
  }
}
