package com.diamondq.tengri.configuration;

/**
 * The enum RequesterKind (ES-D2, JH-D12).
 */
public enum RequesterKind {
  shim,
  component;

  /**
   * Reads a value by its name, which is case sensitive (ES-D34).
   *
   * @param name the name of a value
   * @return the value
   * @throws com.diamondq.tengri.TengriInvalidCallException if the enum has no value of that name; the message names
   *           the enum and the name
   */
  public static RequesterKind fromName(java.lang.String name) {
    for (RequesterKind value : values())
      if (value.name().equals(name))
        return value;
    throw new com.diamondq.tengri.TengriInvalidCallException("The name '" + name + "' is not a value of the enum 'RequesterKind'");
  }
}
