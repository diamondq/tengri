package com.diamondq.tengri.shim.process;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks of the {@code methods} of a binding that the shim makes when it loads the file (EX-D5 point 3): a file that
 * breaks them is skipped with a logged warning (JP-D1). The shape of a method is {@code args}, {@code env}, {@code cwd},
 * {@code stdin}, {@code result}, {@code timeoutSeconds}, {@code maxOutputBytes}, {@code timeoutStop} and
 * {@code exitCodes} (EX-D5, EX-D6, EX-D7).
 *
 * <p>
 * When the Java interface of the file is known, a placeholder must name a parameter of the method, and a placeholder of
 * an optional parameter outside a group is an error. The shim knows a parameter to be optional from the Java type (a
 * boxed {@code Long}, {@code Double} or {@code Boolean} is only made for an optional value, JH-D12) and from the binding
 * itself (a parameter that a {@code when} or an {@code unless} of the method names can be absent).
 */
final class BindingCheck {

  /** A placeholder: {@code {name}}, with a name that starts with a letter (so {@code {{.Field}}} is not one). */
  static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_.-]*)\\}");

  static final Set<String> STDIN_ENCODINGS = Set.of("none", "bytes", "text", "json");

  static final Set<String> RESULT_ENCODINGS = Set.of("none", "text", "json", "bytes", "file");

  static final Set<String> FILE_AS = Set.of("bytes", "text", "json");

  private BindingCheck() {
  }

  /** Whether a placeholder name is one that the shim fills itself, other than a config entry. */
  static boolean isAllocated(String name) {
    return name.equals("tempDir") || name.equals("callId") || name.equals("instanceId");
  }

  /** Whether a placeholder name is the name of a config entry, {@code config.name}. */
  static boolean isConfig(String name) {
    return name.startsWith("config.") && name.length() > "config.".length();
  }

  /**
   * Checks the {@code methods} of a binding.
   *
   * @param binding the {@code binding} map of the plugin file
   * @param iface the Java interface of the plugin, or null when it is not known
   * @throws IllegalArgumentException with the reason, when the binding is not right
   */
  static void check(Map<?, ?> binding, Class<?> iface) {
    if (!(binding.get("methods") instanceof Map<?, ?> methods)) return;
    for (Map.Entry<?, ?> e : methods.entrySet()) {
      String name = String.valueOf(e.getKey());
      if (!(e.getValue() instanceof Map<?, ?> method))
        throw new IllegalArgumentException("the binding of the method '" + name + "' is not a map");
      Map<String, Class<?>> parameters = null;
      if (iface != null) parameters = parametersOf(iface, name);
      checkMethod(name, method, parameters);
    }
  }

  /** The parameters (name to type) of the method of that name, or null when it is missing, overloaded or unnamed. */
  private static Map<String, Class<?>> parametersOf(Class<?> iface, String name) {
    Method found = null;
    for (Method m : iface.getMethods()) {
      if (!m.getName().equals(name)) continue;
      if (found != null) return null;
      found = m;
    }
    if (found == null) return null;
    Map<String, Class<?>> result = new LinkedHashMap<>();
    for (Parameter p : found.getParameters()) {
      if (!p.isNamePresent()) return null;
      result.put(p.getName(), p.getType());
    }
    return result;
  }

  private static void checkMethod(String name, Map<?, ?> method, Map<String, Class<?>> parameters) {
    String where = "the method '" + name + "'";
    Set<String> optional = new HashSet<>();
    if (parameters != null) {
      for (Map.Entry<String, Class<?>> p : parameters.entrySet()) {
        Class<?> t = p.getValue();
        if (t == Long.class || t == Double.class || t == Boolean.class) optional.add(p.getKey());
      }
    }
    Object args = method.get("args");
    if (args != null && !(args instanceof List<?>)) throw new IllegalArgumentException(where + " has args that are not a list");
    if (args instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> group) {
          String param = groupParameter(group, where);
          if (parameters != null && !parameters.containsKey(param)) throw new IllegalArgumentException(where
            + " has a group of an unknown parameter '" + param + "'");
          optional.add(param);
        }
      }
    }
    if (args instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof String text) checkText(where, text, parameters, optional, null, true);
        else if (item instanceof Map<?, ?> group) {
          String param = groupParameter(group, where);
          boolean when = group.containsKey("when");
          if (!(group.get("args") instanceof List<?> inner)) throw new IllegalArgumentException(where
            + " has a group without an args list");
          for (Object a : inner) {
            if (!(a instanceof String text)) throw new IllegalArgumentException(where
              + " has a group with an item that is not text");
            checkText(where, text, parameters, optional, when ? param : null, true);
          }
        }
        else throw new IllegalArgumentException(where + " has an args item that is neither a text nor a group");
      }
    }
    checkEnv(where, method.get("env"), parameters);
    Object cwd = method.get("cwd");
    if (cwd != null) {
      if (!(cwd instanceof String text)) throw new IllegalArgumentException(where + " has a cwd that is not text");
      Object optIn = method.get("cwdFromParameter");
      if (optIn != null && !(optIn instanceof Boolean)) throw new IllegalArgumentException(where
        + " has a cwdFromParameter that is not a boolean (JX-D6)");
      if (Boolean.TRUE.equals(optIn)) checkText(where, text, parameters, optional, null, true);
      else {
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
          String p = m.group(1);
          if (!isConfig(p) && !isAllocated(p)) throw new IllegalArgumentException(where + " takes its cwd from the "
            + "placeholder '{" + p + "}'; a cwd that comes from a parameter is allowed only when the method sets "
            + "cwdFromParameter: true (JX-D6)");
        }
      }
    }
    else if (method.get("cwdFromParameter") != null && !(method.get("cwdFromParameter") instanceof Boolean))
      throw new IllegalArgumentException(where + " has a cwdFromParameter that is not a boolean (JX-D6)");
    checkStdin(where, method.get("stdin"), parameters);
    checkResult(where, method.get("result"), parameters, optional);
    positive(where, "timeoutSeconds", method.get("timeoutSeconds"));
    positive(where, "maxOutputBytes", method.get("maxOutputBytes"));
    Object stop = method.get("timeoutStop");
    if (stop != null) {
      if (!(stop instanceof List<?> list)) throw new IllegalArgumentException(where + " has a timeoutStop that is not a "
        + "list");
      for (Object a : list) {
        if (!(a instanceof String text)) throw new IllegalArgumentException(where + " has a timeoutStop item that is "
          + "not text");
        checkText(where, text, parameters, Set.of(), null, false);
      }
    }
    Object codes = method.get("exitCodes");
    if (codes != null) {
      if (!(codes instanceof Map<?, ?> m)) throw new IllegalArgumentException(where + " has exitCodes that are not a map");
      Object ok = m.get("ok");
      if (ok != null) {
        if (!(ok instanceof List<?> list)) throw new IllegalArgumentException(where + " has an exitCodes ok that is not a "
          + "list");
        for (Object c : list)
          if (!(c instanceof Integer)) throw new IllegalArgumentException(where + " has an exitCodes ok that is not a "
            + "list of whole numbers");
      }
    }
  }

  private static String groupParameter(Map<?, ?> group, String where) {
    boolean when = group.containsKey("when");
    boolean unless = group.containsKey("unless");
    if (when == unless) throw new IllegalArgumentException(where + " has a group with neither or both of when and unless");
    Object name = group.get(when ? "when" : "unless");
    if (!(name instanceof String s) || s.isBlank()) throw new IllegalArgumentException(where
      + " has a group whose parameter is not a name");
    return s.trim();
  }

  /**
   * Checks the placeholders of a text.
   *
   * @param where the method, for the message
   * @param text the text
   * @param parameters the parameters of the method, or null when they are not known
   * @param optional the names of the optional parameters
   * @param allowed the one optional parameter that the group of this text names, or null
   * @param strict true for args and the {@code path} of a result, where an optional parameter outside a group is an
   *   error
   */
  private static void checkText(String where, String text, Map<String, Class<?>> parameters, Set<String> optional,
    String allowed, boolean strict) {
    Matcher m = PLACEHOLDER.matcher(text);
    while (m.find()) {
      String p = m.group(1);
      if (isConfig(p) || isAllocated(p)) continue;
      if (p.equals("port") || p.startsWith("port.")) throw new IllegalArgumentException(where + " uses '{" + p
        + "}', which only a service has");
      if (parameters != null && !parameters.containsKey(p)) throw new IllegalArgumentException(where
        + " has the placeholder '{" + p + "}', which is no parameter of the method");
      if (strict && optional.contains(p) && !p.equals(allowed)) throw new IllegalArgumentException(where
        + " has the placeholder '{" + p + "}' of an optional parameter outside a group of it (EX-D5 point 3)");
    }
  }

  private static void checkEnv(String where, Object env, Map<String, Class<?>> parameters) {
    if (env == null) return;
    if (!(env instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has an env that is not a map");
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!(e.getKey() instanceof String name) || name.isBlank() || name.contains("{") || name.contains("="))
        throw new IllegalArgumentException(where + " has an env name that is not plain text; a name may not come from a "
          + "placeholder (EX-D5 point 4)");
      if (!(e.getValue() instanceof String value)) throw new IllegalArgumentException(where + " has the env value of '"
        + name + "' that is not text");
      checkText(where, value, parameters, Set.of(), null, false);
    }
  }

  private static void checkStdin(String where, Object stdin, Map<String, Class<?>> parameters) {
    if (stdin == null) return;
    if (!(stdin instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has a stdin that is not a map");
    Object encoding = map.get("encoding") == null ? "none" : map.get("encoding");
    if (!(encoding instanceof String e) || !STDIN_ENCODINGS.contains(e)) throw new IllegalArgumentException(where
      + " has the stdin encoding '" + encoding + "', which is not none, bytes, text or json");
    switch (e) {
      case "bytes", "text" -> parameter(where, "stdin", map.get("param"), parameters);
      case "json" -> {
        boolean fields = map.containsKey("fields");
        boolean param = map.containsKey("param");
        if (fields == param) throw new IllegalArgumentException(where + " has a json stdin with neither or both of fields "
          + "and param");
        if (param) parameter(where, "stdin", map.get("param"), parameters);
        else if (!(map.get("fields") instanceof Map<?, ?>)) throw new IllegalArgumentException(where
          + " has stdin fields that are not a map");
      }
      default -> {
      }
    }
  }

  private static void parameter(String where, String what, Object name, Map<String, Class<?>> parameters) {
    if (!(name instanceof String s) || s.isBlank()) throw new IllegalArgumentException(where + " has a " + what
      + " without a param");
    if (parameters != null && !parameters.containsKey(s.trim())) throw new IllegalArgumentException(where + " has a "
      + what + " of an unknown parameter '" + s + "'");
  }

  private static void checkResult(String where, Object result, Map<String, Class<?>> parameters,
    Set<String> optional) {
    if (result == null) return;
    if (!(result instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has a result that is not a map");
    if (!(map.get("encoding") instanceof String e) || !RESULT_ENCODINGS.contains(e)) throw new IllegalArgumentException(
      where + " has a result encoding that is not none, text, json, bytes or file");
    if (e.equals("json") && map.get("path") != null && !(map.get("path") instanceof String))
      throw new IllegalArgumentException(where + " has a json result path that is not text");
    if (e.equals("file")) {
      if (!(map.get("path") instanceof String path) || path.isBlank()) throw new IllegalArgumentException(where
        + " has a file result without a path");
      if (!(map.get("as") instanceof String as) || !FILE_AS.contains(as)) throw new IllegalArgumentException(where
        + " has a file result whose as is not bytes, text or json");
      checkText(where, path, parameters, optional, null, true);
    }
  }

  private static void positive(String where, String key, Object value) {
    if (value == null) return;
    if (!(value instanceof Integer i && i > 0) && !(value instanceof Long l && l > 0)) throw new IllegalArgumentException(
      where + " has a " + key + " that is not a positive whole number");
  }
}
