package com.diamondq.tengri.schema.generator;

import com.diamondq.tengri.schema.generator.model.Schema;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.lang.model.SourceVersion;

/**
 * The options of the generator (JH-D26). With {@link #DEFAULTS} the output is the same as before the options existed.
 *
 * @param optionalStyle how an optional value <code>T?</code> is written (JH-D26)
 * @param packageInfo whether a <code>package-info.java</code> is generated (JH-D27)
 * @param packages the Java package of a contract, by the id of the contract (JH-D45 point 3); a contract that is not in
 *          the map has the package of its namespace, a period and its name in lower case
 */
public record GeneratorOptions(OptionalStyle optionalStyle, PackageInfo packageInfo, Map<String, String> packages) {

  /** The options with which the output is the same as before the options existed. */
  public static final GeneratorOptions DEFAULTS = new GeneratorOptions(OptionalStyle.NULL, PackageInfo.AUTO);

  /**
   * Options with the default package of every contract.
   *
   * @param optionalStyle how an optional value is written
   * @param packageInfo whether a <code>package-info.java</code> is generated
   */
  public GeneratorOptions(OptionalStyle optionalStyle, PackageInfo packageInfo) {
    this(optionalStyle, packageInfo, Map.of());
  }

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
    Objects.requireNonNull(packages, "packages");
    packages.forEach((id, javaPackage) -> {
      if (!SourceVersion.isName(javaPackage))
        throw new IllegalArgumentException("'" + javaPackage + "' is not a legal Java package name");
    });
    packages = Map.copyOf(packages);
  }

  /**
   * @param contractId the id of a contract (ES-D30)
   * @param javaPackage the Java package that it is generated in, or that its classes are found in when it is imported
   * @return the options with that package for that contract
   * @throws IllegalArgumentException if the package is not a legal Java package name
   */
  public GeneratorOptions withPackage(String contractId, String javaPackage) {
    Map<String, String> all = new LinkedHashMap<>(packages);
    all.put(contractId, javaPackage);
    return new GeneratorOptions(optionalStyle, packageInfo, all);
  }

  /**
   * The Java package of a contract (JH-D45 point 3): the one that the options map its id to, and otherwise the
   * namespace, a period and the name of the contract in lower case, such as <code>com.diamondq.tengri.shim</code>. It
   * does not change the id of the contract (ES-D30 point 2).
   *
   * @param contract a contract, the one to generate or an imported one
   * @return its Java package
   */
  public String packageOf(Schema contract) {
    String mapped = packages.get(contract.id());
    return mapped != null ? mapped : contract.namespace() + "." + contract.name().toLowerCase(Locale.ROOT);
  }
}
