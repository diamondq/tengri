package com.diamondq.tengri.schema.generator.types;

import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;

/**
 * The parser of the type expressions of a schema (ES-D2, JH-D12). The grammar is:
 *
 * <pre>
 * type  = atom { "?" }
 * atom  = name | "[" type "]" | "{" ( "text" | enum-name ) ":" type "}" | "component" "(" name ")"
 * </pre>
 *
 * A name has at most one period, <code>Contract.Name</code>, which qualifies it with an imported contract (ES-D29
 * point 2); the qualifier is kept and resolved by {@link TypeChecker}. A name is a primitive (<code>bool</code>, <code>int</code>, <code>float</code>, <code>text</code>,
 * <code>bytes</code>, <code>file</code> of ES-D8 and JH-D13) or the name of a declared enum or record, which is only checked later by {@link TypeChecker}.
 * Spaces between the tokens are ignored. A union and a generic are refused, and so is anything else that does not fit
 * the grammar, with a {@link SchemaException} at the position of the declaration and the character of the fault.
 */
public final class TypeParser {

  private final String text;
  private final Position position;
  private int index;

  private TypeParser(String text, Position position) {
    this.text = text;
    this.position = position;
  }

  /**
   * @param text the type as written
   * @param position where it was read; the message adds the character in the type
   * @return the parsed type
   * @throws SchemaException if the type breaks the grammar, or is a union or a generic
   */
  public static TypeExpr parse(String text, Position position) {
    TypeParser parser = new TypeParser(text, position);
    TypeExpr result = parser.type();
    parser.skip();
    if (parser.index < text.length())
      throw parser.unexpected();
    return result;
  }

  private TypeExpr type() {
    TypeExpr result = atom();
    skip();
    while (index < text.length() && text.charAt(index) == '?') {
      if (result instanceof TypeExpr.Optional)
        throw fault("an optional value of an optional value (??) is not allowed");
      result = new TypeExpr.Optional(result);
      index++;
      skip();
    }
    return result;
  }

  private TypeExpr atom() {
    skip();
    if (index >= text.length())
      throw fault("a type is expected, but the type ends");
    char c = text.charAt(index);
    if (c == '[') {
      index++;
      TypeExpr element = type();
      expect(']');
      return new TypeExpr.ListOf(element);
    }
    if (c == '{') {
      index++;
      skip();
      int keyStart = index;
      String[] parts = qualifiedName();
      String key = parts[0] == null ? parts[1] : parts[0] + "." + parts[1];
      TypeExpr keyType;
      if (parts[0] == null && "text".equals(key))
        keyType = new TypeExpr.Primitive(TypeExpr.Kind.TEXT);
      else if ((parts[0] == null && TypeExpr.Kind.of(key) != null) || !Character.isLetter(key.charAt(0))) {
        index = keyStart;
        throw fault("the key of a map is text or the name of an enum, not '" + key + "'");
      } else
        keyType = new TypeExpr.Reference(parts[0], parts[1]);
      expect(':');
      TypeExpr value = type();
      expect('}');
      return new TypeExpr.MapOf(keyType, value);
    }
    if (isNameChar(c)) {
      int start = index;
      String[] parts = qualifiedName();
      String name = parts[1];
      boolean qualified = parts[0] != null;
      skip();
      if (index < text.length() && text.charAt(index) == '<')
        throw fault("the generic '" + (qualified ? parts[0] + "." : "") + name + "<...>' is not allowed", index);
      if (!qualified && "instance".equals(name) && index < text.length() && text.charAt(index) == '(') {
        // ES-D20: instance(Name); where it may stand is checked by TypeChecker.
        index++;
        skip();
        int nameStart = index;
        String contractName = name();
        if (TypeExpr.Kind.of(contractName) != null || !Character.isLetter(contractName.charAt(0))) {
          index = nameStart;
          throw fault("instance( must name a contract, not '" + contractName + "'");
        }
        expect(')');
        return new TypeExpr.Instance(contractName);
      }
      TypeExpr.Kind kind = qualified ? null : TypeExpr.Kind.of(name);
      if (kind != null)
        return new TypeExpr.Primitive(kind);
      if (!Character.isLetter((qualified ? parts[0] : name).charAt(0)) || !Character.isLetter(name.charAt(0))) {
        index = start;
        throw fault("a type name starts with a letter");
      }
      return new TypeExpr.Reference(parts[0], name);
    }
    throw unexpected();
  }

  /**
   * Reads a name with at most one period (ES-D29 point 2): <code>Name</code> or <code>Qualifier.Name</code>. A period
   * is part of the name only here, with no space around it.
   *
   * @return the qualifier, or null, and the name
   */
  private String[] qualifiedName() {
    String first = name();
    if (index < text.length() && text.charAt(index) == '.') {
      index++;
      if (index >= text.length() || !isNameChar(text.charAt(index)))
        throw fault("a name is expected after the period in '" + first + ".'");
      String second = name();
      if (index < text.length() && text.charAt(index) == '.')
        throw fault("a type name has at most one period, as in 'Contract.Name', and '" + first + "." + second
          + ".' has more");
      return new String[] {first, second};
    }
    return new String[] {null, first};
  }

  private void expect(char wanted) {
    skip();
    if (index >= text.length() || text.charAt(index) != wanted) {
      if (index < text.length())
        throw unexpected();
      throw fault("'" + wanted + "' is expected, but the type ends");
    }
    index++;
  }

  private String name() {
    skip();
    int start = index;
    while (index < text.length() && isNameChar(text.charAt(index)))
      index++;
    if (start == index) {
      if (index < text.length())
        throw unexpected();
      throw fault("a name is expected, but the type ends");
    }
    return text.substring(start, index);
  }

  private static boolean isNameChar(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
  }

  private void skip() {
    while (index < text.length() && Character.isWhitespace(text.charAt(index)))
      index++;
  }

  private SchemaException unexpected() {
    char c = text.charAt(index);
    if (c == '|')
      return fault("a union is not allowed");
    if (c == '<')
      return fault("a generic is not allowed");
    return fault("unexpected '" + c + "'");
  }

  private SchemaException fault(String problem) {
    return fault(problem, index);
  }

  private SchemaException fault(String problem, int at) {
    return new SchemaException(position, "The type '" + text + "' is invalid at character " + (at + 1) + ": " + problem
      + " (ES-D2, JH-D12)");
  }
}
