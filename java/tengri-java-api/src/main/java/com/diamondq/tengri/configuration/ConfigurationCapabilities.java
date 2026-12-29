package com.diamondq.tengri.configuration;

/**
 * The capabilities of the interface Configuration (ES-D5).
 */
public record ConfigurationCapabilities(long priority) {

  /** The type of each capability as the schema writes it (JH-D29): <code>bool</code>, <code>int</code>, <code>text</code>, <code>[text]</code>, the name of an enum or <code>[Enum]</code>. */
  public static final java.util.Map<java.lang.String, java.lang.String> TYPES =
    java.util.Map.of("priority", "int");

  /**
   * @return the values of the wire (ES-D13): an enum is the text of its name, and a list of an enum is the texts
   */
  public java.util.Map<java.lang.String, com.diamondq.tengri.shim.CapabilityValue> toValues() {
    java.util.Map<java.lang.String, com.diamondq.tengri.shim.CapabilityValue> tengri$map = new java.util.LinkedHashMap<>();
    tengri$map.put("priority", new com.diamondq.tengri.shim.CapabilityValue(null, priority, null, null));
    return java.util.Collections.unmodifiableMap(tengri$map);
  }

  /**
   * The reverse of {@link #toValues()}. A name that is in the map and not in the interface is ignored, such as <code>pluginId</code>.
   *
   * @param values the values of the wire
   * @return the typed form
   * @throws com.diamondq.tengri.TengriInvalidCallException if a capability is missing or its value has the wrong type, or a name is not a value of the enum
   */
  public static ConfigurationCapabilities fromValues(java.util.Map<java.lang.String, com.diamondq.tengri.shim.CapabilityValue> values) {
    return new ConfigurationCapabilities(tengri$value(values, "priority", "int").number());
  }

  private static com.diamondq.tengri.shim.CapabilityValue tengri$value(java.util.Map<java.lang.String, com.diamondq.tengri.shim.CapabilityValue> values, java.lang.String name, java.lang.String kind) {
    com.diamondq.tengri.shim.CapabilityValue value = values == null ? null : values.get(name);
    if (value == null)
      throw new com.diamondq.tengri.TengriInvalidCallException("The capability '" + name + "' is missing");
    int set = (value.flag() != null ? 1 : 0) + (value.number() != null ? 1 : 0) + (value.text() != null ? 1 : 0)
      + (value.texts() != null ? 1 : 0);
    boolean fits = switch (kind) {
      case "bool" -> value.flag() != null;
      case "int" -> value.number() != null;
      case "text" -> value.text() != null;
      default -> value.texts() != null;
    };
    if (set != 1 || !fits)
      throw new com.diamondq.tengri.TengriInvalidCallException("The capability '" + name + "' must have a value of the type '" + kind + "'");
    return value;
  }

  private static java.util.List<java.lang.String> tengri$texts(java.util.Map<java.lang.String, com.diamondq.tengri.shim.CapabilityValue> values, java.lang.String name) {
    java.util.List<java.lang.String> texts = tengri$value(values, name, "texts").texts();
    if (texts.stream().anyMatch(java.util.Objects::isNull))
      throw new com.diamondq.tengri.TengriInvalidCallException("The capability '" + name + "' has an element that is not text");
    return texts;
  }

  private static <E extends java.lang.Enum<E>> E tengri$enum(java.lang.Class<E> type, java.lang.String name, java.lang.String text) {
    try {
      return java.lang.Enum.valueOf(type, text);
    }
    catch (java.lang.IllegalArgumentException e) {
      throw new com.diamondq.tengri.TengriInvalidCallException("The value '" + text + "' of the capability '" + name + "' is not a value of the enum '"
        + type.getSimpleName() + "'");
    }
  }

  private static <E extends java.lang.Enum<E>> java.util.List<E> tengri$enums(java.lang.Class<E> type, java.lang.String name, java.util.List<java.lang.String> texts) {
    java.util.List<E> result = new java.util.ArrayList<>();
    for (java.lang.String text : texts)
      result.add(tengri$enum(type, name, text));
    return result;
  }
}
