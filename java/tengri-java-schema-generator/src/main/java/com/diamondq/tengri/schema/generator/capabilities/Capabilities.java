package com.diamondq.tengri.schema.generator.capabilities;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.JavaNames;
import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.RuleDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.names.Names;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.types.TypeScope;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The capabilities of a contract (ES-D5, ES-D21). A capability is a name with a single value, which is a boolean, an
 * integer, text, a list of text, an enum of the schema or a list of one, and the contract fixes the type of each
 * name. The value of an enum is the name of its value, and the typed form has the generated enum, or an unmodifiable
 * <code>List</code> of it. A capability name is lower camel
 * case like a field (ES-D3), so that it is a legal component of the generated typed form. The typed form is a Java
 * record named after the contract with the suffix <code>Capabilities</code>, with one component per capability; a
 * filter compares its components, or the records themselves, which are equal when every value is equal.
 */
public final class Capabilities {

  /** The suffix of the name of the generated typed form. */
  public static final String SUFFIX = "Capabilities";

  /** Object methods that a record component may not be named like. */
  private static final Set<String> FORBIDDEN = Set.of("clone", "finalize", "getClass", "hashCode", "notify", "toValues",
    "notifyAll", "toString", "wait");

  private Capabilities() {
  }

  /**
   * Checks the capabilities of a schema: each name is lower camel case and is declared once, and each type is one that
   * ES-D5 allows.
   *
   * @param schema the schema
   * @throws SchemaException for the first capability that is not allowed
   */
  public static void check(Schema schema) {
    check(schema, TypeScope.of(schema, Map.of()));
  }

  /**
   * Like {@link #check(Schema)}, where the enum of a capability may also be imported (ES-D33): written bare when an
   * import lists it, or as <code>Contract.Name</code>.
   *
   * @param schema the schema
   * @param scope its scope, with the contracts that it imports
   * @throws SchemaException for the first capability that is not allowed
   */
  public static void check(Schema schema, TypeScope scope) {
    Set<String> seen = new HashSet<>();
    String formName = schema.name() + SUFFIX;
    if (!schema.capabilities().isEmpty())
      for (var type : schema.types())
        if (type.name().equals(formName))
          throw new SchemaException(type.position(), "The type name '" + formName
            + "' is the name of the typed form of the capabilities of the contract (ES-D5)");
    for (CapabilityDecl capability : schema.capabilities()) {
      Names.check(Names.Kind.MEMBER, "capability", capability.name(), capability.position());
      if (FORBIDDEN.contains(capability.name()))
        throw new SchemaException(capability.position(), "The capability name '" + capability.name()
          + "' cannot be a Java record component, because it is a method of Object");
      if (!seen.add(capability.name()))
        throw new SchemaException(capability.position(),
          "The capability '" + capability.name() + "' is declared more than once");
      if (typeOf(capability).isEnum()) {
        String enumName = CapabilityType.enumName(capability.type());
        if (!(enumDecl(scope, enumName, capability.position()) instanceof EnumDecl))
          throw new SchemaException(capability.position(), "The type '" + capability.type() + "' of the capability '"
            + capability.name() + "' names '" + enumName + "', which is not an enum that the schema declares or"
            + " imports: a capability may be an enum or a list of an enum, and not a record (ES-D5, ES-D21, ES-D33)");
      }
    }
  }

  private static TypeDecl enumOf(Schema schema, String name) {
    for (TypeDecl type : schema.types())
      if (type.name().equals(name))
        return type;
    return null;
  }

  /**
   * @param schema a schema
   * @param name the name of an enum
   * @return the declaration of the enum, or null if the schema declares none of that name
   */
  public static EnumDecl enumDecl(Schema schema, String name) {
    return enumOf(schema, name) instanceof EnumDecl e ? e : null;
  }

  /**
   * @param scope the names that a schema can write
   * @param name the name of an enum as a capability writes it, bare or <code>Contract.Name</code> (ES-D33)
   * @param position where it was written
   * @return the declaration of the enum, declared or imported, or null if the name is not an enum
   * @throws SchemaException if the name is qualified with an import that the schema does not have
   */
  public static EnumDecl enumDecl(TypeScope scope, String name, Position position) {
    String[] parts = TypeScope.split(name, position);
    TypeScope.Resolved resolved = scope.resolve(parts[0], parts[1], position);
    return resolved != null && resolved.decl() instanceof EnumDecl e ? e : null;
  }

  /**
   * @param capability a declared capability
   * @return the type of its value; for an enum or a list of an enum the name is not checked against the schema here
   * @throws SchemaException if the type is not a boolean, an integer, text, a list of text, an enum or a list of an
   *         enum (ES-D5, ES-D21)
   */
  public static CapabilityType typeOf(CapabilityDecl capability) {
    CapabilityType type = CapabilityType.of(capability.type());
    if (type == null)
      throw new SchemaException(capability.position(), "The type '" + capability.type() + "' of the capability '"
        + capability.name() + "' is not allowed: a capability is a bool, an int, a text, a [text], an enum of the "
        + "schema or a list of one, and all but a list may end with '?' to be optional (ES-D5, ES-D21, ES-D26)");
    return type;
  }

  /** The Java type of an optional component: the boxed type, null when absent, or an Optional (ES-D26 point 2). */
  private static String optionalType(CapabilityType type, String enumName, OptionalStyle style) {
    String boxed = switch (type) {
      case BOOL -> "java.lang.Boolean";
      case INT -> "java.lang.Long";
      case ENUM -> enumName;
      default -> type.javaType(enumName);
    };
    return style == OptionalStyle.OPTIONAL ? "java.util.Optional<" + boxed + ">" : JavaGenerator.nullable(boxed);
  }

  /**
   * Generates the typed form of the capabilities, with an optional value that may be null.
   *
   * @param schema a schema whose capabilities were checked
   * @param javaPackage the Java package of the generated types
   * @return the source file, or null if the contract declares no capability
   */
  public static GeneratedFile generate(Schema schema, String javaPackage) {
    return generate(schema, javaPackage, OptionalStyle.NULL);
  }

  /**
   * Generates the typed form of the capabilities.
   *
   * @param schema a schema whose capabilities were checked
   * @param javaPackage the Java package of the generated types
   * @param style how an optional capability is written (JH-D26, ES-D26 point 2)
   * @return the source file, or null if the contract declares no capability
   */
  public static GeneratedFile generate(Schema schema, String javaPackage, OptionalStyle style) {
    return generate(schema, JavaNames.of(schema, Map.of(),
      GeneratorOptions.DEFAULTS.withPackage(schema.id(), javaPackage)), style);
  }

  /**
   * Generates the typed form of the capabilities, in the package of the contract, with the class of an imported enum
   * written in full (JH-D45 points 3 and 4).
   *
   * @param schema a schema whose capabilities were checked
   * @param names the Java names of the declarations of the schema
   * @param style how an optional capability is written (JH-D26, ES-D26 point 2)
   * @return the source file, or null if the contract declares no capability
   */
  public static GeneratedFile generate(Schema schema, JavaNames javaNames, OptionalStyle style) {
    if (schema.capabilities().isEmpty())
      return null;
    String javaPackage = javaNames.ownPackage();
    String name = schema.name() + SUFFIX;
    List<String> components = new ArrayList<>();
    List<String> copies = new ArrayList<>();
    List<String> names = new ArrayList<>();
    for (CapabilityDecl capability : schema.capabilities()) {
      CapabilityType type = typeOf(capability);
      String enumName = type.isEnum() ? javaNames.enumClass(CapabilityType.enumName(capability.type()), capability.position())
        : null;
      boolean optional = CapabilityType.isOptional(capability.type());
      components.add((optional ? optionalType(type, enumName, style) : type.javaType(enumName)) + " " + capability.name());
      names.add(literal(capability.name()));
      if (type == CapabilityType.TEXT_LIST || type == CapabilityType.ENUM_LIST)
        copies.add("    " + capability.name() + " = java.util.List.copyOf(" + capability.name() + ");\n");
    }
    StringBuilder source = new StringBuilder();
    source.append("package ").append(javaPackage).append(";\n\n");
    source.append("/**\n * The capabilities of the contract ").append(schema.name()).append(" (ES-D5).\n");
    if (!schema.capabilityRules().isEmpty())
      source.append(" * The rules of <code>capabilityRules</code> hold for every record (ES-D25): a value set that breaks one is\n"
        + " * refused with a <code>TengriInvalidCallException</code> that names the rule.\n");
    source.append(" */\n");
    source.append("public record ").append(name).append("(").append(String.join(", ", components)).append(") {\n");
    if (!schema.capabilityRules().isEmpty()) {
      List<String> rules = new ArrayList<>();
      for (RuleDecl rule : schema.capabilityRules()) {
        rules.add(literal(rule.name()));
        rules.add(literal(rule.expression()));
      }
      source.append("\n  private static final com.diamondq.tengri.RecordRules TENGRI_RULES =\n"
        + "    com.diamondq.tengri.RecordRules.of(" + literal(name) + ", java.util.List.of(" + String.join(", ", names)
        + "),\n      " + String.join(",\n      ", rules) + ");\n");
    }
    if (!copies.isEmpty() || !schema.capabilityRules().isEmpty()) {
      source.append("\n  /**\n   * Makes a list of text unmodifiable, so that two records with the same values are equal")
        .append(schema.capabilityRules().isEmpty() ? "" : ", and checks the rules (ES-D25)").append(".\n   */\n");
      source.append("  public ").append(name).append(" {\n");
      copies.forEach(source::append);
      if (!schema.capabilityRules().isEmpty()) {
        source.append("    java.util.Map<java.lang.String, java.lang.Object> tengri$values = new java.util.HashMap<>();\n");
        for (CapabilityDecl capability : schema.capabilities())
          source.append("    tengri$values.put(").append(literal(capability.name())).append(", ")
            .append(capability.name()).append(");\n");
        source.append("    TENGRI_RULES.check(tengri$values);\n");
      }
      source.append("  }\n");
    }
    source.append(valuesSource(schema, name, style, javaNames));
    source.append("}\n");
    return new GeneratedFile(javaPackage.replace('.', '/') + "/" + name + ".java", source.toString());
  }

  private static final String VALUE = "com.diamondq.tengri.shim.CapabilityValue";
  private static final String INVALID = "com.diamondq.tengri.TengriInvalidCallException";
  private static final String STRING = "java.lang.String";

  /** A Java string literal of a text. */
  private static String literal(String text) {
    return JavaGenerator.literal(text);
  }

  /**
   * The members that turn the typed form into the values of the wire and back (JH-D29 points 2 and 4):
   * <code>TYPES</code>, <code>toValues()</code> and the static <code>fromValues(...)</code>.
   */
  private static String valuesSource(Schema schema, String name, OptionalStyle style, JavaNames names) {
    List<String> types = new ArrayList<>();
    List<String> puts = new ArrayList<>();
    List<String> reads = new ArrayList<>();
    for (CapabilityDecl capability : schema.capabilities()) {
      CapabilityType type = typeOf(capability);
      String n = capability.name();
      boolean optional = CapabilityType.isOptional(capability.type());
      // ES-D26 point 2: an absent value is a name that is left out, so the put is guarded.
      String ref = optional && style == OptionalStyle.OPTIONAL ? n + ".get()" : n;
      types.add(literal(n) + ", " + literal(capability.type().replaceAll("\\s+", "")));
      String value = switch (type) {
        case BOOL -> "new " + VALUE + "(" + ref + ", null, null, null)";
        case INT -> "new " + VALUE + "(null, " + ref + ", null, null)";
        case TEXT -> "new " + VALUE + "(null, null, " + ref + ", null)";
        case TEXT_LIST -> "new " + VALUE + "(null, null, null, " + ref + ")";
        case ENUM -> "new " + VALUE + "(null, null, " + ref + ".name(), null)";
        case ENUM_LIST -> "new " + VALUE + "(null, null, null, " + ref + ".stream().map(java.lang.Enum::name).toList())";
      };
      String put = "tengri$map.put(" + literal(n) + ", " + value + ");\n";
      puts.add(!optional ? "    " + put : "    if (" + (style == OptionalStyle.OPTIONAL ? n + ".isPresent()" : n + " != null")
        + ")\n      " + put);
      String enumName = type.isEnum() ? names.enumClass(CapabilityType.enumName(capability.type()), capability.position())
        : null;
      String read = switch (type) {
        case BOOL -> "tengri$value(values, " + literal(n) + ", \"bool\").flag()";
        case INT -> "tengri$value(values, " + literal(n) + ", \"int\").number()";
        case TEXT -> "tengri$value(values, " + literal(n) + ", \"text\").text()";
        case TEXT_LIST -> "tengri$texts(values, " + literal(n) + ")";
        case ENUM -> "tengri$enum(" + enumName + ".class, " + literal(n) + ", tengri$value(values, " + literal(n)
          + ", \"text\").text())";
        case ENUM_LIST -> "tengri$enums(" + enumName + ".class, " + literal(n) + ", tengri$texts(values, "
          + literal(n) + "))";
      };
      if (optional) {
        String absent = "values == null || values.get(" + literal(n) + ") == null";
        read = style == OptionalStyle.OPTIONAL ? "(" + absent + ") ? java.util.Optional.empty() : java.util.Optional.of("
          + read + ")" : "(" + absent + ") ? null : " + read;
      }
      reads.add(read);
    }
    StringBuilder s = new StringBuilder();
    s.append("\n  /** The type of each capability as the schema writes it (JH-D29): <code>bool</code>, <code>int</code>, ")
      .append("<code>text</code>, <code>[text]</code>, the name of an enum or <code>[Enum]</code>. */\n");
    s.append("  public static final java.util.Map<").append(STRING).append(", ").append(STRING).append("> TYPES =\n")
      .append("    java.util.Map.of(").append(String.join(", ", types)).append(");\n");
    s.append("\n  /**\n   * @return the values of the wire (ES-D13): an enum is the text of its name, and a list of an enum is the texts\n")
      .append("   */\n  public java.util.Map<").append(STRING).append(", ").append(VALUE).append("> toValues() {\n")
      .append("    java.util.Map<").append(STRING).append(", ").append(VALUE)
      .append("> tengri$map = new java.util.LinkedHashMap<>();\n");
    puts.forEach(s::append);
    s.append("    return java.util.Collections.unmodifiableMap(tengri$map);\n  }\n");
    s.append("\n  /**\n   * The reverse of {@link #toValues()}. A name that is in the map and not in the contract is ignored, such as ")
      .append("<code>componentId</code>.\n   *\n   * @param values the values of the wire\n   * @return the typed form\n")
      .append("   * @throws ").append(INVALID).append(" if a capability is missing or its value has the wrong type, or ")
      .append("a name is not a value of the enum\n   */\n  public static ").append(name)
      .append(" fromValues(java.util.Map<").append(STRING).append(", ").append(VALUE).append("> values) {\n")
      .append("    return new ").append(name).append("(").append(String.join(",\n      ", reads)).append(");\n  }\n");
    s.append("\n  private static ").append(VALUE).append(" tengri$value(java.util.Map<").append(STRING).append(", ")
      .append(VALUE).append("> values, ").append(STRING).append(" name, ").append(STRING).append(" kind) {\n")
      .append("    ").append(VALUE).append(" value = values == null ? null : values.get(name);\n")
      .append("    if (value == null)\n      throw new ").append(INVALID)
      .append("(\"The capability '\" + name + \"' is missing\");\n")
      .append("    int set = (value.flag() != null ? 1 : 0) + (value.number() != null ? 1 : 0) + (value.text() != null ? 1 : 0)\n")
      .append("      + (value.texts() != null ? 1 : 0);\n")
      .append("    boolean fits = switch (kind) {\n      case \"bool\" -> value.flag() != null;\n")
      .append("      case \"int\" -> value.number() != null;\n      case \"text\" -> value.text() != null;\n")
      .append("      default -> value.texts() != null;\n    };\n")
      .append("    if (set != 1 || !fits)\n      throw new ").append(INVALID)
      .append("(\"The capability '\" + name + \"' must have a value of the type '\" + kind + \"'\");\n")
      .append("    return value;\n  }\n");
    s.append("\n  private static java.util.List<").append(STRING).append("> tengri$texts(java.util.Map<").append(STRING)
      .append(", ").append(VALUE).append("> values, ").append(STRING).append(" name) {\n")
      .append("    java.util.List<").append(STRING).append("> texts = tengri$value(values, name, \"texts\").texts();\n")
      .append("    if (texts.stream().anyMatch(java.util.Objects::isNull))\n      throw new ").append(INVALID)
      .append("(\"The capability '\" + name + \"' has an element that is not text\");\n    return texts;\n  }\n");
    // ES-D34: a name that the enum does not have is the invalid-call error, found by the name and never by valueOf.
    s.append("\n  private static <E extends java.lang.Enum<E>> E tengri$enum(java.lang.Class<E> type, ").append(STRING)
      .append(" name, ").append(STRING).append(" text) {\n")
      .append("    for (E value : type.getEnumConstants())\n      if (value.name().equals(text))\n        return value;\n")
      .append("    throw new ").append(INVALID)
      .append("(\"The value '\" + text + \"' of the capability '\" + name + \"' is not a value of the enum '\"\n")
      .append("      + type.getSimpleName() + \"'\");\n  }\n");
    s.append("\n  private static <E extends java.lang.Enum<E>> java.util.List<E> tengri$enums(java.lang.Class<E> type, ")
      .append(STRING).append(" name, java.util.List<").append(STRING).append("> texts) {\n")
      .append("    java.util.List<E> result = new java.util.ArrayList<>();\n")
      .append("    for (").append(STRING).append(" text : texts)\n      result.add(tengri$enum(type, name, text));\n")
      .append("    return result;\n  }\n");
    return s.toString();
  }
}
