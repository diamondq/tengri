package com.diamondq.tengri.shim.process;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small JSON reader and writer for the bodies of the shim. A value is a {@link Map} (an object, in order), a
 * {@link List}, a {@link String}, a {@link Long} or a {@link Double}, a {@link Boolean} or null.
 */
final class Json {

  private final String mText;

  private int mPos;

  private Json(String text) {
    mText = text;
  }

  /**
   * Reads a JSON text.
   *
   * @param text the JSON text
   * @return the value
   * @throws IllegalArgumentException when the text is not one JSON value
   */
  static Object parse(String text) {
    Json json = new Json(text);
    json.skip();
    Object value = json.value(0);
    json.skip();
    if (json.mPos != text.length()) throw json.error("unexpected text after the value");
    return value;
  }

  private IllegalArgumentException error(String what) {
    return new IllegalArgumentException("not JSON: " + what + " at " + mPos);
  }

  private void skip() {
    while (mPos < mText.length() && " \t\r\n".indexOf(mText.charAt(mPos)) >= 0)
      mPos++;
  }

  private Object value(int depth) {
    if (depth > 200) throw error("nested too deep");
    if (mPos >= mText.length()) throw error("the text ends");
    char c = mText.charAt(mPos);
    if (c == '{') return object(depth);
    if (c == '[') return array(depth);
    if (c == '"') return string();
    if (mText.startsWith("true", mPos)) {
      mPos += 4;
      return Boolean.TRUE;
    }
    if (mText.startsWith("false", mPos)) {
      mPos += 5;
      return Boolean.FALSE;
    }
    if (mText.startsWith("null", mPos)) {
      mPos += 4;
      return null;
    }
    return number();
  }

  private Map<String, Object> object(int depth) {
    Map<String, Object> result = new LinkedHashMap<>();
    mPos++;
    skip();
    if (mPos < mText.length() && mText.charAt(mPos) == '}') {
      mPos++;
      return result;
    }
    while (true) {
      skip();
      if (mPos >= mText.length() || mText.charAt(mPos) != '"') throw error("a name is expected");
      String name = string();
      skip();
      if (mPos >= mText.length() || mText.charAt(mPos) != ':') throw error("':' is expected");
      mPos++;
      skip();
      result.put(name, value(depth + 1));
      skip();
      if (mPos >= mText.length()) throw error("the text ends");
      char c = mText.charAt(mPos++);
      if (c == '}') return result;
      if (c != ',') throw error("',' or '}' is expected");
    }
  }

  private List<Object> array(int depth) {
    List<Object> result = new ArrayList<>();
    mPos++;
    skip();
    if (mPos < mText.length() && mText.charAt(mPos) == ']') {
      mPos++;
      return result;
    }
    while (true) {
      skip();
      result.add(value(depth + 1));
      skip();
      if (mPos >= mText.length()) throw error("the text ends");
      char c = mText.charAt(mPos++);
      if (c == ']') return result;
      if (c != ',') throw error("',' or ']' is expected");
    }
  }

  private String string() {
    StringBuilder sb = new StringBuilder();
    mPos++;
    while (true) {
      if (mPos >= mText.length()) throw error("the text ends in a string");
      char c = mText.charAt(mPos++);
      if (c == '"') return sb.toString();
      if (c != '\\') {
        sb.append(c);
        continue;
      }
      if (mPos >= mText.length()) throw error("the text ends in a string");
      char e = mText.charAt(mPos++);
      switch (e) {
        case '"', '\\', '/' -> sb.append(e);
        case 'b' -> sb.append('\b');
        case 'f' -> sb.append('\f');
        case 'n' -> sb.append('\n');
        case 'r' -> sb.append('\r');
        case 't' -> sb.append('\t');
        case 'u' -> {
          if (mPos + 4 > mText.length()) throw error("a short \\u escape");
          try {
            sb.append((char) Integer.parseInt(mText.substring(mPos, mPos + 4), 16));
          }
          catch (NumberFormatException ex) {
            throw error("a bad \\u escape");
          }
          mPos += 4;
        }
        default -> throw error("a bad escape");
      }
    }
  }

  private Object number() {
    int start = mPos;
    while (mPos < mText.length() && "+-0123456789.eE".indexOf(mText.charAt(mPos)) >= 0)
      mPos++;
    String n = mText.substring(start, mPos);
    if (n.isEmpty()) throw error("a value is expected");
    try {
      if (n.indexOf('.') < 0 && n.indexOf('e') < 0 && n.indexOf('E') < 0) {
        try {
          return Long.parseLong(n);
        }
        catch (NumberFormatException ex) {
          return new BigDecimal(n).doubleValue();
        }
      }
      return Double.parseDouble(n);
    }
    catch (NumberFormatException ex) {
      throw error("a bad number");
    }
  }

  /**
   * Writes a value as JSON.
   *
   * @param value a map, list, text, number, boolean or null
   * @return the JSON text
   */
  static String write(Object value) {
    StringBuilder sb = new StringBuilder();
    write(value, sb);
    return sb.toString();
  }

  private static void write(Object value, StringBuilder sb) {
    if (value == null) sb.append("null");
    else if (value instanceof Boolean || value instanceof Number) sb.append(value);
    else if (value instanceof Map<?, ?> map) {
      sb.append('{');
      boolean first = true;
      for (Map.Entry<?, ?> e : map.entrySet()) {
        if (!first) sb.append(',');
        first = false;
        string(String.valueOf(e.getKey()), sb);
        sb.append(':');
        write(e.getValue(), sb);
      }
      sb.append('}');
    }
    else if (value instanceof List<?> list) {
      sb.append('[');
      boolean first = true;
      for (Object item : list) {
        if (!first) sb.append(',');
        first = false;
        write(item, sb);
      }
      sb.append(']');
    }
    else string(String.valueOf(value), sb);
  }

  private static void string(String s, StringBuilder sb) {
    sb.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> sb.append("\\\"");
        case '\\' -> sb.append("\\\\");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
          else sb.append(c);
        }
      }
    }
    sb.append('"');
  }
}
