package com.diamondq.tengri.schema.generator.parameters;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.capabilities.Capabilities;
import com.diamondq.tengri.schema.generator.errors.Errors;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.MethodOutput;
import com.diamondq.tengri.schema.generator.model.ParameterDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The parameters of the methods of an interface (ES-D7). A method has named parameters in a fixed order, the order in
 * which the schema writes them. A parameter may be optional, and is then null when absent, so its Java type is the
 * boxed type (<code>java.lang.Long</code> for an optional <code>int</code>). The schema has no default values: a
 * parameter that gives one is refused when the schema is read.
 *
 * <p>
 * The generated Java interface is named after the interface of the schema and has one method per declared method, with
 * the parameters in the declared order, the result type (<code>void</code> when the method has no output) and the
 * <code>throws</code> clause of the declared errors that the method lists (ES-D4, JH-D7).
 * </p>
 */
public final class Parameters {

  /** Methods of Object that a method of the interface may not be named like. */
  private static final Set<String> FORBIDDEN_METHODS = Set.of("clone", "finalize", "getClass", "hashCode", "notify",
    "notifyAll", "toString", "wait", "equals");

  private Parameters() {
  }

  /**
   * Checks the methods and the parameters of a schema: a parameter name is used once in a method, a method is not
   * named like a method of Object, and the interface does not share its name with a declared type.
   *
   * @param schema the schema
   * @throws SchemaException for the first method or parameter that is not allowed
   */
  public static void check(Schema schema) {
    if (!schema.methods().isEmpty())
      for (TypeDecl type : schema.types())
        if (type.name().equals(schema.name()))
          throw new SchemaException(type.position(), "The type name '" + type.name()
            + "' is the name of the interface, whose generated Java interface has the methods (ES-D7)");
    // JH-D30 point 3: two overloads whose Java signatures are the same after erasure cannot both be generated.
    java.util.Map<String, String> erased = new java.util.HashMap<>();
    for (MethodDecl method : schema.methods()) {
      String signature = method.presentedName() + "(" + String.join(",", method.parameters().stream()
        .map(Parameters::erasure).toList()) + ")";
      String first = erased.putIfAbsent(signature, method.name());
      if (first != null)
        throw new SchemaException(method.position(), "The methods '" + first + "' and '" + method.name()
          + "' have the same Java signature '" + signature + "' after erasure (JH-D30, ES-D19)");
    }
    // ES-D18 point 3: the name capabilities is reserved, also for a schema that was not read from YAML.
    for (MethodDecl method : schema.methods())
      if (method.name().equals("capabilities") || method.presentedName().equals("capabilities"))
        throw new SchemaException(method.position(), "The method name 'capabilities' is reserved for the "
          + "capabilities of an instance (ES-D18)");
    if (schema.instanceCapabilities() && schema.capabilities().isEmpty())
      throw new SchemaException(schema.position(),
        "'instanceCapabilities' is true, but the interface declares no capabilities (ES-D18)");
    for (MethodDecl method : schema.methods()) {
      if (FORBIDDEN_METHODS.contains(method.presentedName()))
        throw new SchemaException(method.position(), "The method name '" + method.presentedName()
          + "' cannot be a method of the generated Java interface, because it is a method of Object");
      Set<String> seen = new HashSet<>();
      for (ParameterDecl parameter : method.parameters())
        if (!seen.add(parameter.name()))
          throw new SchemaException(parameter.position(), "The parameter '" + parameter.name()
            + "' is repeated in the method '" + method.name() + "' (ES-D7)");
    }
  }

  /**
   * @param parameter a parameter whose type was checked
   * @return its Java type: the boxed type when it is optional, so that it can be null when absent (ES-D7)
   */
  public static String javaType(ParameterDecl parameter) {
    return javaType(parameter, OptionalStyle.NULL);
  }

  /**
   * @param parameter a parameter whose type was checked
   * @param style how an optional element of a list or map is written (JH-D26)
   * @return its Java type: the boxed type when it is optional, in both styles, so that it stays nullable when absent
   *         (ES-D7, JH-D26 point 3)
   */
  public static String javaType(ParameterDecl parameter, OptionalStyle style) {
    boolean nullable = parameter.optional() || JavaGenerator.isOptionalType(parameter.type(), parameter.position());
    return nullable ? JavaGenerator.boxedJavaType(parameter.type(), parameter.position(), style)
      : JavaGenerator.javaType(parameter.type(), parameter.position(), style);
  }

  /**
   * @param parameter a parameter whose type was checked
   * @return the erasure of its Java type, which is what makes two overloads the same method to the Java compiler
   *         (JH-D30 point 3): the generic arguments and the annotations are gone, and an optional value is boxed
   */
  static String erasure(ParameterDecl parameter) {
    TypeExpr expr = TypeParser.parse(parameter.type(), parameter.position());
    boolean boxed = parameter.optional();
    if (expr instanceof TypeExpr.Optional o) {
      expr = o.inner();
      boxed = true;
    }
    return switch (expr) {
      case TypeExpr.Primitive p -> switch (p.kind()) {
        case BOOL -> boxed ? "Boolean" : "boolean";
        case INT -> boxed ? "Long" : "long";
        case FLOAT -> boxed ? "Double" : "double";
        case TEXT -> "String";
        case BYTES -> "byte[]";
        case FILE -> "Path";
        case ANY -> "Object";
      };
      case TypeExpr.ListOf l -> "List";
      case TypeExpr.MapOf m -> "Map";
      case TypeExpr.Optional o -> "Optional";
      case TypeExpr.Reference r -> r.name();
      case TypeExpr.Plugin p -> p.name();
    };
  }

  /**
   * @param schema a schema that was checked
   * @param method one of its methods
   * @param javaPackage the Java package of the generated types
   * @return the Java method declaration without a body, such as
   *         <code>Point find(java.lang.String id, java.lang.Long limit) throws NotFoundException;</code>
   */
  public static String signature(Schema schema, MethodDecl method, String javaPackage) {
    return signature(schema, method, javaPackage, OptionalStyle.NULL);
  }

  /**
   * @param schema a schema that was checked
   * @param method one of its methods
   * @param javaPackage the Java package of the generated types
   * @param style how an optional value is written (JH-D26)
   * @return the Java method declaration without a body
   */
  public static String signature(Schema schema, MethodDecl method, String javaPackage, OptionalStyle style) {
    String result = switch (method.output()) {
      case MethodOutput.NoOutput n -> "void";
      case MethodOutput.SingleOutput s -> JavaGenerator.javaType(s.type(), method.position(), style);
    };
    List<String> parameters = new ArrayList<>();
    for (ParameterDecl parameter : method.parameters())
      parameters.add(javaType(parameter, style) + " " + parameter.name());
    // JH-D30 point 1: the Java method is named by its as:, and carries the schema name in @TengriMethod.
    return result + " " + method.presentedName() + "("+ String.join(", ", parameters) + ")"
      + Errors.throwsClause(schema, method, javaPackage) + ";";
  }

  /**
   * The <code>capabilities(described)</code> method of an interface with <code>instanceCapabilities</code> (ES-D18,
   * JH-D29 point 1): a <code>default</code> method that answers null (an empty <code>Optional</code> with the optional
   * style), which means that the described values stand, so a plugin that has only static values implements nothing.
   */
  private static String instanceCapabilitiesMethod(Schema schema, OptionalStyle style) {
    String record = schema.name() + Capabilities.SUFFIX;
    boolean optional = style == OptionalStyle.OPTIONAL;
    return "\n  /**\n   * The capabilities of this instance (ES-D18, JH-D29). The default answers that the described values "
      + "stand.\n   *\n   * @param described the described values, as the shim adjusted them\n   * @return the values of "
      + "this instance, which replace the described ones" + (optional ? ", or empty" : ", or null") + " when the "
      + "described values stand\n   */\n  @com.diamondq.tengri.TengriMethod(\"capabilities\")\n  default "
      + (optional ? "java.util.Optional<" + record + ">" : JavaGenerator.nullable(record)) + " capabilities(" + record
      + " described) {\n    return " + (optional ? "java.util.Optional.empty()" : "null") + ";\n  }\n";
  }

  private static boolean returnsPlugin(Schema schema) {
    for (MethodDecl method : schema.methods())
      if (method.output() instanceof MethodOutput.SingleOutput single) {
        TypeExpr expr = TypeParser.parse(single.type(), method.position());
        if (expr instanceof TypeExpr.Optional o)
          expr = o.inner();
        if (expr instanceof TypeExpr.Plugin)
          return true;
      }
    return false;
  }

  /**
   * Generates the Java interface with a method for each declared method.
   *
   * @param schema a schema that was checked
   * @param javaPackage the Java package of the generated types
   * @return the source file, or null if the interface declares no method
   */
  public static GeneratedFile generate(Schema schema, String javaPackage) {
    return generate(schema, javaPackage, OptionalStyle.NULL);
  }

  /**
   * Generates the Java interface with a method for each declared method (JH-D26).
   *
   * @param schema a schema that was checked
   * @param javaPackage the Java package of the generated types
   * @param style how an optional value is written
   * @return the source file, or null if the interface declares no method
   */
  public static GeneratedFile generate(Schema schema, String javaPackage, OptionalStyle style) {
    if (schema.methods().isEmpty() && !schema.instanceCapabilities())
      return null;
    StringBuilder source = new StringBuilder();
    source.append("package ").append(javaPackage).append(";\n\n");
    source.append("/**\n * The interface ").append(schema.name()).append(" (ES-D7).\n */\n");
    // JH-D20: the interface id of the schema is written on the interface, in full so that it cannot clash.
    source.append("@com.diamondq.tengri.TengriInterface(\"").append(schema.name()).append("\")\n");
    // JH-D31 point 1: an interface with a method that returns a plugin is marked for the proxy of the core API.
    if (returnsPlugin(schema))
      source.append("@com.diamondq.tengri.TengriReturnsPlugin\n");
    source.append("public interface ").append(schema.name()).append(" {\n");
    for (MethodDecl method : schema.methods()) {
      source.append("\n  /**\n   * The method ").append(method.name()).append(".\n");
      if (!method.parameters().isEmpty())
        source.append("   *\n");
      for (ParameterDecl parameter : method.parameters())
        source.append("   * @param ").append(parameter.name()).append((parameter.optional() || JavaGenerator.isOptionalType(parameter.type(), parameter.position())
          ? " optional, may be null" : " required")).append("\n");
      if (method.output() instanceof MethodOutput.SingleOutput single)
        source.append("   * @return the result").append(JavaGenerator.isOptionalType(single.type(), method.position())
          ? ", " + JavaGenerator.optionalNote(style) : "").append("\n");
      source.append("   */\n");
      source.append("  @com.diamondq.tengri.TengriMethod(\"").append(method.name()).append("\")\n");
      source.append("  ").append(signature(schema, method, javaPackage, style)).append("\n");
    }
    if (schema.instanceCapabilities())
      source.append(instanceCapabilitiesMethod(schema, style));
    source.append("}\n");
    return new GeneratedFile(javaPackage.replace('.', '/') + "/" + schema.name() + ".java", source.toString());
  }
}
