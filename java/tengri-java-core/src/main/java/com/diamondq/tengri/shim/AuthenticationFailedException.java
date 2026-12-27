package com.diamondq.tengri.shim;

/**
 * The unchecked error AuthenticationFailed (ES-D4, JH-D7).
 */
public final class AuthenticationFailedException extends java.lang.RuntimeException {

  private static final long serialVersionUID = 1L;

  private final java.lang.String pluginId;

  /**
   * Makes the error with the declared message.
   *
   * @param pluginId the field of the same name
   */
  public AuthenticationFailedException(java.lang.String pluginId) {
    super("The shim could not authenticate to the plugin");
    this.pluginId = pluginId;
  }

  /**
   * @return the field pluginId
   */
  public java.lang.String pluginId() {
    return pluginId;
  }
}
