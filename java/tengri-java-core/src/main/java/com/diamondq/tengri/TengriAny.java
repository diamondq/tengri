package com.diamondq.tengri;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The tag of an {@code any} value (ES-D23, JH-D32): the Java side of the type that holds one of the allowed types of
 * ES-D2, tagged so that every binding can carry which type it is. A Java value has a tag ({@link #tag}), any other class
 * is refused, and a tag is checked against a value ({@link #check}). The shims use these to write and read the envelope
 * <code>{type, value}</code>.
 *
 * <p>
 * The tag is the type in the schema notation: {@code Long} is {@code int}, {@code Double} is {@code float},
 * {@code Boolean} is {@code bool}, {@code String} is {@code text}, {@code byte[]} is {@code bytes}, {@link Path} is
 * {@code file}, a {@link List} is {@code [any]}, a {@link Map} is {@code {text: any}}, and a record or an enum that the
 * interface declares is its name. A reader also accepts a typed tag, such as {@code [text]} for a list of strings. An
 * {@code any} does not hold another {@code any} directly, and not an optional or a null (ES-D23 point 2).
 * </p>
 *
 * <p>
 * Whether a record or enum is one that the interface declares is told by the set of the generated classes, which the
 * generated code passes in.
 * </p>
 */
public final class TengriAny {

  private TengriAny() {
  }

  /**
   * @param value a Java value
   * @param declared the generated records and enums of the interface
   * @return the tag of the value: {@code int}, {@code float}, {@code bool}, {@code text}, {@code bytes}, {@code file},
   *         {@code [any]}, {@code {text: any}}, or the name of a declared record or enum. The elements of a list and the
   *         values of a map are checked too
   * @throws TengriInvalidCallException if the value is null, an optional, of another class, or holds one
   */
  public static String tag(@Nullable Object value, Set<Class<?>> declared) {
    if (value == null)
      throw new TengriInvalidCallException("An any does not hold null; absence is any?");
    if (value instanceof Optional<?>)
      throw new TengriInvalidCallException("An any does not hold an optional; absence is any?");
    if (value instanceof Long)
      return "int";
    if (value instanceof Double)
      return "float";
    if (value instanceof Boolean)
      return "bool";
    if (value instanceof String)
      return "text";
    if (value instanceof byte[])
      return "bytes";
    if (value instanceof Path)
      return "file";
    if (value instanceof List<?> list) {
      for (Object element : list)
        tag(element, declared);
      return "[any]";
    }
    if (value instanceof Map<?, ?> map) {
      for (Map.Entry<?, ?> entry : map.entrySet()) {
        if (!(entry.getKey() instanceof String))
          throw new TengriInvalidCallException("The key of a map in an any is text, not "
            + describe(entry.getKey()));
        tag(entry.getValue(), declared);
      }
      return "{text: any}";
    }
    String name = declaredName(value, declared);
    if (name != null)
      return name;
    throw new TengriInvalidCallException("A value of " + value.getClass().getName()
      + " is not one of the allowed types of an any (ES-D23)");
  }

  /**
   * Checks a tag against a value (ES-D23 point 4): the tag must be an allowed type, the value must fit it, and a record
   * or enum must be one that the interface declares.
   *
   * @param tag the tag, in the schema notation; {@code any} alone and an optional are not allowed
   * @param value the value
   * @param declared the generated records and enums of the interface
   * @throws TengriInvalidCallException if the tag is not allowed or the value does not fit it
   */
  public static void check(String tag, @Nullable Object value, Set<Class<?>> declared) {
    Node node = Parser.parse(tag);
    if (node.kind == Kind.ANY)
      throw new TengriInvalidCallException("The tag 'any' is not allowed: an any does not hold another any (ES-D23)");
    fit(node, value, declared, tag);
  }

  /**
   * Checks the {@code any} parts of a value of a declared type, as a generated record does in its compact constructor
   * (JH-D32 point 3).
   *
   * @param value the value of a component; null or an empty {@link Optional} where the type is optional
   * @param type the type of the component as written in the schema, such as {@code any?}, {@code [any]} or
   *        {@code {Kind: [any]}}
   * @param declared the generated records and enums of the interface
   * @throws TengriInvalidCallException if an {@code any} part holds a value that is not allowed
   */
  public static void checkValue(@Nullable Object value, String type, Set<Class<?>> declared) {
    walk(Parser.parse(type), value, declared, false);
  }

  /**
   * The value of a component in a rule (ES-D15 point 2, ES-D23 point 5): an {@code any} is the pair {@code {type,
   * value}}, a list or a map is converted for each element, and a value that holds no {@code any} stays as it is.
   *
   * @param value the value of a component
   * @param type the type of the component as written in the schema
   * @param declared the generated records and enums of the interface
   * @return the value, with each {@code any} replaced by a map of {@code type} and {@code value}
   */
  public static @Nullable Object forRule(@Nullable Object value, String type, Set<Class<?>> declared) {
    return walk(Parser.parse(type), value, declared, true);
  }

  private static @Nullable Object walk(Node node, @Nullable Object value, Set<Class<?>> declared, boolean convert) {
    switch (node.kind) {
      case OPTIONAL: {
        Object inner = value instanceof Optional<?> optional ? optional.orElse(null) : value;
        if (inner == null)
          return null;
        Object result = walk(node.element, inner, declared, convert);
        return convert ? result : value;
      }
      case ANY: {
        String tag = tag(value, declared);
        if (!convert)
          return value;
        // the value is converted for CEL later, by the rule checker, with the pair
        Map<String, Object> pair = new LinkedHashMap<>();
        pair.put("type", tag);
        pair.put("value", value);
        return pair;
      }
      case LIST: {
        if (!(value instanceof List<?> list))
          return value;
        if (!hasAny(node.element))
          return value;
        List<Object> result = new ArrayList<>(list.size());
        for (Object element : list)
          result.add(walk(node.element, element, declared, convert));
        return result;
      }
      case MAP: {
        if (!(value instanceof Map<?, ?> map))
          return value;
        if (!hasAny(node.element))
          return value;
        Map<Object, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet())
          result.put(entry.getKey() instanceof Enum<?> e ? e.name() : entry.getKey(),
            walk(node.element, entry.getValue(), declared, convert));
        return result;
      }
      default:
        return value;
    }
  }

  private static boolean hasAny(Node node) {
    return node.kind == Kind.ANY || (node.element != null && hasAny(node.element));
  }

  private static void fit(Node node, @Nullable Object value, Set<Class<?>> declared, String tag) {
    switch (node.kind) {
      case ANY -> tag(value, declared);
      case OPTIONAL -> throw new TengriInvalidCallException("The tag '" + tag + "' is an optional; an any does not hold one");
      case LIST -> {
        if (!(value instanceof List<?> list))
          throw mismatch(tag, value);
        for (Object element : list)
          fit(node.element, element, declared, tag);
      }
      case MAP -> {
        if (!(value instanceof Map<?, ?> map))
          throw mismatch(tag, value);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
          if (node.name.equals("text")) {
            if (!(entry.getKey() instanceof String))
              throw mismatch(tag, entry.getKey());
          } else {
            String key = declaredName(entry.getKey(), declared);
            if (!(entry.getKey() instanceof Enum<?>) || !node.name.equals(key))
              throw mismatch(tag, entry.getKey());
          }
          fit(node.element, entry.getValue(), declared, tag);
        }
      }
      case NAME -> {
        boolean fits = switch (node.name) {
          case "bool" -> value instanceof Boolean;
          case "int" -> value instanceof Long;
          case "float" -> value instanceof Double;
          case "text" -> value instanceof String;
          case "bytes" -> value instanceof byte[];
          case "file" -> value instanceof Path;
          default -> value != null && node.name.equals(declaredName(value, declared));
        };
        if (!fits)
          throw mismatch(tag, value);
      }
    }
  }

  private static TengriInvalidCallException mismatch(String tag, @Nullable Object value) {
    return new TengriInvalidCallException("The value " + describe(value) + " does not fit the tag '" + tag
      + "' of an any (ES-D23)");
  }

  private static String describe(@Nullable Object value) {
    return value == null ? "null" : "of " + value.getClass().getName();
  }

  /** The name of the record or enum, if the value is one that is declared. */
  private static @Nullable String declaredName(@Nullable Object value, Set<Class<?>> declared) {
    if (value == null)
      return null;
    Class<?> type = value instanceof Enum<?> e ? e.getDeclaringClass() : value.getClass();
    if (!type.isRecord() && !type.isEnum())
      return null;
    return declared.contains(type) ? type.getSimpleName() : null;
  }

  private enum Kind {
    NAME, ANY, LIST, MAP, OPTIONAL
  }

  /** A parsed tag or type: a name, a list, a map from a name, or an optional. */
  private static final class Node {
    final Kind kind;
    final String name;
    final @Nullable Node element;

    Node(Kind kind, String name, @Nullable Node element) {
      this.kind = kind;
      this.name = name;
      this.element = element;
    }
  }

  private static final class Parser {
    private final String text;
    private int index;

    private Parser(String text) {
      this.text = text;
    }

    static Node parse(String text) {
      Parser parser = new Parser(text);
      Node node = parser.type();
      parser.skip();
      if (parser.index < text.length())
        throw parser.fault("unexpected '" + text.charAt(parser.index) + "'");
      return node;
    }

    private Node type() {
      Node node = atom();
      skip();
      while (index < text.length() && text.charAt(index) == '?') {
        node = new Node(Kind.OPTIONAL, "?", node);
        index++;
        skip();
      }
      return node;
    }

    private Node atom() {
      skip();
      if (index >= text.length())
        throw fault("a type is expected");
      char c = text.charAt(index);
      if (c == '[') {
        index++;
        Node element = type();
        expect(']');
        return new Node(Kind.LIST, "[]", element);
      }
      if (c == '{') {
        index++;
        String key = name();
        expect(':');
        Node value = type();
        expect('}');
        return new Node(Kind.MAP, key, value);
      }
      String name = name();
      return new Node(name.equals("any") ? Kind.ANY : Kind.NAME, name, null);
    }

    private String name() {
      skip();
      int start = index;
      while (index < text.length() && Character.isLetterOrDigit(text.charAt(index)))
        index++;
      if (start == index)
        throw fault("a name is expected");
      return text.substring(start, index);
    }

    private void expect(char wanted) {
      skip();
      if (index >= text.length() || text.charAt(index) != wanted)
        throw fault("'" + wanted + "' is expected");
      index++;
    }

    private void skip() {
      while (index < text.length() && Character.isWhitespace(text.charAt(index)))
        index++;
    }

    private TengriInvalidCallException fault(String problem) {
      return new TengriInvalidCallException("The tag '" + text + "' is not a type: " + problem + " (ES-D23)");
    }
  }
}
