package com.diamondq.tengri.schema.generator.capabilities;

import java.util.regex.Pattern;

/**
 * The type of the single value of a capability (ES-D5, ES-D21): a boolean, an integer, text, a list of text, an enum
 * of the schema or a list of an enum of the schema.
 */
public enum CapabilityType {
  /** A boolean, written <code>bool</code>. */
  BOOL("bool", "boolean"),
  /** An integer, written <code>int</code> (a 64-bit integer, JH-D12). */
  INT("int", "long"),
  /** Text, written <code>text</code>. */
  TEXT("text", "java.lang.String"),
  /** A list of text, written <code>[text]</code>. */
  TEXT_LIST("[text]", "java.util.List<java.lang.String>"),
  /** The name of a value of an enum of the schema, written as the enum (ES-D21). */
  ENUM("an enum", "%s"),
  /** A list of the names of values of an enum of the schema, written <code>[Enum]</code> (ES-D21). */
  ENUM_LIST("a list of an enum", "java.util.List<%s>");

  private static final Pattern ENUM_NAME = Pattern.compile("([A-Z][A-Za-z0-9]*\\.)?[A-Z][A-Za-z0-9]*");

  private final String written;
  private final String javaType;

  CapabilityType(String written, String javaType) {
    this.written = written;
    this.javaType = javaType;
  }

  /**
   * @return the type as it is written in a schema (for an enum, a description of it)
   */
  public String written() {
    return written;
  }

  /**
   * @param enumName the name of the enum, which only {@link #ENUM} and {@link #ENUM_LIST} use
   * @return the Java type of the value in the generated typed form
   */
  public String javaType(String enumName) {
    return javaType.formatted(enumName);
  }

  /**
   * @return true for an enum or a list of an enum
   */
  public boolean isEnum() {
    return this == ENUM || this == ENUM_LIST;
  }

  /**
   * @param text a type as written in a schema
   * @return the capability type, or null if ES-D5 and ES-D21 do not allow it. The name in an enum type is not checked
   *         against the schema here
   */
  public static CapabilityType of(String text) {
    String trimmed = text.replaceAll("\\s+", "");
    // ES-D26 point 1: an optional capability is the type with '?', and a list is not optional.
    if (trimmed.endsWith("?")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
      if (trimmed.endsWith("?") || trimmed.startsWith("["))
        return null;
    }
    for (CapabilityType type : values())
      if (!type.isEnum() && type.written.equals(trimmed))
        return type;
    if (ENUM_NAME.matcher(trimmed).matches())
      return ENUM;
    if (trimmed.startsWith("[") && trimmed.endsWith("]") && ENUM_NAME.matcher(trimmed.substring(1, trimmed.length() - 1)).matches())
      return ENUM_LIST;
    return null;
  }

  /**
   * @param text a capability type as written in a schema
   * @return true if it ends with <code>?</code>, so that the capability is optional (ES-D26)
   */
  public static boolean isOptional(String text) {
    return text.replaceAll("\\s+", "").endsWith("?");
  }

  /**
   * @param text a type as written in a schema, whose {@link #of(String)} is an enum type
   * @return the name of the enum in it
   */
  public static String enumName(String text) {
    String trimmed = text.replaceAll("\\s+", "");
    if (trimmed.endsWith("?"))
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    return trimmed.startsWith("[") ? trimmed.substring(1, trimmed.length() - 1) : trimmed;
  }
}
