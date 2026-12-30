package com.diamondq.tengri.schema.generator.errors;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.JavaNames;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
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
 * The errors of a contract (ES-D4). An error has a name, a message and optional fields, and says whether it is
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
  private static final Set<String> FORBIDDEN_FIELDS = Set.of("cause", "clone", "fillInStackTrace", "finalize",
    "getCause", "getClass", "getLocalizedMessage", "getMessage", "getStackTrace", "getSuppressed", "hashCode",
    "message", "notify", "notifyAll", "printStackTrace", "toString", "wait");

  private Errors() {
  }

  /**
   * @param name the name of a field of an error
   * @return true when the name is refused: <code>message</code> (ES-D17 point 3), <code>cause</code> (JH-D28 point 5),
   *         or the name of a method of <code>Throwable</code> or <code>Object</code>
   */
  public static boolean isForbiddenField(String name) {
    return FORBIDDEN_FIELDS.contains(name);
  }

  /**
   * @param schema a schema
   * @param error one of its errors
   * @return the fields of the error as its constructor takes them: those of its bases, the root first, then its own
   *         (ES-D16 point 3)
   */
  public static List<FieldDecl> allFields(Schema schema, ErrorDecl error) {
    List<FieldDecl> fields = new ArrayList<>();
    if (error.extendsName() != null)
      fields.addAll(allFields(schema, base(schema, error)));
    fields.addAll(error.fields());
    return fields;
  }

  /**
   * @param schema a schema
   * @param error one of its errors
   * @return the error that it extends
   * @throws SchemaException when the error has no base, or the base is not declared
   */
  public static ErrorDecl base(Schema schema, ErrorDecl error) {
    String baseName = error.extendsName();
    if (baseName == null)
      throw new SchemaException(error.position(), "The error '" + error.name() + "' has no base");
    return schema.errors().stream().filter(e -> e.name().equals(baseName)).findFirst().orElseThrow(
      () -> new SchemaException(error.position(), "The error '" + error.name() + "' extends '" + baseName
        + "', which the schema does not declare (ES-D16)"));
  }

  /**
   * Checks the errors of a schema and the errors that each method lists.
   *
   * @param schema the schema
   * @throws SchemaException for the first error or listed error that is not allowed
   */
  public static void check(Schema schema) {
    check(schema, TypeScope.of(schema, Map.of()));
  }

  /**
   * Like {@link #check(Schema)}, where a method may list an imported error and an error may extend one (ES-D29): a name
   * that an import lists, bare, or <code>Contract.Name</code>.
   *
   * @param schema the schema
   * @param scope its scope, with the contracts that it imports
   * @throws SchemaException for the first error or listed error that is not allowed
   */
  public static void check(Schema schema, TypeScope scope) {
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
          + error.name() + "' is also the name of a declared type or of the contract (ES-D4)");
      Set<String> fieldNames = new HashSet<>();
      for (FieldDecl field : error.fields()) {
        if (FORBIDDEN_FIELDS.contains(field.name()))
          throw new SchemaException(field.position(), "The field name '" + field.name() + "' of the error '"
            + error.name() + "' is 'message' or 'cause' or a method of Throwable or Object, so it cannot be a field"
            + " of the exception (ES-D17, JH-D28)");
        if (!fieldNames.add(field.name()))
          throw new SchemaException(field.position(),
            "The field '" + field.name() + "' is repeated in the error '" + error.name() + "'");
      }
    }
    for (ErrorDecl error : schema.errors())
      if (error.extendsName() != null)
        checkImportedBase(scope, schema, error);
    for (MethodDecl method : schema.methods()) {
      Set<String> listed = new HashSet<>();
      for (String name : method.errors()) {
        String id = name;
        if (!name.equals(BUILT_IN)) {
          TypeScope.Resolved resolved = scope.error(name, method.position());
          if (resolved == null)
            throw new SchemaException(method.position(), "The method '" + method.name() + "' lists the error '" + name
              + "', which the schema does not declare and no import lists (ES-D4, ES-D29)");
          id = resolved.id();
        }
        // ES-D29 point 4: a declaration reached by two spellings is one declaration.
        if (!listed.add(id))
          throw new SchemaException(method.position(),
            "The method '" + method.name() + "' lists the error '" + name + "' more than once");
      }
    }
  }

  /**
   * The base of an error that the schema does not declare must be an imported error (ES-D29). The family is then read
   * through the imported contract: its fields may not be repeated, the base may not extend this error back (the cycle
   * of the imports is refused by the loader), and a stated <code>checked</code> must be the one of the root.
   */
  private static void checkImportedBase(TypeScope scope, Schema schema, ErrorDecl error) {
    // Walk up the errors of this schema to the one whose base is not declared here; the reader has refused a cycle.
    ErrorDecl tail = error;
    while (true) {
      String baseName = tail.extendsName();
      ErrorDecl next = baseName == null ? null
        : schema.errors().stream().filter(e -> e.name().equals(baseName)).findFirst().orElse(null);
      if (next == null)
        break;
      tail = next;
    }
    if (tail.extendsName() == null)
      return;
    TypeScope.Resolved base = scope.error(tail.extendsName(), tail.position());
    if (base == null)
      throw new SchemaException(tail.position(), "The error '" + tail.name() + "' extends '" + tail.extendsName()
        + "', which the schema does not declare as an error and no import lists (ES-D16, ES-D29)");
    Set<String> baseFields = new HashSet<>();
    for (FieldDecl field : allFields(scope, base))
      baseFields.add(field.name());
    for (FieldDecl field : error.fields())
      if (baseFields.contains(field.name()))
        throw new SchemaException(field.position(), "The field '" + field.name() + "' of the error '" + error.name()
          + "' repeats a field of a base error; a derived error does not repeat the fields of its base (ES-D16)");
    if (error.statedChecked() != null && error.statedChecked() != isChecked(scope, base))
      throw new SchemaException(error.position(), "The error '" + error.name() + "' says checked: "
        + error.statedChecked() + ", but its base '" + error.extendsName() + "' has checked: " + isChecked(scope, base)
        + " (ES-D16)");
  }

  /**
   * @param scope the scope of a schema
   * @param error an error that the scope resolved, declared or imported
   * @return its fields as its constructor takes them, those of its bases first (ES-D16 point 3), reading the family
   *         through the contracts that declare the bases
   */
  public static List<FieldDecl> allFields(TypeScope scope, TypeScope.Resolved error) {
    List<FieldDecl> fields = new ArrayList<>();
    ErrorDecl decl = (ErrorDecl) error.decl();
    if (decl.extendsName() != null)
      fields.addAll(allFields(scope, baseOf(scope, error)));
    fields.addAll(decl.fields());
    return fields;
  }

  /**
   * @param scope the scope of a schema
   * @param error an error that the scope resolved
   * @return its base error, resolved in the contract that declares the error
   */
  public static TypeScope.Resolved baseOf(TypeScope scope, TypeScope.Resolved error) {
    ErrorDecl decl = (ErrorDecl) error.decl();
    TypeScope.Resolved base = scope.scopeOf(error.owner()).error(decl.extendsName(), decl.position());
    if (base == null)
      throw new SchemaException(decl.position(), "The error '" + decl.name() + "' extends '" + decl.extendsName()
        + "', which '" + error.owner().id() + "' does not declare as an error and no import of it lists (ES-D16)");
    return base;
  }

  /**
   * @param scope the scope of a schema
   * @param error an error that the scope resolved
   * @return whether the family of the error is checked: the value of its root (ES-D16 point 2)
   */
  public static boolean isChecked(TypeScope scope, TypeScope.Resolved error) {
    TypeScope.Resolved current = error;
    while (((ErrorDecl) current.decl()).extendsName() != null)
      current = baseOf(scope, current);
    return ((ErrorDecl) current.decl()).checked();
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
   * @param method a method of the schema of the names
   * @param names the Java names of the declarations of the schema
   * @return the full names of the exception classes of the errors that the method lists, declared or imported, each in
   *         the package of the contract that declares it (JH-D45 point 4), in the order listed; the built-in error is
   *         left out
   */
  public static List<String> thrownTypes(MethodDecl method, JavaNames names) {
    List<String> types = new ArrayList<>();
    for (String name : method.errors())
      if (!name.equals(BUILT_IN))
        types.add(names.errorClass(name, method.position()));
    return types;
  }

  /**
   * @param method a method of the schema of the names
   * @param names the Java names of the declarations of the schema
   * @return the <code>throws</code> clause of the Java method, with a leading space, or an empty text
   */
  public static String throwsClause(MethodDecl method, JavaNames names) {
    List<String> types = thrownTypes(method, names);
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
    return generate(schema, JavaNames.of(schema, Map.of(),
      GeneratorOptions.DEFAULTS.withPackage(schema.id(), javaPackage)), style);
  }

  /**
   * Generates the exception class of every declared error, in the package of the contract, with the classes of the
   * imported types and errors written in full (JH-D45 point 4).
   *
   * @param schema a schema that was checked
   * @param names the Java names of the declarations of the schema
   * @param style how an optional field is written
   * @return one source file per declared error
   */
  public static List<GeneratedFile> generate(Schema schema, JavaNames names, OptionalStyle style) {
    List<GeneratedFile> files = new ArrayList<>();
    String javaPackage = names.ownPackage();
    for (ErrorDecl error : schema.errors()) {
      String name = javaClassName(error);
      files.add(new GeneratedFile(javaPackage.replace('.', '/') + "/" + name + ".java",
        source(schema, error, names, style)));
    }
    return files;
  }

  /** A field with the names of the contract that declares it, as its type is written there. */
  private record Inherited(FieldDecl field, JavaNames names) {
  }

  /** The fields of the family of an error, a base first, each with the names of its own contract. */
  private static List<Inherited> familyFields(JavaNames names, TypeScope.Resolved error) {
    List<Inherited> fields = new ArrayList<>();
    ErrorDecl decl = (ErrorDecl) error.decl();
    if (decl.extendsName() != null)
      fields.addAll(familyFields(names, baseOf(names.scope(), error)));
    JavaNames owner = names.in(error.owner());
    for (FieldDecl field : decl.fields())
      fields.add(new Inherited(field, owner));
    return fields;
  }

  private static String source(Schema schema, ErrorDecl error, JavaNames names, OptionalStyle style) {
    String javaPackage = names.ownPackage();
    String name = javaClassName(error);
    TypeScope.Resolved self = new TypeScope.Resolved(schema, error.name(), error, false);
    String superclass;
    if (error.extendsName() == null)
      superclass = javaSuperclass(error);
    else {
      TypeScope.Resolved base = baseOf(names.scope(), self);
      // The class of a base of this contract is in this package, and the class of an imported base is written in full.
      superclass = base.imported() ? names.errorClass(base) : javaClassName((ErrorDecl) base.decl());
    }
    // ES-D16 point 2: the family is checked or unchecked as its root is, also when the root is imported.
    boolean checked = isChecked(names.scope(), self);
    String nullableString = JavaGenerator.nullable("java.lang.String");
    String nullableThrowable = JavaGenerator.nullable("java.lang.Throwable");
    List<Inherited> family = familyFields(names, self);
    List<FieldDecl> all = family.stream().map(Inherited::field).toList();
    int inherited = all.size() - error.fields().size();
    StringBuilder source = new StringBuilder();
    source.append("package ").append(javaPackage).append(";\n\n");
    source.append("/**\n * The ").append(checked ? "checked" : "unchecked").append(" error ")
      .append(error.name());
    if (error.extendsName() != null)
      source.append(", which extends the error ").append(error.extendsName());
    source.append(" (ES-D4, ES-D16, ES-D17, JH-D7, JH-D28).\n */\n");
    source.append("public class ").append(name).append(" extends ")
      .append(superclass).append(" {\n\n");
    source.append("  private static final long serialVersionUID = 1L;\n\n");
    source.append("  /** The declared message of the error, for translation and for tools (JH-D28 point 4). */\n");
    source.append("  public static final String MESSAGE = ").append(literal(error.message())).append(";\n");
    List<FieldDecl> anyFields = new ArrayList<>();
    for (FieldDecl field : error.fields())
      if (JavaGenerator.hasAny(field.type(), field.position()))
        anyFields.add(field);
    if (!anyFields.isEmpty()) {
      List<String> classes = new ArrayList<>();
      for (TypeDecl declared : schema.types())
        classes.add(declared.name() + ".class");
      source.append("\n  private static final java.util.Set<java.lang.Class<?>> TENGRI_TYPES = java.util.Set.of(")
        .append(String.join(", ", classes)).append(");\n");
    }
    List<String> parameters = new ArrayList<>();
    List<String> arguments = new ArrayList<>();
    for (Inherited each : family) {
      FieldDecl field = each.field();
      parameters.add(JavaGenerator.javaType(field.type(), field.position(), style, each.names()) + " " + field.name());
      arguments.add(field.name());
    }
    for (FieldDecl field : error.fields()) {
      String type = JavaGenerator.javaType(field.type(), field.position(), style, names);
      source.append("\n  private final ").append(type).append(' ').append(field.name()).append(";\n");
    }
    // The constructor with the declared message.
    source.append("\n  /**\n   * Makes the error with the declared message.\n   *\n");
    for (FieldDecl field : all)
      source.append("   * @param ").append(field.name()).append(" the field of the same name").append(note(field, style))
        .append("\n");
    source.append("   */\n");
    source.append("  public ").append(name).append("(").append(String.join(", ", parameters)).append(") {\n");
    source.append("    this(").append(join(arguments, "(String) null", "(Throwable) null")).append(");\n  }\n");
    // The constructor with a message and a cause (JH-D28 point 2).
    List<String> full = new ArrayList<>(parameters);
    full.add(nullableString + " message");
    full.add(nullableThrowable + " cause");
    source.append("\n  /**\n   * Makes the error with a message and a cause.\n   *\n");
    for (FieldDecl field : all)
      source.append("   * @param ").append(field.name()).append(" the field of the same name").append(note(field, style))
        .append("\n");
    source.append("   * @param message the message of this occurrence, or null for the declared message\n");
    source.append("   * @param cause the cause, or null for none\n   */\n");
    source.append("  public ").append(name).append("(").append(String.join(", ", full)).append(") {\n");
    List<String> up = new ArrayList<>();
    up.add("cause");
    up.add("message == null ? MESSAGE : message");
    up.addAll(arguments);
    source.append("    this(").append(String.join(", ", up)).append(");\n  }\n");
    // The protected constructor that passes the message and the cause up (JH-D28 point 2 and 3).
    List<String> passing = new ArrayList<>();
    passing.add(nullableThrowable + " cause");
    passing.add("String message");
    passing.addAll(parameters);
    source.append("\n  /**\n   * Passes the message and the cause up to the base, and makes the error.\n   *\n");
    source.append("   * @param cause the cause, or null for none\n");
    source.append("   * @param message the message\n");
    for (FieldDecl field : all)
      source.append("   * @param ").append(field.name()).append(" the field of the same name").append(note(field, style))
        .append("\n");
    source.append("   */\n");
    source.append("  protected ").append(name).append("(").append(String.join(", ", passing)).append(") {\n");
    if (error.extendsName() == null) {
      // super(message) and then initCause: super(message, null) would count as a cause (JH-D28 point 3).
      source.append("    super(message);\n    if (cause != null)\n      initCause(cause);\n");
    }
    else {
      List<String> baseArguments = new ArrayList<>();
      baseArguments.add("cause");
      baseArguments.add("message");
      for (int i = 0; i < inherited; i++)
        baseArguments.add(all.get(i).name());
      source.append("    super(").append(String.join(", ", baseArguments)).append(");\n");
    }
    for (FieldDecl field : error.fields())
      source.append("    this.").append(field.name()).append(" = ").append(field.name()).append(";\n");
    // JH-D35 point 1: the tag of an any is checked as a record does, with no rules; a base checks its own fields.
    for (FieldDecl field : anyFields)
      source.append("    com.diamondq.tengri.TengriAny.checkValue(").append(field.name()).append(", ")
        .append(literal(field.type().strip())).append(", TENGRI_TYPES);\n");
    source.append("  }\n");
    for (FieldDecl field : error.fields()) {
      String type = JavaGenerator.javaType(field.type(), field.position(), style, names);
      source.append("\n  /**\n   * @return the field ").append(field.name()).append(note(field, style)).append("\n   */\n");
      source.append("  public ").append(type).append(' ').append(field.name()).append("() {\n");
      source.append("    return ").append(field.name()).append(";\n  }\n");
    }
    source.append("}\n");
    return source.toString();
  }

  /** The arguments of {@code this(...)} in the constructor with the declared message: the fields, null, null. */
  private static String join(List<String> fields, String message, String cause) {
    List<String> all = new ArrayList<>(fields);
    all.add(message);
    all.add(cause);
    return String.join(", ", all);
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
