package com.diamondq.tengri.schema.generator;

import com.diamondq.tengri.schema.generator.capabilities.Capabilities;
import com.diamondq.tengri.schema.generator.errors.Errors;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.RuleDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.rules.Rules;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.names.Names;
import com.diamondq.tengri.schema.generator.parameters.Parameters;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.types.TypeChecker;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.lang.model.SourceVersion;

/**
 * The generator of Java source from a schema (P-C3). It generates the enums and records that the contract declares
 * (ES-D2) with the Java types of JH-D12: <code>bool</code> is <code>boolean</code>, <code>int</code> is
 * <code>long</code>, <code>float</code> is <code>double</code>, <code>text</code> is <code>String</code>,
 * <code>bytes</code> is <code>byte[]</code>, <code>file</code> is <code>java.nio.file.Path</code> (ES-D8, JH-D13),
 * <code>[T]</code> is <code>List&lt;T&gt;</code>, <code>{text: T}</code> is
 * <code>Map&lt;String, T&gt;</code>, <code>{Name: T}</code> with an enum <code>Name</code> is
 * <code>Map&lt;Name, T&gt;</code> (ES-D22, JH-D33) and <code>T?</code> is the Java type of <code>T</code>, or with the optional style
 * <code>java.util.Optional&lt;T&gt;</code> (JH-D26). In a list, a map or an optional value the boxed type is used. The generated code names every library type in full, so a declared type
 * cannot clash with one.
 */
public final class JavaGenerator {

  /** Object methods that a record component may not be named like. */
  private static final Set<String> FORBIDDEN_COMPONENTS = Set.of("clone", "finalize", "getClass", "hashCode", "notify",
    "notifyAll", "toString", "wait");

  /** The file name of the package description (JH-D27 point 3). */
  public static final String PACKAGE_INFO = "package-info.java";

  /** The JSpecify annotation for a value that can be null (JH-D27). */
  private static final String NULLABLE = "org.jspecify.annotations.Nullable";

  private JavaGenerator() {
  }

  /**
   * Checks the schema (the names of ES-D3, then the types of ES-D2 and JH-D12) and generates one source file per
   * declared enum or record.
   *
   * @param schema the schema
   * @param javaPackage the Java package of the generated types, such as <code>com.acme.store</code>
   * @return the source files
   * @throws SchemaException if the schema breaks a rule, with the position of the fault
   * @throws IllegalArgumentException if the package is not a legal Java package name
   */
  public static List<GeneratedFile> generate(Schema schema, String javaPackage) {
    return generate(schema, javaPackage, GeneratorOptions.DEFAULTS);
  }

  /**
   * Like {@link #generate(Schema, String)}, with options (JH-D26, JH-D27). The files include a
   * <code>package-info.java</code> with <code>@NullMarked</code> unless the policy is <code>never</code>; the CLI
   * leaves out the one that the output folder already has.
   *
   * @param schema the schema
   * @param javaPackage the Java package of the generated types, such as <code>com.acme.store</code>
   * @param options the options
   * @return the source files
   * @throws SchemaException if the schema breaks a rule, with the position of the fault
   * @throws IllegalArgumentException if the package is not a legal Java package name
   */
  public static List<GeneratedFile> generate(Schema schema, String javaPackage, GeneratorOptions options) {
    java.util.Objects.requireNonNull(options, "options");
    if (!SourceVersion.isName(javaPackage))
      throw new IllegalArgumentException("'" + javaPackage + "' is not a legal Java package name");
    return generate(schema, java.util.Map.of(), options.withPackage(schema.id(), javaPackage));
  }

  /**
   * Generates the contract in the package of its namespace (JH-D45 point 3), or in the package that the options map
   * its id to, and refers to the classes of the contracts that it imports, which are not generated again (JH-D45 points
   * 1 and 4). A contract with no methods gets its types and errors and no interface (ES-D31 point 3).
   *
   * @param schema the contract to generate
   * @param imported the contracts that it imports, by id, as loaded by <code>ImportLoader</code>
   * @param options the options, with the package of a contract where it is not the default
   * @return the source files
   * @throws SchemaException if the schema breaks a rule, with the position of the fault
   */
  public static List<GeneratedFile> generate(Schema schema, java.util.Map<String, Schema> imported,
    GeneratorOptions options) {
    java.util.Objects.requireNonNull(options, "options");
    check(schema, imported);
    JavaNames names = JavaNames.of(schema, imported, options);
    String javaPackage = names.ownPackage();
    List<GeneratedFile> files = new ArrayList<>();
    for (TypeDecl type : schema.types()) {
      String body = switch (type) {
        case EnumDecl e -> enumSource(e);
        case RecordDecl r -> recordSource(r, schema, options.optionalStyle(), names);
      };
      String source = "package " + javaPackage + ";\n\n" + body;
      files.add(new GeneratedFile(javaPackage.replace('.', '/') + "/" + type.name() + ".java", source));
    }
    files.addAll(Errors.generate(schema, names, options.optionalStyle()));
    GeneratedFile methods = Parameters.generate(schema, names, options.optionalStyle());
    if (methods != null)
      files.add(methods);
    GeneratedFile capabilities = Capabilities.generate(schema, names, options.optionalStyle());
    if (capabilities != null)
      files.add(capabilities);
    // JH-D27 point 3: the package is marked @NullMarked, unless the policy is never.
    if (options.packageInfo() == GeneratorOptions.PackageInfo.AUTO)
      files.add(new GeneratedFile(javaPackage.replace('.', '/') + "/" + PACKAGE_INFO,
        "/**\n * The generated types of the contract (JH-D27): the package is null-marked, so only a value marked "
          + "with <code>@Nullable</code> can be null.\n */\n@org.jspecify.annotations.NullMarked\npackage " + javaPackage
          + ";\n"));
    return files;
  }

  /**
   * Checks a schema against the contracts that it imports: the names, the capabilities, the types (a bare name that an
   * import lists, a qualified name, <code>instance(...)</code> of an imported contract), the rules, the errors and the
   * methods (ES-D29, ES-D32, ES-D33). It writes nothing.
   *
   * @param schema the schema
   * @param imported the contracts that it imports, by id, as loaded by <code>ImportLoader</code>
   * @throws SchemaException for the first rule that the schema breaks
   */
  public static void check(Schema schema, java.util.Map<String, Schema> imported) {
    com.diamondq.tengri.schema.generator.types.TypeScope scope =
      com.diamondq.tengri.schema.generator.types.TypeScope.of(schema, imported);
    Names.check(schema);
    Capabilities.check(schema, scope);
    TypeChecker.check(schema, scope);
    Rules.check(schema, scope);
    Errors.check(schema, scope);
    Parameters.check(schema, scope);
  }

  /**
   * @param type a type as written in a schema
   * @param position where it was read
   * @return the Java type, as it is written for a record component
   * @throws SchemaException if the type is not allowed
   */
  public static String javaType(String type, Position position) {
    return javaType(type, position, OptionalStyle.NULL);
  }

  /**
   * @param type a type as written in a schema
   * @param position where it was read
   * @param style how an optional value is written (JH-D26)
   * @return the Java type, as it is written for a record component, an error field or a result
   * @throws SchemaException if the type is not allowed
   */
  public static String javaType(String type, Position position, OptionalStyle style) {
    return javaType(type, position, style, JavaNames.NONE);
  }

  /**
   * @param type a type as written in a schema
   * @param position where it was read
   * @param style how an optional value is written (JH-D26)
   * @param names the Java names of the declarations, which write an imported class in full (JH-D45 point 4)
   * @return the Java type, as it is written for a record component, an error field or a result
   * @throws SchemaException if the type is not allowed
   */
  public static String javaType(String type, Position position, OptionalStyle style, JavaNames names) {
    return javaType(TypeParser.parse(type, position), false, style, names, type, position);
  }

  /**
   * @param type a type as written in a schema
   * @param position where it was read
   * @return the Java type with the primitives boxed, as it is written for a value that can be null (ES-D7)
   * @throws SchemaException if the type is not allowed
   */
  public static String boxedJavaType(String type, Position position) {
    return boxedJavaType(type, position, OptionalStyle.NULL);
  }

  /**
   * The type of a parameter that is optional (ES-D7, JH-D26 point 3): it stays nullable in both modes, so the top
   * level of the type is the boxed type of the value and never an <code>Optional</code>; the elements of a list or a
   * map follow the style.
   *
   * @param type a type as written in a schema
   * @param position where it was read
   * @param style how an optional element is written (JH-D26)
   * @return the Java type with the primitives boxed
   * @throws SchemaException if the type is not allowed
   */
  public static String boxedJavaType(String type, Position position, OptionalStyle style) {
    return boxedJavaType(type, position, style, JavaNames.NONE);
  }

  /**
   * Like {@link #boxedJavaType(String, Position, OptionalStyle)}, with the names of the declarations (JH-D45 point 4).
   *
   * @param type a type as written in a schema
   * @param position where it was read
   * @param style how an optional element is written (JH-D26)
   * @param names the Java names of the declarations
   * @return the Java type with the primitives boxed
   * @throws SchemaException if the type is not allowed
   */
  public static String boxedJavaType(String type, Position position, OptionalStyle style, JavaNames names) {
    TypeExpr expr = TypeParser.parse(type, position);
    if (expr instanceof TypeExpr.Optional o)
      expr = o.inner();
    return nullable(javaType(expr, true, style, names, type, position));
  }

  /**
   * Marks a Java type as one that can be null (JH-D27 point 1): the JSpecify type-use annotation goes inside the name,
   * in front of the simple name (<code>java.lang.@org.jspecify.annotations.Nullable String</code>), and in front of the
   * brackets of an array (<code>byte @org.jspecify.annotations.Nullable []</code>). The annotation is written in full,
   * so a declared type cannot clash with it.
   *
   * @param type a Java type as the generator writes it
   * @return the type with the annotation
   */
  public static String nullable(String type) {
    if (type.endsWith("[]"))
      return type.substring(0, type.length() - 2) + " @" + NULLABLE + " []";
    int generic = type.indexOf('<');
    int dot = type.lastIndexOf('.', generic < 0 ? type.length() : generic);
    return type.substring(0, dot + 1) + "@" + NULLABLE + " " + type.substring(dot + 1);
  }

  /**
   * @param type a type as written in a schema
   * @param position where it was read
   * @return true if the type is written <code>T?</code>
   * @throws SchemaException if the type is not allowed
   */
  public static boolean isOptionalType(String type, Position position) {
    return TypeParser.parse(type, position) instanceof TypeExpr.Optional;
  }

  /**
   * @param style how an optional value is written
   * @return the words of the Javadoc for an optional component, field, parameter or result (JH-D26 point 4)
   */
  public static String optionalNote(OptionalStyle style) {
    return style == OptionalStyle.OPTIONAL ? "empty when absent" : "may be null";
  }

  private static String javaType(TypeExpr expr, boolean boxed, OptionalStyle style, JavaNames names, String text,
    Position position) {
    return switch (expr) {
      case TypeExpr.Primitive p -> switch (p.kind()) {
        case BOOL -> boxed ? "java.lang.Boolean" : "boolean";
        case INT -> boxed ? "java.lang.Long" : "long";
        case FLOAT -> boxed ? "java.lang.Double" : "double";
        case TEXT -> "java.lang.String";
        case BYTES -> "byte[]";
        // ES-D8, JH-D13: the file reference is a Path (a class, so the boxed type is the same), never byte[].
        case FILE -> "java.nio.file.Path";
        // ES-D23, JH-D32: an any is an Object; the compact constructor checks the tag.
        case ANY -> "java.lang.Object";
      };
      case TypeExpr.ListOf l -> "java.util.List<" + javaType(l.element(), true, style, names, text, position) + ">";
      case TypeExpr.MapOf m -> "java.util.Map<" + javaType(m.key(), true, style, names, text, position) + ", "
        + javaType(m.value(), true, style, names, text, position) + ">";
      // JH-D26 point 2: with the optional style the inner type is boxed, and an optional element is an Optional too.
      // JH-D27 point 1: in the null style the value can be null, so it is marked; an Optional is never null.
      case TypeExpr.Optional o -> style == OptionalStyle.OPTIONAL
        ? "java.util.Optional<" + javaType(o.inner(), true, style, names, text, position) + ">"
        : nullable(javaType(o.inner(), true, style, names, text, position));
      // JH-D45 point 4: an imported type is the class in the package of the contract that declares it.
      case TypeExpr.Reference r -> names.type(r, position);
      // ES-D20, JH-D31 point 1: a returned instance is the contract itself, or an imported one (ES-D32).
      case TypeExpr.Instance p -> names.contract(p, text, position);
    };
  }

  private static String enumSource(EnumDecl type) {
    Set<String> seen = new HashSet<>();
    for (String value : type.values()) {
      if (!SourceVersion.isIdentifier(value) || SourceVersion.isKeyword(value))
        throw new SchemaException(type.position(),
          "The value '" + value + "' of the enum '" + type.name() + "' is not a legal Java identifier");
      if (!seen.add(value))
        throw new SchemaException(type.position(),
          "The value '" + value + "' is repeated in the enum '" + type.name() + "'");
    }
    // ES-D34, JH-D45 point 5: a name that the enum does not have is the invalid-call error, and never valueOf.
    return "/**\n * The enum " + type.name() + " (ES-D2, JH-D12).\n */\npublic enum " + type.name() + " {\n  "
      + String.join(",\n  ", type.values()) + ";\n\n"
      + "  /**\n   * Reads a value by its name, which is case sensitive (ES-D34).\n   *\n"
      + "   * @param name the name of a value\n   * @return the value\n"
      + "   * @throws com.diamondq.tengri.TengriInvalidCallException if the enum has no value of that name; the message names\n"
      + "   *           the enum and the name\n   */\n"
      + "  public static " + type.name() + " fromName(java.lang.String name) {\n"
      + "    for (" + type.name() + " value : values())\n      if (value.name().equals(name))\n        return value;\n"
      + "    throw new com.diamondq.tengri.TengriInvalidCallException(\"The name '\" + name + \"' is not a value of the enum '"
      + type.name() + "'\");\n  }\n}\n";
  }

  private static String recordSource(RecordDecl type, Schema schema, OptionalStyle style, JavaNames names) {
    List<String> components = new ArrayList<>();
    StringBuilder notes = new StringBuilder();
    for (FieldDecl field : type.fields()) {
      if (FORBIDDEN_COMPONENTS.contains(field.name()))
        throw new SchemaException(field.position(), "The field name '" + field.name() + "' of the record '"
          + type.name() + "' cannot be a Java record component, because it is a method of Object");
      components.add(javaType(field.type(), field.position(), style, names) + " " + field.name());
      if (isOptionalType(field.type(), field.position()))
        notes.append(" * @param ").append(field.name()).append(" optional, ").append(optionalNote(style)).append("\n");
    }
    String paramDocs = notes.isEmpty() ? "" : " *\n" + notes;
    String ruleDocs = type.rules().isEmpty() ? ""
      : " *\n * <p>\n * The record has rules (ES-D15, JH-D25): the constructor raises "
        + "<code>com.diamondq.tengri.TengriInvalidCallException</code> for a value that breaks one.\n * </p>\n";
    return "/**\n * The record " + type.name() + " (ES-D2, JH-D12).\n" + ruleDocs + paramDocs + " */\npublic record "
      + type.name() + "(" + String.join(", ", components) + ") {\n" + rulesSource(type, schema) + "}\n";
  }

  /**
   * The static rule list and the compact constructor of a record with rules (JH-D25 points 1 and 2): the constructor
   * hands its components to the checker of the core API, so a rule holds wherever the record is made.
   */
  private static String rulesSource(RecordDecl type, Schema schema) {
    List<FieldDecl> anyFields = new ArrayList<>();
    for (FieldDecl field : type.fields())
      if (hasAny(TypeParser.parse(field.type(), field.position())))
        anyFields.add(field);
    if (type.rules().isEmpty() && anyFields.isEmpty())
      return "";
    StringBuilder source = new StringBuilder("\n");
    if (!anyFields.isEmpty()) {
      // ES-D23 point 4, JH-D32 point 3: the classes that the contract declares are the only records and enums an any may hold.
      List<String> classes = new ArrayList<>();
      for (TypeDecl declared : schema.types())
        classes.add(declared.name() + ".class");
      source.append("  private static final java.util.Set<java.lang.Class<?>> TENGRI_TYPES = java.util.Set.of(")
        .append(String.join(", ", classes)).append(");\n\n");
    }
    if (!type.rules().isEmpty()) {
      List<String> names = new ArrayList<>();
      for (FieldDecl field : type.fields())
        names.add(literal(field.name()));
      List<String> rules = new ArrayList<>();
      for (RuleDecl rule : type.rules()) {
        rules.add(literal(rule.name()));
        rules.add(literal(rule.expression()));
      }
      source.append("  private static final com.diamondq.tengri.RecordRules TENGRI_RULES =\n"
        + "    com.diamondq.tengri.RecordRules.of(" + literal(type.name()) + ", java.util.List.of("
        + String.join(", ", names) + "),\n      " + String.join(",\n      ", rules) + ");\n\n");
    }
    source.append("  public ").append(type.name()).append(" {\n");
    for (FieldDecl field : anyFields)
      source.append("    com.diamondq.tengri.TengriAny.checkValue(").append(field.name()).append(", ")
        .append(literal(field.type().strip())).append(", TENGRI_TYPES);\n");
    if (!type.rules().isEmpty()) {
      source.append("    java.util.Map<java.lang.String, java.lang.Object> tengri$values = new java.util.HashMap<>();\n");
      for (FieldDecl field : type.fields()) {
        String value = anyFields.contains(field) ? "com.diamondq.tengri.TengriAny.forRule(" + field.name() + ", "
          + literal(field.type().strip()) + ", TENGRI_TYPES)" : field.name();
        source.append("    tengri$values.put(").append(literal(field.name())).append(", ").append(value).append(");\n");
      }
      source.append("    TENGRI_RULES.check(tengri$values);\n");
    }
    return source.append("  }\n").toString();
  }

  /**
   * @param type a type as written in a schema
   * @param position where it was read
   * @return true if the type is, or holds in a list, a map or an optional, an <code>any</code>
   * @throws SchemaException if the type is not allowed
   */
  public static boolean hasAny(String type, Position position) {
    return hasAny(TypeParser.parse(type, position));
  }

  private static boolean hasAny(TypeExpr expr) {
    return switch (expr) {
      case TypeExpr.Primitive p -> p.kind() == TypeExpr.Kind.ANY;
      case TypeExpr.ListOf l -> hasAny(l.element());
      case TypeExpr.MapOf m -> hasAny(m.value());
      case TypeExpr.Optional o -> hasAny(o.inner());
      case TypeExpr.Reference r -> false;
      case TypeExpr.Instance p -> false;
    };
  }

  /** A Java string literal of a text. */
  public static String literal(String text) {
    StringBuilder literal = new StringBuilder("\"");
    for (char c : text.toCharArray()) {
      switch (c) {
        case '\\' -> literal.append("\\\\");
        case '"' -> literal.append("\\\"");
        case '\n' -> literal.append("\\n");
        case '\r' -> literal.append("\\r");
        case '\t' -> literal.append("\\t");
        default -> {
          if (c < 0x20)
            literal.append(String.format("\\%03o", (int) c));
          else
            literal.append(c);
        }
      }
    }
    return literal.append('"').toString();
  }
}
