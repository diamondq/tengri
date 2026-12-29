package com.diamondq.tengri.shim;

/**
 * The record CapabilityValue (ES-D2, JH-D12).
 *
 * <p>
 * The record has rules (ES-D15, JH-D25): the constructor raises <code>com.diamondq.tengri.TengriInvalidCallException</code> for a value that breaks one.
 * </p>
 *
 * @param flag optional, may be null
 * @param number optional, may be null
 * @param text optional, may be null
 * @param texts optional, may be null
 */
public record CapabilityValue(java.lang.@org.jspecify.annotations.Nullable Boolean flag, java.lang.@org.jspecify.annotations.Nullable Long number, java.lang.@org.jspecify.annotations.Nullable String text, java.util.@org.jspecify.annotations.Nullable List<java.lang.String> texts) {

  private static final com.diamondq.tengri.RecordRules TENGRI_RULES =
    com.diamondq.tengri.RecordRules.of("CapabilityValue", java.util.List.of("flag", "number", "text", "texts"),
      "exactlyOne",
      "[has(flag), has(number), has(text), has(texts)].filter(x, x).size() == 1");

  public CapabilityValue {
    java.util.Map<java.lang.String, java.lang.Object> tengri$values = new java.util.HashMap<>();
    tengri$values.put("flag", flag);
    tengri$values.put("number", number);
    tengri$values.put("text", text);
    tengri$values.put("texts", texts);
    TENGRI_RULES.check(tengri$values);
  }
}
