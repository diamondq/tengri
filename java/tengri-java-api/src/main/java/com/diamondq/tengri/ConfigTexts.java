package com.diamondq.tengri;

import java.util.ArrayList;
import java.util.List;

/**
 * The encoding of a list of text in the value of a config entry of kind {@code texts} (EO-D43, JH-D66 point 1): one item
 * on each line. A newline in an item is {@code \n}, a carriage return {@code \r} and a backslash {@code \\}; a backslash
 * before any other character is an error. An item ends with a newline when it is written, so the empty list is the empty
 * text and a list of one empty item is a single newline. A reader accepts {@code \r\n} and {@code \r} as a line end and
 * a last item with no newline; a final newline is not an extra empty item.
 */
public final class ConfigTexts {

  private ConfigTexts() {
  }

  /**
   * Writes a list as the value of a {@code texts} entry (EO-D43 point 2).
   *
   * @param items the items
   * @return the text: each item escaped and followed by a newline
   * @throws TengriInvalidCallException if the list or an item is null
   */
  public static String encode(List<String> items) {
    if (items == null) throw new TengriInvalidCallException("The list of a texts value is null");
    StringBuilder out = new StringBuilder();
    for (String item : items) {
      if (item == null) throw new TengriInvalidCallException("An item of a texts value is null");
      for (int i = 0; i < item.length(); i++) {
        char c = item.charAt(i);
        switch (c) {
          case '\n' -> out.append("\\n");
          case '\r' -> out.append("\\r");
          case '\\' -> out.append("\\\\");
          default -> out.append(c);
        }
      }
      out.append('\n');
    }
    return out.toString();
  }

  /**
   * Reads the value of a {@code texts} entry (EO-D43 point 2).
   *
   * @param text the value
   * @return the items, in order; the empty text is the empty list
   * @throws TengriInvalidCallException if the text is null or has a backslash before a character other than {@code n},
   *           {@code r} or a backslash, or at its end
   */
  public static List<String> decode(String text) {
    if (text == null) throw new TengriInvalidCallException("The value of a texts entry is null");
    List<String> items = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean open = false;
    int n = text.length();
    for (int i = 0; i < n; i++) {
      char c = text.charAt(i);
      if (c == '\r' || c == '\n') {
        if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') i++;
        items.add(current.toString());
        current.setLength(0);
        open = false;
      }
      else if (c == '\\') {
        if (i + 1 >= n) throw new TengriInvalidCallException("A texts value ends with a backslash");
        char next = text.charAt(++i);
        switch (next) {
          case 'n' -> current.append('\n');
          case 'r' -> current.append('\r');
          case '\\' -> current.append('\\');
          default -> throw new TengriInvalidCallException("A texts value has a bad escape: a backslash before '" + next + "'");
        }
        open = true;
      }
      else {
        current.append(c);
        open = true;
      }
    }
    if (open) items.add(current.toString());
    return items;
  }
}
