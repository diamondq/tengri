package com.diamondq.tengri.common;

/**
 * The enum ConfigEntryKind (ES-D2, JH-D12).
 */
public enum ConfigEntryKind {
  flag,
  number,
  text,
  texts,
  instance,
  decimal;

  /**
   * Reads a value by its name, which is case sensitive (ES-D34).
   *
   * @param name the name of a value
   * @return the value
   * @throws com.diamondq.tengri.TengriInvalidCallException if the enum has no value of that name; the message names
   *           the enum and the name
   */
  public static ConfigEntryKind fromName(java.lang.String name) {
    for (ConfigEntryKind value : values())
      if (value.name().equals(name))
        return value;
    throw new com.diamondq.tengri.TengriInvalidCallException("The name '" + name + "' is not a value of the enum 'ConfigEntryKind'");
  }
}
