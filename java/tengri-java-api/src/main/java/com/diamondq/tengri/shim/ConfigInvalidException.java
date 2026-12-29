package com.diamondq.tengri.shim;

/**
 * The checked error ConfigInvalid (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).
 */
public final class ConfigInvalidException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */
  public static final String MESSAGE = "A config value is not valid";

  private final java.lang.String entry;

  private final java.lang.String reason;

  /**
   * Makes the error with the declared message.
   *
   * @param entry the field of the same name
   * @param reason the field of the same name
   */
  public ConfigInvalidException(java.lang.String entry, java.lang.String reason) {
    this(entry, reason, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param entry the field of the same name
   * @param reason the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public ConfigInvalidException(java.lang.String entry, java.lang.String reason, java.lang.@org.jspecify.annotations.Nullable String message, java.lang.@org.jspecify.annotations.Nullable Throwable cause) {
    this(cause, message == null ? MESSAGE : message, entry, reason);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param entry the field of the same name
   * @param reason the field of the same name
   */
  protected ConfigInvalidException(java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message, java.lang.String entry, java.lang.String reason) {
    super(message);
    if (cause != null)
      initCause(cause);
    this.entry = entry;
    this.reason = reason;
  }

  /**
   * @return the field entry
   */
  public java.lang.String entry() {
    return entry;
  }

  /**
   * @return the field reason
   */
  public java.lang.String reason() {
    return reason;
  }
}
