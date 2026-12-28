package com.diamondq.tengri.shim;

/**
 * The checked error PluginInstanceNotFound (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).
 */
public final class PluginInstanceNotFoundException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */
  public static final String MESSAGE = "The shim does not know the plugin instance";

  private final java.lang.String instanceId;

  /**
   * Makes the error with the declared message.
   *
   * @param instanceId the field of the same name
   */
  public PluginInstanceNotFoundException(java.lang.String instanceId) {
    this(instanceId, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param instanceId the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public PluginInstanceNotFoundException(java.lang.String instanceId, java.lang.@org.jspecify.annotations.Nullable String message, java.lang.@org.jspecify.annotations.Nullable Throwable cause) {
    this(cause, message == null ? MESSAGE : message, instanceId);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param instanceId the field of the same name
   */
  protected PluginInstanceNotFoundException(java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message, java.lang.String instanceId) {
    super(message);
    if (cause != null)
      initCause(cause);
    this.instanceId = instanceId;
  }

  /**
   * @return the field instanceId
   */
  public java.lang.String instanceId() {
    return instanceId;
  }
}
