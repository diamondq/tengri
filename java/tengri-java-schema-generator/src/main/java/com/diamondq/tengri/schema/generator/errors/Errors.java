package com.diamondq.tengri.schema.generator.errors;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.names.Names;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The errors of an interface (ES-D4). An error has a name, a message and optional fields, and says whether it is
 * checked or unchecked. A method lists the errors it may raise by name, and a name that no error declares is refused.
 * Tengri has one built-in error, {@value #BUILT_IN}, for an invalid call or an unknown method: it needs no declaration,
 * a method may list it, and in Java it is unchecked, a <code>RuntimeException</code> (JH-D7).
 *
 * <p>
 * A declared error <code>NotFound</code> is generated as the class <code>NotFoundException</code>, which extends
 * <code>Exception</code> when the error is checked and <code>RuntimeException</code> when it is unchecked. It has a
 * constructor that takes the fields in their declared order, sets the message to the declared message, and an accessor
 * for each field, named like the field.
 * </p>
 */
public final class Errors {

  /** The suffix of the name of a generated exception class. */
  public static final String SUFFIX = "Exception";

  /** The name of the built-in error of tengri, in a schema. */
  public static final String BUILT_IN = "TengriError";

  /** The Java type that the built-in error maps to: the unchecked family of JH-D7. */
  public static final String BUILT_IN_JAVA_TYPE = "java.lang.RuntimeException";

  /** Methods of Throwable and Object that an accessor of a field may not be named like. */
  private static final Set<String> FORBIDDEN_FIELDS = Set.of("clone", "fillInStackTrace", "finalize", "getCause",
    "getClass", "getLocalizedMessage", "getMessage", "getStackTrace", "getSuppressed", "hashCode", "notify",
    "notifyAll", "printStackTrace", "toString", "wait");

  private Errors() {
  }

  /**
   * Checks the errors of a schema and the errors that each method lists.
   *
   * @param schema the schema
   * @throws SchemaException for the first error or listed error that is not allowed
   */
  public static void check(Schema schema) {
    Set<String> typeNames = new HashSet<>();
    for (TypeDecl type : schema.types())
      typeNames.add(type.name());
    Set<String> seen = new HashSet<>();
    for (ErrorDecl error : schema.errors()) {
      Names.check(Names.Kind.TYPE, "error", error.name(), error.position());
      if (error.name().equals(BUILT_IN))
        throw new SchemaException(error.position(),
          "The error name '" + BUILT_IN + "' is the name of the built-in error of tengri (ES-D4)");
      if (!seen.add(error.name()))
        throw new SchemaException(error.position(), "The error '" + error.name() + "' is declared more than once");
      String className = javaClassName(error);
      if (typeNames.contains(className) || className.equals(schema.name()))
        throw new SchemaException(error.position(), "The exception class '" + className + "' of the error '"
          + error.name() + "' is also the name of a declared type or of the interface (ES-D4)");
      Set<String> fieldNames = new HashSet<>();
      for (FieldDecl field : error.fields()) {
        if (FORBIDDEN_FIELDS.contains(field.name()))
          throw new SchemaException(field.position(), "The field name '" + field.name() + "' of the error '"
            + error.name() + "' is a method of Throwable or Object, so it cannot be an accessor of the exception");
        if (!fieldNames.add(field.name()))
          throw new SchemaException(field.position(),
            "The field '" + field.name() + "' is repeated in the error '" + error.name() + "'");
      }
    }
    for (MethodDecl method : schema.methods()) {
      Set<String> listed = new HashSet<>();
      for (String name : method.errors()) {
        if (!name.equals(BUILT_IN) && !seen.contains(name))
          throw new SchemaException(method.position(), "The method '" + method.name() + "' lists the error '" + name
            + "', which the schema does not declare (ES-D4)");
        if (!listed.add(name))
          throw new SchemaException(method.position(),
            "The method '" + method.name() + "' lists the error '" + name + "' more than once");
      }
    }
  }

  /**
   * @param error a declared error
   * @return the simple name of its Java exception class
   */
  public static String javaClassName(ErrorDecl error) {
    return error.name() + SUFFIX;
  }

  /**
   * @param error a declared error
   * @return the superclass of its exception: <code>java.lang.Exception</code> when checked,
   *         <code>java.lang.RuntimeException</code> when unchecked
   */
  public static String javaSuperclass(ErrorDecl error) {
    return error.checked() ? "java.lang.Exception" : BUILT_IN_JAVA_TYPE;
  }

  /**
   * @param schema a schema that was checked
   * @param method one of its methods
   * @param javaPackage the Java package of the generated types
   * @return the full names of the exception classes of the declared errors that the method lists, in the order listed;
   *         the built-in error is left out, as every method may raise it and it is unchecked
   */
  public static List<String> thrownTypes(Schema schema, MethodDecl method, String javaPackage) {
    List<String> types = new ArrayList<>();
    for (String name : method.errors()) {
      if (name.equals(BUILT_IN))
        continue;
      ErrorDecl error = schema.errors().stream().filter(e -> e.name().equals(name)).findFirst().orElseThrow(
        () -> new SchemaException(method.position(),
          "The method '" + method.name() + "' lists the error '" + name + "', which the schema does not declare (ES-D4)"));
      types.add(javaPackage + "." + javaClassName(error));
    }
    return types;
  }

  /**
   * @param schema a schema that was checked
   * @param method one of its methods
   * @param javaPackage the Java package of the generated types
   * @return the <code>throws</code> clause of the Java method, with a leading space, or an empty text when the method
   *         lists no declared error
   */
  public static String throwsClause(Schema schema, MethodDecl method, String javaPackage) {
    List<String> types = thrownTypes(schema, method, javaPackage);
    return types.isEmpty() ? "" : " throws " + String.join(", ", types);
  }

  /**
   * Generates the exception class of every declared error.
   *
   * @param schema a schema that was checked
   * @param javaPackage the Java package of the generated types
   * @return one source file per declared error
   */
  public static List<GeneratedFile> generate(Schema schema, String javaPackage) {
    return generate(schema, javaPackage, OptionalStyle.NULL);
  }

  /**
   * Generates the exception class of every declared error, with an optional field written in the given style (JH-D26).
   *
   * @param schema a schema that was checked
   * @param javaPackage the Java package of the generated types
   * @param style how an optional field is written
   * @return one source file per declared error
   */
  public static List<GeneratedFile> generate(Schema schema, String javaPackage, OptionalStyle style) {
    List<GeneratedFile> files = new ArrayList<>();
    for (ErrorDecl error : schema.errors()) {
      String name = javaClassName(error);
      files.add(new GeneratedFile(javaPackage.replace('.', '/') + "/" + name + ".java", source(error, javaPackage, style)));
    }
    return files;
  }

  private static String source(ErrorDecl error, String javaPackage, OptionalStyle style) {
    String name = javaClassName(error);
    StringBuilder source = new StringBuilder();
    source.append("package ").append(javaPackage).append(";\n\n");
    source.append("/**\n * The ").append(error.checked() ? "checked" : "unchecked").append(" error ")
      .append(error.name()).append(" (ES-D4, JH-D7).\n */\n");
    source.append("public final class ").append(name).append(" extends ").append(javaSuperclass(error)).append(" {\n\n");
    source.append("  private static final long serialVersionUID = 1L;\n");
    List<String> parameters = new ArrayList<>();
    for (FieldDecl field : error.fields()) {
      String type = JavaGenerator.javaType(field.type(), field.position(), style);
      source.append("\n  private final ").append(type).append(' ').append(field.name()).append(";\n");
      parameters.add(type + " " + field.name());
    }
    source.append("\n  /**\n   * Makes the error with the declared message.\n   *\n");
    for (FieldDecl field : error.fields())
      source.append("   * @param ").append(field.name()).append(" the field of the same name").append(note(field, style))
        .append("\n");
    source.append("   */\n");
    source.append("  public ").append(name).append("(").append(String.join(", ", parameters)).append(") {\n");
    source.append("    super(").append(literal(error.message())).append(");\n");
    for (FieldDecl field : error.fields())
      source.append("    this.").append(field.name()).append(" = ").append(field.name()).append(";\n");
    source.append("  }\n");
    for (FieldDecl field : error.fields()) {
      String type = JavaGenerator.javaType(field.type(), field.position(), style);
      source.append("\n  /**\n   * @return the field ").append(field.name()).append(note(field, style)).append("\n   */\n");
      source.append("  public ").append(type).append(' ').append(field.name()).append("() {\n");
      source.append("    return ").append(field.name()).append(";\n  }\n");
    }
    source.append("}\n");
    return source.toString();
  }

  private static String note(FieldDecl field, OptionalStyle style) {
    return JavaGenerator.isOptionalType(field.type(), field.position())
      ? ", " + JavaGenerator.optionalNote(style) : "";
  }

  private static String literal(String text) {
    StringBuilder out = new StringBuilder("\"");
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '"' -> out.append("\\\"");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20 || c == 0x7f)
            out.append(String.format("\\u%04x", (int) c));
          else
            out.append(c);
        }
      }
    }
    return out.append('"').toString();
  }
}
