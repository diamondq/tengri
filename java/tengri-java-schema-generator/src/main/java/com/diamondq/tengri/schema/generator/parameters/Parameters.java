package com.diamondq.tengri.schema.generator.parameters;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.errors.Errors;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.MethodOutput;
import com.diamondq.tengri.schema.generator.model.ParameterDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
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
    for (MethodDecl method : schema.methods()) {
      if (FORBIDDEN_METHODS.contains(method.name()))
        throw new SchemaException(method.position(), "The method name '" + method.name()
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
    return parameter.optional() ? JavaGenerator.boxedJavaType(parameter.type(), parameter.position())
      : JavaGenerator.javaType(parameter.type(), parameter.position());
  }

  /**
   * @param schema a schema that was checked
   * @param method one of its methods
   * @param javaPackage the Java package of the generated types
   * @return the Java method declaration without a body, such as
   *         <code>Point find(java.lang.String id, java.lang.Long limit) throws NotFoundException;</code>
   */
  public static String signature(Schema schema, MethodDecl method, String javaPackage) {
    String result = switch (method.output()) {
      case MethodOutput.NoOutput n -> "void";
      case MethodOutput.SingleOutput s -> JavaGenerator.javaType(s.type(), method.position());
    };
    List<String> parameters = new ArrayList<>();
    for (ParameterDecl parameter : method.parameters())
      parameters.add(javaType(parameter) + " " + parameter.name());
    return result + " " + method.name() + "(" + String.join(", ", parameters) + ")"
      + Errors.throwsClause(schema, method, javaPackage) + ";";
  }

  /**
   * Generates the Java interface with a method for each declared method.
   *
   * @param schema a schema that was checked
   * @param javaPackage the Java package of the generated types
   * @return the source file, or null if the interface declares no method
   */
  public static GeneratedFile generate(Schema schema, String javaPackage) {
    if (schema.methods().isEmpty())
      return null;
    StringBuilder source = new StringBuilder();
    source.append("package ").append(javaPackage).append(";\n\n");
    source.append("/**\n * The interface ").append(schema.name()).append(" (ES-D7).\n */\n");
    // JH-D20: the interface id of the schema is written on the interface, in full so that it cannot clash.
    source.append("@com.diamondq.tengri.TengriInterface(\"").append(schema.name()).append("\")\n");
    source.append("public interface ").append(schema.name()).append(" {\n");
    for (MethodDecl method : schema.methods()) {
      source.append("\n  /**\n   * The method ").append(method.name()).append(".\n");
      if (!method.parameters().isEmpty())
        source.append("   *\n");
      for (ParameterDecl parameter : method.parameters())
        source.append("   * @param ").append(parameter.name()).append(parameter.optional() ? " optional, null when absent"
          : " required").append("\n");
      if (method.output() instanceof MethodOutput.SingleOutput)
        source.append("   * @return the result\n");
      source.append("   */\n");
      source.append("  ").append(signature(schema, method, javaPackage)).append("\n");
    }
    source.append("}\n");
    return new GeneratedFile(javaPackage.replace('.', '/') + "/" + schema.name() + ".java", source.toString());
  }
}
