package com.diamondq.tengri.schema.generator;

import java.util.Objects;

/**
 * The options of the generator (JH-D26). With {@link #DEFAULTS} the output is the same as before the options existed.
 *
 * @param optionalStyle how an optional value <code>T?</code> is written (JH-D26)
 * @param packageInfo whether a <code>package-info.java</code> is generated (JH-D27)
 */
public record GeneratorOptions(OptionalStyle optionalStyle, PackageInfo packageInfo) {

  /** The options with which the output is the same as before the options existed. */
  public static final GeneratorOptions DEFAULTS = new GeneratorOptions(OptionalStyle.NULL, PackageInfo.AUTO);

  /** How an optional value is written. */
  public enum OptionalStyle {
    /** An optional value is the Java type of <code>T</code>, which may be null (the flag value <code>null</code>). */
    NULL,
    /** An optional value is a <code>java.util.Optional</code> (the flag value <code>optional</code>). */
    OPTIONAL;

    /**
     * @param value the flag value, <code>null</code> or <code>optional</code>
     * @return the style
     * @throws IllegalArgumentException if the value is not allowed
     */
    public static OptionalStyle parse(String value) {
      return switch (value) {
        case "null" -> NULL;
        case "optional" -> OPTIONAL;
        default -> throw new IllegalArgumentException(
          "'" + value + "' is not allowed for --optional; use null or optional");
      };
    }
  }

  /** The package-info policy. */
  public enum PackageInfo {
    /** A <code>package-info.java</code> is generated unless the output folder has one (the flag value <code>auto</code>). */
    AUTO,
    /** No <code>package-info.java</code> is generated (the flag value <code>never</code>). */
    NEVER;

    /**
     * @param value the flag value, <code>auto</code> or <code>never</code>
     * @return the policy
     * @throws IllegalArgumentException if the value is not allowed
     */
    public static PackageInfo parse(String value) {
      return switch (value) {
        case "auto" -> AUTO;
        case "never" -> NEVER;
        default -> throw new IllegalArgumentException(
          "'" + value + "' is not allowed for --package-info; use auto or never");
      };
    }
  }

  public GeneratorOptions {
    Objects.requireNonNull(optionalStyle, "optionalStyle");
    Objects.requireNonNull(packageInfo, "packageInfo");
  }
}
