package com.diamondq.tengri.schema.generator.capabilities;

/**
 * The type of the single value of a capability (ES-D5): a boolean, an integer, text or a list of text.
 */
public enum CapabilityType {
  /** A boolean, written <code>bool</code>. */
  BOOL("bool", "boolean"),
  /** An integer, written <code>int</code> (a 64-bit integer, JH-D12). */
  INT("int", "long"),
  /** Text, written <code>text</code>. */
  TEXT("text", "java.lang.String"),
  /** A list of text, written <code>[text]</code>. */
  TEXT_LIST("[text]", "java.util.List<java.lang.String>");

  private final String written;
  private final String javaType;

  CapabilityType(String written, String javaType) {
    this.written = written;
    this.javaType = javaType;
  }

  /**
   * @return the type as it is written in a schema
   */
  public String written() {
    return written;
  }

  /**
   * @return the Java type of the value in the generated typed form
   */
  public String javaType() {
    return javaType;
  }

  /**
   * @param text a type as written in a schema
   * @return the capability type, or null if ES-D5 does not allow it
   */
  public static CapabilityType of(String text) {
    String trimmed = text.replaceAll("\\s+", "");
    for (CapabilityType type : values())
      if (type.written.equals(trimmed))
        return type;
    return null;
  }
}
