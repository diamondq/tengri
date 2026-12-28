package com.diamondq.tengri.shim;

/**
 * The checked error PluginFailed (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).
 */
public final class PluginFailedException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */
  public static final String MESSAGE = "The plugin did not start, stop, restart or reconfigure";

  private final java.lang.String pluginId;

  private final java.lang.String reason;

  /**
   * Makes the error with the declared message.
   *
   * @param pluginId the field of the same name
   * @param reason the field of the same name
   */
  public PluginFailedException(java.lang.String pluginId, java.lang.String reason) {
    this(pluginId, reason, (String) null, (Throwable) null);
  }

  /**
   * Makes the error with a message and a cause.
   *
   * @param pluginId the field of the same name
   * @param reason the field of the same name
   * @param message the message of this occurrence, or null for the declared message
   * @param cause the cause, or null for none
   */
  public PluginFailedException(java.lang.String pluginId, java.lang.String reason, java.lang.@org.jspecify.annotations.Nullable String message, java.lang.@org.jspecify.annotations.Nullable Throwable cause) {
    this(cause, message == null ? MESSAGE : message, pluginId, reason);
  }

  /**
   * Passes the message and the cause up to the base, and makes the error.
   *
   * @param cause the cause, or null for none
   * @param message the message
   * @param pluginId the field of the same name
   * @param reason the field of the same name
   */
  protected PluginFailedException(java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message, java.lang.String pluginId, java.lang.String reason) {
    super(message);
    if (cause != null)
      initCause(cause);
    this.pluginId = pluginId;
    this.reason = reason;
  }

  /**
   * @return the field pluginId
   */
  public java.lang.String pluginId() {
    return pluginId;
  }

  /**
   * @return the field reason
   */
  public java.lang.String reason() {
    return reason;
  }
}
