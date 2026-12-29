package com.diamondq.tengri.shim;

/**
 * The checked error ComponentFailed (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).
 */
public final class ComponentFailedException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */
  public static final String MESSAGE = "The component did not start, stop, restart or reconfigure";

  private final java.lang.String componentId;

  private final java.lang.String reason;

  /**
   * Makes the error with the declared message.
   *
   * @param componentId the field of the same name
   * @param reason the field of the same name
   */
  public ComponentFailedException(java.lang.String componentId, java.lang.String reason) {
    this(componentId, reason, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param componentId the field of the same name
   * @param reason the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public ComponentFailedException(java.lang.String componentId, java.lang.String reason, java.lang.@org.jspecify.annotations.Nullable String message, java.lang.@org.jspecify.annotations.Nullable Throwable cause) {
    this(cause, message == null ? MESSAGE : message, componentId, reason);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param componentId the field of the same name
   * @param reason the field of the same name
   */
  protected ComponentFailedException(java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message, java.lang.String componentId, java.lang.String reason) {
    super(message);
    if (cause != null)
      initCause(cause);
    this.componentId = componentId;
    this.reason = reason;
  }

  /**
   * @return the field componentId
   */
  public java.lang.String componentId() {
    return componentId;
  }

  /**
   * @return the field reason
   */
  public java.lang.String reason() {
    return reason;
  }
}
