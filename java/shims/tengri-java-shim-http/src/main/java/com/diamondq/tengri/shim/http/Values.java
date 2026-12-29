package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriAny;
import com.diamondq.tengri.TengriInvalidCallException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The conversions between Java values and the text and the JSON of a call (JP-D8, JP-D9).
 */
final class Values {

  private Values() {
  }

  /**
   * The text of a parameter in a placeholder of a text (JP-D8 point 2): a {@code String} as it is, a {@code long}, a
   * {@code double} or a {@code boolean} as {@link String#valueOf(Object)}, an enum as its constant name.
   *
   * @param value the value, not null
   * @param name the name of the parameter, for the message
   * @return the text
   * @throws TengriInvalidCallException for a list, a map, a record, bytes or a file reference
   */
  static String text(Object value, String name) {
    if (value instanceof String s) return s;
    if (value instanceof Number || value instanceof Boolean) return String.valueOf(value);
    if (value instanceof Enum<?> e) return e.name();
    throw new TengriInvalidCallException("The parameter '" + name + "' is a " + value.getClass().getSimpleName()
      + ", which cannot be written in a text; only a text, a number, a boolean and an enum can");
  }

  /**
   * The JSON value of a parameter that fills a whole JSON field (JP-D8 point 3): a number, a boolean or a text, a list
   * as an array, a map as an object, a record as an object of its component names, an enum as its name.
   *
   * @param value the value, or null
   * @param name the name of the parameter, for the message
   * @return the JSON value
   * @throws TengriInvalidCallException for bytes or a file reference
   */
  static Object toJson(Object value, String name) {
    return toJson(value, null, null, name);
  }

  /**
   * The JSON value of a value of a declared Java type (JP-D15): an empty {@code Optional} is absent (null, and left out
   * of an object), a map keyed by an enum is an object of the names, and a value of type {@code Object} is the
   * {@code any} envelope {@code {type, value}} of {@link TengriAny}.
   *
   * @param value the value, or null
   * @param type the declared Java type, or null to go by the class of the value
   * @param iface the plugin interface, whose package and nested classes hold the records and enums that it declares;
   *   null for none
   * @param name the name of the parameter, for the message
   * @return the JSON value
   * @throws TengriInvalidCallException for bytes or a file reference, or an any that holds a value that is not allowed
   */
  static Object toJson(Object value, Type type, Class<?> iface, String name) {
    if (type instanceof ParameterizedType p && p.getRawType() == Optional.class) {
      if (value == null) return null;
      if (!(value instanceof Optional<?> o)) return toJson(value, p.getActualTypeArguments()[0], iface, name);
      return o.isEmpty() ? null : toJson(o.get(), p.getActualTypeArguments()[0], iface, name);
    }
    if (value == null) return null;
    if (type == Object.class) return envelope(value, iface, name);
    if (value instanceof Optional<?> o) return o.isEmpty() ? null : toJson(o.get(), null, iface, name);
    if (value instanceof String || value instanceof Boolean) return value;
    if (value instanceof Double || value instanceof Float) return ((Number) value).doubleValue();
    if (value instanceof Number n) return n.longValue();
    if (value instanceof Enum<?> e) return e.name();
    if (value instanceof List<?> list) {
      Type element = type instanceof ParameterizedType p && p.getRawType() == List.class ? p
        .getActualTypeArguments()[0] : null;
      List<Object> out = new ArrayList<>();
      for (Object item : list)
        out.add(toJson(item, element, iface, name));
      return out;
    }
    if (value instanceof Map<?, ?> map) {
      Type element = type instanceof ParameterizedType p && p.getRawType() == Map.class ? p
        .getActualTypeArguments()[1] : null;
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : map.entrySet())
        out.put(e.getKey() instanceof Enum<?> k ? k.name() : String.valueOf(e.getKey()), toJson(e.getValue(), element,
          iface, name));
      return out;
    }
    if (value.getClass().isRecord()) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (RecordComponent c : value.getClass().getRecordComponents()) {
        try {
          c.getAccessor().setAccessible(true);
          Object component = c.getAccessor().invoke(value);
          if (component instanceof Optional<?> o && o.isEmpty()) continue;
          out.put(c.getName(), toJson(component, c.getGenericType(), iface, name));
        }
        catch (ReflectiveOperationException | RuntimeException ex) {
          if (ex instanceof TengriInvalidCallException t) throw t;
          throw new TengriInvalidCallException("The parameter '" + name + "' has a record whose component '" + c
            .getName() + "' cannot be read: " + ex);
        }
      }
      return out;
    }
    throw new TengriInvalidCallException("The parameter '" + name + "' is a " + value.getClass().getSimpleName()
      + ", which cannot be written as JSON");
  }

  /**
   * Whether a Java type holds an {@code any} ({@code Object}) somewhere, in a list, a map, an optional or a record
   * component.
   *
   * @param type a Java type
   * @return true if a value of the type may need the envelope
   */
  static boolean holdsAny(Type type) {
    return holdsAny(type, new HashSet<>());
  }

  private static boolean holdsAny(Type type, Set<Type> seen) {
    if (type == Object.class) return true;
    if (!seen.add(type)) return false;
    if (type instanceof ParameterizedType p) {
      for (Type a : p.getActualTypeArguments())
        if (holdsAny(a, seen)) return true;
      return false;
    }
    if (type instanceof Class<?> c && c.isRecord()) {
      for (RecordComponent rc : c.getRecordComponents())
        if (holdsAny(rc.getGenericType(), seen)) return true;
    }
    return false;
  }

  /** The records and enums that a plugin interface declares: in its package, or nested in it (JH-D32). */
  private static Set<Class<?>> declared(Class<?> iface) {
    return new AbstractSet<>() {

      @Override
      public boolean contains(Object o) {
        return iface != null && o instanceof Class<?> c && (c.isRecord() || c.isEnum()) && (c.getPackageName().equals(
          iface.getPackageName()) || c.getEnclosingClass() == iface);
      }

      @Override
      public Iterator<Class<?>> iterator() {
        return Collections.emptyIterator();
      }

      @Override
      public int size() {
        return 0;
      }
    };
  }

  /** The envelope {@code {type, value}} of an any (JH-D32, JP-D15 point 3). */
  private static Object envelope(Object value, Class<?> iface, String name) {
    String tag = TengriAny.tag(value, declared(iface));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("type", tag);
    out.put("value", anyValue(value, iface, name));
    return out;
  }

  private static Object anyValue(Object value, Class<?> iface, String name) {
    if (value instanceof List<?> list) {
      List<Object> out = new ArrayList<>();
      for (Object item : list)
        out.add(envelope(item, iface, name));
      return out;
    }
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : map.entrySet())
        out.put((String) e.getKey(), envelope(e.getValue(), iface, name));
      return out;
    }
    if (value instanceof byte[] || value instanceof Path) throw new TengriInvalidCallException("The parameter '" + name
      + "' holds bytes or a file reference in an any, which cannot be written as JSON");
    return toJson(value, value.getClass(), iface, name);
  }

  /**
   * Whether a value is a file reference (ES-D8, JH-D13).
   *
   * @param value any value
   * @return true for a {@link Path}
   */
  static boolean isFile(Object value) {
    return value instanceof Path;
  }

  /**
   * Makes a Java value of a type from JSON (JP-D9 point 1).
   *
   * @param json the JSON value (see {@link Json})
   * @param type the Java type: {@code long}, {@code double}, {@code boolean}, {@code String}, an enum, a record, a
   *   {@code List<T>} or a {@code Map<String, T>}
   * @return the value; null for a null JSON value, and the zero of a primitive type
   * @throws IllegalArgumentException when the JSON does not fit the type
   */
  static Object fromJson(Object json, Type type) {
    return fromJson(json, type, null);
  }

  /**
   * Makes a Java value of a type from JSON (JP-D9 point 1, JP-D15): an absent or null value is an empty
   * {@code Optional} where the type is {@code Optional<T>}, a map may be keyed by an enum, and a value of type
   * {@code Object} is an {@code any} envelope.
   *
   * @param json the JSON value (see {@link Json})
   * @param type the Java type
   * @param iface the plugin interface, whose package and nested classes hold the records and enums that it declares;
   *   null for none
   * @return the value
   * @throws IllegalArgumentException when the JSON does not fit the type
   * @throws TengriInvalidCallException for an unknown key of an enum map, an any that is not allowed, or a record whose
   *   rule the values break (ES-D15 point 3)
   */
  static Object fromJson(Object json, Type type, Class<?> iface) {
    if (type instanceof ParameterizedType p) {
      Class<?> raw = (Class<?>) p.getRawType();
      if (raw == Optional.class) {
        return json == null ? Optional.empty() : Optional.of(fromJson(json, p.getActualTypeArguments()[0], iface));
      }
      if (json == null) return null;
      if (raw == List.class) {
        if (!(json instanceof List<?> list)) throw mismatch(json, type);
        List<Object> out = new ArrayList<>();
        for (Object item : list)
          out.add(fromJson(item, p.getActualTypeArguments()[0], iface));
        return out;
      }
      if (raw == Map.class) {
        if (!(json instanceof Map<?, ?> map)) throw mismatch(json, type);
        Type keyType = p.getActualTypeArguments()[0];
        Map<Object, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
          Object key = e.getKey();
          if (keyType instanceof Class<?> k && k.isEnum()) {
            key = null;
            for (Object constant : k.getEnumConstants())
              if (((Enum<?>) constant).name().equals(e.getKey())) key = constant;
            if (key == null) throw new TengriInvalidCallException("'" + e.getKey() + "' is not a constant of " + k
              .getSimpleName() + ", the key of a map");
          }
          out.put(key, fromJson(e.getValue(), p.getActualTypeArguments()[1], iface));
        }
        return out;
      }
      throw new IllegalArgumentException("the type " + type + " is not supported");
    }
    if (!(type instanceof Class<?> c)) throw new IllegalArgumentException("the type " + type + " is not supported");
    if (c == Optional.class && json == null) return Optional.empty();
    if (c == Object.class && json != null) return readAny(json, iface);
    if (json == null) return zero(c);
    if (c == long.class || c == Long.class) {
      if (json instanceof Long l) return l;
      if (json instanceof Double d && d == Math.rint(d) && !Double.isInfinite(d)) return d.longValue();
      throw mismatch(json, type);
    }
    if (c == double.class || c == Double.class) {
      if (json instanceof Number n) return n.doubleValue();
      throw mismatch(json, type);
    }
    if (c == boolean.class || c == Boolean.class) {
      if (json instanceof Boolean b) return b;
      throw mismatch(json, type);
    }
    if (c == String.class) {
      if (json instanceof String s) return s;
      throw mismatch(json, type);
    }
    if (c.isEnum()) {
      if (!(json instanceof String s)) throw mismatch(json, type);
      for (Object constant : c.getEnumConstants())
        if (((Enum<?>) constant).name().equals(s)) return constant;
      throw new IllegalArgumentException("'" + s + "' is not a constant of " + c.getSimpleName());
    }
    if (c.isRecord()) {
      if (!(json instanceof Map<?, ?> map)) throw mismatch(json, type);
      RecordComponent[] components = c.getRecordComponents();
      Class<?>[] types = new Class<?>[components.length];
      Object[] args = new Object[components.length];
      for (int i = 0; i < components.length; i++) {
        types[i] = components[i].getType();
        args[i] = fromJson(map.get(components[i].getName()), components[i].getGenericType(), iface);
      }
      try {
        Constructor<?> constructor = c.getDeclaredConstructor(types);
        constructor.setAccessible(true);
        return constructor.newInstance(args);
      }
      catch (InvocationTargetException ex) {
        // a violated rule of the record is the invalid-call error, whose message names the rule (ES-D15 point 3)
        if (ex.getCause() instanceof TengriInvalidCallException t) throw t;
        throw new IllegalArgumentException("the record " + c.getSimpleName() + " refused the values: " + ex
          .getCause());
      }
      catch (ReflectiveOperationException | RuntimeException ex) {
        throw new IllegalArgumentException("the record " + c.getSimpleName() + " cannot be made: " + ex);
      }
    }
    throw new IllegalArgumentException("the type " + c.getName() + " is not supported");
  }

  /** Reads the envelope {@code {type, value}} of an any (JH-D32, JP-D15 point 3). */
  private static Object readAny(Object json, Class<?> iface) {
    if (!(json instanceof Map<?, ?> map) || !(map.get("type") instanceof String tag) || !map.containsKey("value"))
      throw new TengriInvalidCallException("An any is the envelope {type, value}, and the JSON holds " + json);
    Set<Class<?>> declared = declared(iface);
    Tag node = new TagReader(tag).parse();
    if (node.kind == 'a') throw new TengriInvalidCallException(
      "The tag 'any' is not allowed: an any does not hold another any (ES-D23)");
    if (node.kind == '?') throw new TengriInvalidCallException("The tag '" + tag
      + "' is an optional; an any does not hold one");
    Object value;
    try {
      value = decode(node, map.get("value"), iface, tag);
    }
    catch (IllegalArgumentException ex) {
      throw new TengriInvalidCallException("The value of an any does not fit its tag '" + tag + "': " + ex
        .getMessage());
    }
    TengriAny.check(tag, value, declared);
    return value;
  }

  private static Object decode(Tag node, Object json, Class<?> iface, String tag) {
    if (json == null) throw new IllegalArgumentException("the value is null");
    switch (node.kind) {
      case 'a':
        return readAny(json, iface);
      case 'l': {
        if (!(json instanceof List<?> list)) throw mismatch(json, List.class);
        List<Object> out = new ArrayList<>();
        for (Object item : list)
          out.add(decode(node.element, item, iface, tag));
        return out;
      }
      case 'm': {
        if (!(json instanceof Map<?, ?> map)) throw mismatch(json, Map.class);
        Class<?> keyClass = node.name.equals("text") ? null : declaredClass(node.name, iface);
        Map<Object, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet())
          out.put(keyClass == null ? e.getKey() : fromJson(e.getKey(), keyClass, iface), decode(node.element, e
            .getValue(), iface, tag));
        return out;
      }
      case 'n':
        return switch (node.name) {
          case "int" -> fromJson(json, long.class, iface);
          case "float" -> fromJson(json, double.class, iface);
          case "bool" -> fromJson(json, boolean.class, iface);
          case "text" -> fromJson(json, String.class, iface);
          case "bytes", "file" -> throw new TengriInvalidCallException("The tag '" + tag
            + "' is bytes or a file reference, which JSON cannot carry");
          default -> fromJson(json, declaredClass(node.name, iface), iface);
        };
      default:
        throw new TengriInvalidCallException("The tag '" + tag + "' is not allowed in an any");
    }
  }

  private static Class<?> declaredClass(String name, Class<?> iface) {
    if (iface != null) {
      for (String candidate : new String[] {iface.getPackageName() + "." + name, iface.getName() + "$" + name}) {
        try {
          Class<?> c = Class.forName(candidate, false, iface.getClassLoader());
          if (declared(iface).contains(c)) return c;
        }
        catch (ClassNotFoundException | LinkageError ex) {
          // try the next place
        }
      }
    }
    throw new TengriInvalidCallException("The tag '" + name + "' is not a record or an enum that the interface declares");
  }

  /** A parsed tag: a name ('n'), an any ('a'), a list ('l'), a map ('m') or an optional ('?'). */
  private record Tag(char kind, String name, Tag element) {
  }

  /** Reads a tag in the schema notation: {@code name}, {@code [tag]}, {@code {name: tag}} and {@code tag?}. */
  private static final class TagReader {

    private final String mText;

    private int mIndex;

    TagReader(String text) {
      mText = text;
    }

    Tag parse() {
      Tag node = type();
      skip();
      if (mIndex < mText.length()) throw fault();
      return node;
    }

    private Tag type() {
      Tag node = atom();
      skip();
      while (mIndex < mText.length() && mText.charAt(mIndex) == '?') {
        node = new Tag('?', "?", node);
        mIndex++;
        skip();
      }
      return node;
    }

    private Tag atom() {
      skip();
      if (mIndex >= mText.length()) throw fault();
      char c = mText.charAt(mIndex);
      if (c == '[') {
        mIndex++;
        Tag element = type();
        expect(']');
        return new Tag('l', "[]", element);
      }
      if (c == '{') {
        mIndex++;
        String key = name();
        expect(':');
        Tag value = type();
        expect('}');
        return new Tag('m', key, value);
      }
      String name = name();
      return new Tag(name.equals("any") ? 'a' : 'n', name, null);
    }

    private String name() {
      skip();
      int start = mIndex;
      while (mIndex < mText.length() && Character.isLetterOrDigit(mText.charAt(mIndex)))
        mIndex++;
      if (start == mIndex) throw fault();
      return mText.substring(start, mIndex);
    }

    private void expect(char wanted) {
      skip();
      if (mIndex >= mText.length() || mText.charAt(mIndex) != wanted) throw fault();
      mIndex++;
    }

    private void skip() {
      while (mIndex < mText.length() && Character.isWhitespace(mText.charAt(mIndex)))
        mIndex++;
    }

    private TengriInvalidCallException fault() {
      return new TengriInvalidCallException("The tag '" + mText + "' is not a type (ES-D23)");
    }
  }

  /**
   * The JSON value of a response header that is a field of a record (JP-D9 point 2): its text, read as the type of the
   * field.
   *
   * @param record the return type of the method, which must be a record
   * @param field the name of the field
   * @param text the text of the header
   * @return a {@link Long}, a {@link Double}, a {@link Boolean} or the text
   * @throws IllegalArgumentException when the type is no record with the field, or the text does not fit the field
   */
  static Object fromHeader(Class<?> record, String field, String text) {
    if (!record.isRecord()) throw new IllegalArgumentException("headers fill the fields of a record, and "
      + record.getSimpleName() + " is not one");
    for (RecordComponent c : record.getRecordComponents()) {
      if (!c.getName().equals(field)) continue;
      Class<?> t = c.getType();
      try {
        if (t == long.class || t == Long.class) return Long.parseLong(text.trim());
        if (t == double.class || t == Double.class) return Double.parseDouble(text.trim());
        if (t == boolean.class || t == Boolean.class) return Boolean.parseBoolean(text.trim());
      }
      catch (NumberFormatException ex) {
        throw new IllegalArgumentException("the header text '" + text + "' does not fit the field '" + field + "'");
      }
      if (t == String.class || t.isEnum()) return text;
      throw new IllegalArgumentException("the field '" + field + "' of " + record.getSimpleName()
        + " cannot be filled from a header");
    }
    throw new IllegalArgumentException(record.getSimpleName() + " has no field '" + field + "'");
  }

  /**
   * @param c a class
   * @return the zero of a primitive class, null for any other
   */
  static Object zero(Class<?> c) {
    if (c == long.class) return 0L;
    if (c == double.class) return 0.0d;
    if (c == boolean.class) return Boolean.FALSE;
    if (c == int.class) return 0;
    return null;
  }

  private static IllegalArgumentException mismatch(Object json, Type type) {
    String kind = json instanceof Map ? "an object" : json instanceof List ? "an array" : json instanceof String
      ? "a text" : json instanceof Boolean ? "a boolean" : "a number";
    return new IllegalArgumentException("the JSON holds " + kind + ", which does not fit " + type.getTypeName());
  }
}
