package com.diamondq.tengri.shim;

/**
 * The checked error PluginFailed (ES-D4, JH-D7).
 */
public final class PluginFailedException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  private final java.lang.String pluginId;

  private final java.lang.String reason;

  /**
   * Makes the error with the declared message.
   *
   * @param pluginId the field of the same name
   * @param reason the field of the same name
   */
  public PluginFailedException(java.lang.String pluginId, java.lang.String reason) {
    super("The plugin did not start, stop, restart or reconfigure");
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
