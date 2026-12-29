package com.diamondq.tengri.shim;

/**
 * The unchecked error ShimNotConfigured (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).
 */
public final class ShimNotConfiguredException extends java.lang.RuntimeException {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */
  public static final String MESSAGE = "The shim has not been configured";

  /**
   * Makes the error with the declared message.
   *
   */
  public ShimNotConfiguredException() {
    this((String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public ShimNotConfiguredException(java.lang.@org.jspecify.annotations.Nullable String message, java.lang.@org.jspecify.annotations.Nullable Throwable cause) {
    this(cause, message == null ? MESSAGE : message);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   */
  protected ShimNotConfiguredException(java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message) {
    super(message);
    if (cause != null)
      initCause(cause);
  }
}
