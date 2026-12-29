package com.diamondq.tengri;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A parsed capability filter (ES-D11): a string in the style of an OSGi service filter, such as
 * {@code (&(gpu=true)(version>=2))}. It compares the capabilities of a descriptor (ES-D5) with {@code =}, {@code >=}
 * and {@code <=}, and combines the comparisons with {@code &}, {@code |} and {@code !}. It reads only the capabilities,
 * so no component needs to be started. A filter is immutable, and the same string gives the same result in every call.
 *
 * <p>
 * The capabilities are a map from a capability name to its value, which is a {@link Boolean}, an integer
 * ({@link Long}, {@link Integer}, {@link Short} or {@link Byte}), a {@link String} or a {@link List} of strings. A
 * comparison is false when the name is not in the map, or when the text on the right of the operator cannot be read as
 * the type of the value. For a list, a comparison is true when it is true for any element. A boolean has only
 * {@code =}; {@code >=} and {@code <=} on a boolean are false. Text is compared in the order of {@link String#compareTo}.
 * In the text on the right, a backslash makes the next character literal (so {@code \(}, {@code \)} and {@code \\}).
 * Whitespace is allowed between the parts of a filter, and is part of a value.
 *
 * <p>
 * A capability that has no value (an optional one that is absent, ES-D26) is not in the map, so a comparison on it is
 * false and {@code !} of it is true. The presence test {@code (name=*)} is true when the map has a value for the name.
 * Any other {@code *} in a value is a literal, and {@code \*} is a literal {@code *}.
 */
public abstract class CapabilityFilter {

  private final String mSource;

  private CapabilityFilter(String source) {
    mSource = source;
  }

  /**
   * Parses a filter string.
   *
   * @param filter the filter string
   * @return the parsed filter
   * @throws CapabilityFilterException when the string is malformed, with the position of the fault
   * @throws TengriInvalidCallException when the string is null
   */
  public static CapabilityFilter parse(String filter) {
    if (filter == null) throw new TengriInvalidCallException("The capability filter is null");
    return new Parser(filter).parseAll();
  }

  /**
   * @param capabilities the capabilities of a descriptor, by name
   * @return true when the capabilities satisfy the filter
   */
  public final boolean matches(Map<String, ?> capabilities) {
    return matches(capabilities, null);
  }

  /**
   * Matches with the capability types of a contract (ES-D21 point 2, JH-D33 point 2), such as the {@code TYPES} of
   * the generated typed capabilities record: a capability name to its type as the schema writes it ({@code bool},
   * {@code int}, {@code text}, {@code [text]}, the name of an enum or {@code [Enum]}). A capability whose type is an
   * enum or a list of one is compared by name, and {@code >=} and {@code <=} are false on it. A name that is not in the
   * types, and a null map, compare as text, as {@link #matches(Map)} does.
   *
   * @param capabilities the capabilities of a descriptor or an instance, by name
   * @param types the capability types of the contract, or null
   * @return true when the capabilities satisfy the filter
   */
  public final boolean matches(Map<String, ?> capabilities, Map<String, String> types) {
    if (capabilities == null) throw new TengriInvalidCallException("The capabilities are null");
    return eval(capabilities, types);
  }

  private static boolean isEnum(Map<String, String> types, String name) {
    if (types == null) return false;
    String type = types.get(name);
    if (type == null) return false;
    type = type.replaceAll("\\s+", "");
    // an optional type keeps its '?' in TYPES (ES-D26 point 1)
    if (type.endsWith("?")) type = type.substring(0, type.length() - 1);
    return !(type.equals("bool") || type.equals("int") || type.equals("text") || type.equals("[text]"));
  }

  /**
   * @return the filter string it was parsed from
   */
  @Override
  public final String toString() {
    return mSource;
  }

  abstract boolean eval(Map<String, ?> capabilities, Map<String, String> types);

  /**
   * The filter of a null or blank filter, which matches every component and every instance (EO-D21 point 1). No filter
   * string is parsed.
   *
   * @return a filter that matches everything
   */
  static CapabilityFilter matchAll() {
    return new CapabilityFilter("") {
      @Override
      boolean eval(Map<String, ?> capabilities, Map<String, String> types) {
        return true;
      }
    };
  }

  private static final class And extends CapabilityFilter {
    private final List<CapabilityFilter> mParts;

    And(String source, List<CapabilityFilter> parts) {
      super(source);
      mParts = parts;
    }

    @Override
    boolean eval(Map<String, ?> capabilities, Map<String, String> types) {
      for (CapabilityFilter part : mParts)
        if (!part.eval(capabilities, types)) return false;
      return true;
    }
  }

  private static final class Or extends CapabilityFilter {
    private final List<CapabilityFilter> mParts;

    Or(String source, List<CapabilityFilter> parts) {
      super(source);
      mParts = parts;
    }

    @Override
    boolean eval(Map<String, ?> capabilities, Map<String, String> types) {
      for (CapabilityFilter part : mParts)
        if (part.eval(capabilities, types)) return true;
      return false;
    }
  }

  private static final class Not extends CapabilityFilter {
    private final CapabilityFilter mPart;

    Not(String source, CapabilityFilter part) {
      super(source);
      mPart = part;
    }

    @Override
    boolean eval(Map<String, ?> capabilities, Map<String, String> types) {
      return !mPart.eval(capabilities, types);
    }
  }

  private enum Op {
    EQ, GE, LE
  }

  /**
   * The presence test {@code (name=*)} (ES-D26 point 4): true when the capabilities hold a value for the name.
   */
  private static final class Presence extends CapabilityFilter {
    private final String mName;

    Presence(String source, String name) {
      super(source);
      mName = name;
    }

    @Override
    boolean eval(Map<String, ?> capabilities, Map<String, String> types) {
      return capabilities.get(mName) != null;
    }
  }

  private static final class Compare extends CapabilityFilter {
    private final String mName;
    private final Op mOp;
    private final String mText;

    Compare(String source, String name, Op op, String text) {
      super(source);
      mName = name;
      mOp = op;
      mText = text;
    }

    @Override
    boolean eval(Map<String, ?> capabilities, Map<String, String> types) {
      Object value = capabilities.get(mName);
      if (value == null) return false;
      boolean isEnum = isEnum(types, mName);
      if (value instanceof List<?> list) {
        for (Object element : list)
          if (element instanceof String s && compareScalar(s, isEnum)) return true;
        return false;
      }
      return compareScalar(value, isEnum);
    }

    private boolean compareScalar(Object value, boolean isEnum) {
      if (isEnum) {
        // an enum is compared by name: = works, >= and <= are false, as on a boolean (ES-D21 point 2)
        return mOp == Op.EQ && value instanceof String s && s.equals(mText);
      }
      int order;
      if (value instanceof Boolean b) {
        if (mOp != Op.EQ) return false;
        if (mText.equals("true")) return b;
        if (mText.equals("false")) return !b;
        return false;
      } else if (value instanceof Long || value instanceof Integer || value instanceof Short
        || value instanceof Byte) {
        long expected;
        try {
          expected = Long.parseLong(mText.trim());
        }
        catch (NumberFormatException ex) {
          return false;
        }
        order = Long.compare(((Number) value).longValue(), expected);
      } else if (value instanceof String s) {
        order = s.compareTo(mText);
      } else {
        return false;
      }
      return switch (mOp) {
        case EQ -> order == 0;
        case GE -> order >= 0;
        case LE -> order <= 0;
      };
    }
  }

  private static final class Parser {
    private final String mText;
    private int mPos;

    Parser(String text) {
      mText = text;
    }

    CapabilityFilter parseAll() {
      skipSpace();
      CapabilityFilter result = parseFilter();
      skipSpace();
      if (mPos < mText.length()) throw fault(mPos, "unexpected text after the end of the filter");
      return result;
    }

    private CapabilityFilterException fault(int position, String reason) {
      return new CapabilityFilterException(mText, position, reason);
    }

    private void skipSpace() {
      while (mPos < mText.length() && Character.isWhitespace(mText.charAt(mPos)))
        mPos++;
    }

    private CapabilityFilter parseFilter() {
      if (mPos >= mText.length()) throw fault(mPos, "a filter is expected, but the string ends");
      if (mText.charAt(mPos) != '(') throw fault(mPos, "'(' is expected");
      int start = mPos;
      mPos++;
      skipSpace();
      if (mPos >= mText.length()) throw fault(mPos, "the filter ends after '('");
      char c = mText.charAt(mPos);
      CapabilityFilter result;
      if (c == '&' || c == '|') {
        mPos++;
        List<CapabilityFilter> parts = new ArrayList<>();
        skipSpace();
        while (mPos < mText.length() && mText.charAt(mPos) == '(') {
          parts.add(parseFilter());
          skipSpace();
        }
        if (parts.isEmpty()) throw fault(mPos, "'" + c + "' needs at least one filter");
        expectClose();
        String source = mText.substring(start, mPos);
        result = (c == '&') ? new And(source, List.copyOf(parts)) : new Or(source, List.copyOf(parts));
      } else if (c == '!') {
        mPos++;
        skipSpace();
        CapabilityFilter part = parseFilter();
        skipSpace();
        expectClose();
        result = new Not(mText.substring(start, mPos), part);
      } else {
        result = parseCompare(start);
      }
      return result;
    }

    private void expectClose() {
      if (mPos >= mText.length()) throw fault(mPos, "')' is expected, but the string ends");
      if (mText.charAt(mPos) != ')') throw fault(mPos, "')' is expected");
      mPos++;
    }

    private CapabilityFilter parseCompare(int start) {
      int nameStart = mPos;
      while (mPos < mText.length()) {
        char c = mText.charAt(mPos);
        if (c == '=' || c == '>' || c == '<' || c == '(' || c == ')' || c == '&' || c == '|' || c == '!'
          || c == '\\' || Character.isWhitespace(c))
          break;
        mPos++;
      }
      String name = mText.substring(nameStart, mPos);
      if (name.isEmpty()) throw fault(mPos, "a capability name is expected");
      skipSpace();
      if (mPos >= mText.length()) throw fault(mPos, "an operator is expected, but the string ends");
      Op op;
      char c = mText.charAt(mPos);
      if (c == '=') {
        op = Op.EQ;
        mPos++;
      } else if ((c == '>' || c == '<') && mPos + 1 < mText.length() && mText.charAt(mPos + 1) == '=') {
        op = (c == '>') ? Op.GE : Op.LE;
        mPos += 2;
      } else {
        throw fault(mPos, "'=', '>=' or '<=' is expected");
      }
      StringBuilder value = new StringBuilder();
      int valueStart = mPos;
      boolean bareStar = false;
      while (true) {
        if (mPos >= mText.length()) throw fault(mPos, "')' is expected, but the string ends");
        char v = mText.charAt(mPos);
        if (v == ')') break;
        if (v == '(') throw fault(mPos, "'(' must be escaped in a value");
        if (v == '\\') {
          if (mPos + 1 >= mText.length()) throw fault(mPos, "a character is expected after '\\'");
          value.append(mText.charAt(mPos + 1));
          mPos += 2;
        } else {
          value.append(v);
          mPos++;
        }
      }
      // the whole value is one unescaped '*': the presence test; any other '*' is a literal (ES-D26 point 4)
      bareStar = op == Op.EQ && mText.startsWith("*", valueStart) && mPos == valueStart + 1;
      mPos++;
      String source = mText.substring(start, mPos);
      if (bareStar) return new Presence(source, name);
      return new Compare(source, name, op, value.toString());
    }
  }
}
