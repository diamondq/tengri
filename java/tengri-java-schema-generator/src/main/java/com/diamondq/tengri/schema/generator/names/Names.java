package com.diamondq.tengri.schema.generator.names;

import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.ParameterDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.List;

/**
 * The check of names (ES-D3) and their conversion to Java style. Methods, parameters and fields are lower camel case
 * and types are upper camel case; a name is ASCII letters and digits, starts with a letter and is not a reserved word
 * of a language of {@link ReservedWords}. A name that breaks a rule is refused with a {@link SchemaException} that
 * names the rule it breaks. Lower and upper camel case are also the Java style, so the Java name of a good name is the
 * name itself; the Java reserved words are among the refused ones, so the result is always a legal Java identifier.
 */
public final class Names {

  /**
   * What a name names, which decides the case style.
   */
  public enum Kind {
    /** A method, a parameter or a field: lower camel case. */
    MEMBER("lower camel case", 'a', 'z'),
    /** A type: upper camel case. */
    TYPE("upper camel case", 'A', 'Z');

    private final String style;
    private final char first;
    private final char last;

    Kind(String style, char first, char last) {
      this.style = style;
      this.first = first;
      this.last = last;
    }
  }

  private Names() {
  }

  /**
   * Checks a name (ES-D3).
   *
   * @param kind what the name names
   * @param what the role for the message, such as "method" or "parameter"
   * @param name the name as written
   * @param position where it was read
   * @throws SchemaException if the name breaks a rule
   */
  public static void check(Kind kind, String what, String name, Position position) {
    String problem = problem(kind, name);
    if (problem != null)
      throw new SchemaException(position, "The " + what + " name '" + name + "' is invalid: " + problem);
  }

  /**
   * @param kind what the name names
   * @param name the name as written
   * @return the rule that the name breaks, or null for a good name
   */
  public static String problem(Kind kind, String name) {
    if (name.isEmpty())
      return "character set: a name is not empty";
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
      boolean digit = c >= '0' && c <= '9';
      if (!letter && !digit)
        return "character set: only ASCII letters and digits are allowed, not '" + c + "'";
      if (i == 0 && !letter)
        return "character set: a name starts with a letter";
    }
    char first = name.charAt(0);
    if (first < kind.first || first > kind.last)
      return "case style: it is written in " + kind.style + ", so it starts with a letter from " + kind.first + " to "
        + kind.last;
    List<String> languages = ReservedWords.languagesReserving(name);
    if (!languages.isEmpty())
      return "reserved word: it is a reserved word of " + String.join(", ", languages);
    return null;
  }

  /**
   * @param name a method name
   * @param position where it was read
   * @return the Java method name
   * @throws SchemaException if the name breaks a rule
   */
  public static String javaMethod(String name, Position position) {
    check(Kind.MEMBER, "method", name, position);
    return name;
  }

  /**
   * @param name a parameter name
   * @param position where it was read
   * @return the Java parameter name
   * @throws SchemaException if the name breaks a rule
   */
  public static String javaParameter(String name, Position position) {
    check(Kind.MEMBER, "parameter", name, position);
    return name;
  }

  /**
   * @param name a field name
   * @param position where it was read
   * @return the Java record component name
   * @throws SchemaException if the name breaks a rule
   */
  public static String javaField(String name, Position position) {
    check(Kind.MEMBER, "field", name, position);
    return name;
  }

  /**
   * @param name a type name
   * @param position where it was read
   * @return the Java type name
   * @throws SchemaException if the name breaks a rule
   */
  public static String javaType(String name, Position position) {
    check(Kind.TYPE, "type", name, position);
    return name;
  }

  /**
   * Checks every name that ES-D3 covers in a schema: the interface, the declared enums and records, the methods and
   * their parameters, and the fields of the records and the errors. Enum constants, error names and capability names
   * are not covered by ES-D3's wording and are left to their own decisions (capability names are checked by
   * <code>Capabilities</code>, ES-D5).
   *
   * @param schema the schema
   * @throws SchemaException for the first name that breaks a rule
   */
  public static void check(Schema schema) {
    javaType(schema.name(), schema.position());
    for (TypeDecl type : schema.types()) {
      javaType(type.name(), type.position());
      if (type instanceof RecordDecl record)
        for (FieldDecl field : record.fields())
          javaField(field.name(), field.position());
    }
    schema.errors().forEach(error -> error.fields().forEach(field -> javaField(field.name(), field.position())));
    for (MethodDecl method : schema.methods()) {
      javaMethod(method.name(), method.position());
      if (method.as() != null)
        check(Kind.MEMBER, "'as' of the method '" + method.name() + "' (ES-D19)", method.as(), method.position());
      for (ParameterDecl parameter : method.parameters())
        javaParameter(parameter.name(), parameter.position());
    }
  }
}
