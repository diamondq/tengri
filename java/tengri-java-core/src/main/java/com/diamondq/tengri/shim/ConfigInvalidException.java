package com.diamondq.tengri.shim;

/**
 * The checked error ConfigInvalid (ES-D4, JH-D7).
 */
public final class ConfigInvalidException extends java.lang.Exception {

  private static final long serialVersionUID = 1L;

  private final java.lang.String entry;

  private final java.lang.String reason;

  /**
   * Makes the error with the declared message.
   *
   * @param entry the field of the same name
   * @param reason the field of the same name
   */
  public ConfigInvalidException(java.lang.String entry, java.lang.String reason) {
    super("A config value is not valid");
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
