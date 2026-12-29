package com.diamondq.tengri.shim;

/**
 * The unchecked error AuthenticationFailed (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).
 */
public final class AuthenticationFailedException extends java.lang.RuntimeException {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */
  public static final String MESSAGE = "The shim could not authenticate to the component";

  private final java.lang.String componentId;

  /**
   * Makes the error with the declared message.
   *
   * @param componentId the field of the same name
   */
  public AuthenticationFailedException(java.lang.String componentId) {
    this(componentId, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param componentId the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public AuthenticationFailedException(java.lang.String componentId, java.lang.@org.jspecify.annotations.Nullable String message, java.lang.@org.jspecify.annotations.Nullable Throwable cause) {
    this(cause, message == null ? MESSAGE : message, componentId);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param componentId the field of the same name
   */
  protected AuthenticationFailedException(java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message, java.lang.String componentId) {
    super(message);
    if (cause != null)
      initCause(cause);
    this.componentId = componentId;
  }

  /**
   * @return the field componentId
   */
  public java.lang.String componentId() {
    return componentId;
  }
}
