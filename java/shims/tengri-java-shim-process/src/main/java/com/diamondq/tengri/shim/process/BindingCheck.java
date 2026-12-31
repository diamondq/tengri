package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.ContractMethod;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks of the {@code methods} of a binding that the shim makes when it loads the file (EX-D5 point 3): a file that
 * breaks them is a failing candidate (EX-D23, JX-D13). The shape of a method is {@code args}, {@code env}, {@code cwd},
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

  static final Set<String> RESULT_ENCODINGS = Set.of("none", "text", "json", "bytes", "file", "handle");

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
   * @param binding the {@code binding} map of the component file
   * @param iface the Java interface of the component, or null when it is not known
   * @throws IllegalArgumentException with the reason, when the binding is not right
   */
  static void check(Map<?, ?> binding, Class<?> iface) {
    if (binding.get("service") instanceof Map<?, ?> service && !(binding.get("methods") instanceof Map<?, ?>)) {
      // EX-D23 point 2: a report beside a service is refused, and the reason names the key
      if (binding.containsKey("report")) throw new IllegalArgumentException("the binding has a 'report' beside the "
        + "'service', and a service binding has no working report (EX-D23 point 2)");
      checkService(service);
      return;
    }
    checkReport("the binding", binding, Map.of("described", Object.class), iface);
    if (!(binding.get("methods") instanceof Map<?, ?> methods)) return;
    for (Map.Entry<?, ?> e : methods.entrySet()) {
      String name = String.valueOf(e.getKey());
      if (!(e.getValue() instanceof Map<?, ?> method))
        throw new IllegalArgumentException("the binding of the method '" + name + "' is not a map");
      Map<String, Class<?>> parameters = null;
      if (iface != null) parameters = parametersOf(iface, name);
      checkMethod(name, method, parameters, iface);
    }
  }

  /**
   * Checks the {@code report} entry of a binding, of a nested binding or of a service (EX-D15 point 1): a command in
   * the form of a method with the parameter {@code described}, whose result is none or json.
   *
   * @param where what holds the entry, for an error
   * @param holder the map that may have {@code report}
   * @param parameters the parameters that the command may use
   */
  private static void checkReport(String where, Map<?, ?> holder, Map<String, Class<?>> parameters, Class<?> iface) {
    Object report = holder.get("report");
    if (report == null) return;
    if (!(report instanceof Map<?, ?> command)) throw new IllegalArgumentException(where + " has a report that is not a map");
    checkMethod("report", command, parameters, iface);
    if (command.get("result") instanceof Map<?, ?> result && !"json".equals(result.get("encoding")) && !"none".equals(result
      .get("encoding"))) throw new IllegalArgumentException(where + " has a report whose result is not json or none "
        + "(EX-D15 point 1)");
  }

  // ---- the service (EX-D4, EX-D8, JX-D4, JX-D8) ----

  static final Set<String> RESTART_POLICIES = Set.of("never", "on-failure");

  private static final Pattern PORT_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_-]*");

  /**
   * Checks the {@code service} of a binding (EX-D8): {@code launch}, {@code ready}, {@code stop}, {@code exports},
   * {@code ports} and {@code restartPolicy}. A service has no parameters, so a placeholder is {@code {config.name}},
   * {@code {tempDir}}, {@code {instanceId}}, {@code {port}} or {@code {port.<name>}} of a name in {@code ports}.
   *
   * @param service the {@code service} map of the binding
   * @throws IllegalArgumentException with the reason, when the service is not right
   */
  static void checkService(Map<?, ?> service) {
    String where = "the service";
    Set<String> ports = new HashSet<>();
    Object portList = service.get("ports");
    if (portList != null) {
      if (!(portList instanceof List<?> list) || list.isEmpty()) throw new IllegalArgumentException(where
        + " has ports that are not a non-empty list of names (EX-D8 point 4)");
      for (Object item : list) {
        if (!(item instanceof String name) || !PORT_NAME.matcher(name).matches()) throw new IllegalArgumentException(
          where + " has a port name that is not a plain name (EX-D8 point 4)");
        if (!ports.add(name)) throw new IllegalArgumentException(where + " names the port '" + name + "' twice");
      }
    }
    if (!(service.get("launch") instanceof Map<?, ?> launch)) throw new IllegalArgumentException(where
      + " has no launch map (EX-D8 point 1)");
    if (!(launch.get("args") instanceof List<?> args)) throw new IllegalArgumentException(where
      + " has a launch without an args list (EX-D8 point 1)");
    serviceTexts(where + " launch args", args, ports);
    serviceEnv(where + " launch", launch.get("env"), ports);
    if (launch.get("cwd") != null) {
      if (!(launch.get("cwd") instanceof String cwd)) throw new IllegalArgumentException(where
        + " has a launch cwd that is not text");
      serviceText(where + " launch cwd", cwd, ports);
    }
    Object ready = service.get("ready");
    if (ready != null) checkReady(where, ready, ports);
    Object stop = service.get("stop");
    if (stop != null) {
      if (!(stop instanceof Map<?, ?> map) || !(map.get("args") instanceof List<?> list)) throw new IllegalArgumentException(
        where + " has a stop that is not a map with an args list (EX-D8 point 3)");
      serviceTexts(where + " stop args", list, ports);
      positive(where + " stop", "graceSeconds", map.get("graceSeconds"));
    }
    Set<String> found = checkDiscover(where, service.get("discover"), ports);
    Object exports = service.get("exports");
    if (exports != null) {
      if (!(exports instanceof Map<?, ?> map)) throw new IllegalArgumentException(where
        + " has exports that are not a map (EX-D8 point 4)");
      for (Map.Entry<?, ?> e : map.entrySet()) {
        if (!(e.getKey() instanceof String key) || key.isBlank() || !(e.getValue() instanceof String value))
          throw new IllegalArgumentException(where + " has exports that are not a map of text to text (EX-D8 point 4)");
        serviceText(where + " export '" + key + "'", value, ports, found);
      }
    }
    Object policy = service.get("restartPolicy");
    if (policy != null && !(policy instanceof String s && RESTART_POLICIES.contains(s))) throw new IllegalArgumentException(
      where + " has the restartPolicy '" + policy + "', which is not never or on-failure (EX-D8 point 5)");
  }

  /**
   * Checks the {@code discover} of a service (EX-D21, EX-D22 points 1 and 2).
   *
   * @return the names of {@code values}, which {@code exports} may use as {@code {found.<name>}}
   */
  private static Set<String> checkDiscover(String where, Object discover, Set<String> ports) {
    if (discover == null) return Set.of();
    String at = where + " discover";
    if (!(discover instanceof Map<?, ?> map)) throw new IllegalArgumentException(at + " is not a map (EX-D22 point 1)");
    if (!(map.get("args") instanceof List<?> args)) throw new IllegalArgumentException(at
      + " has no args list (EX-D22 point 1)");
    serviceTexts(at + " args", args, ports);
    serviceEnv(at, map.get("env"), ports);
    if (map.get("cwd") != null) {
      if (!(map.get("cwd") instanceof String cwd)) throw new IllegalArgumentException(at + " has a cwd that is not text");
      serviceText(at + " cwd", cwd, ports);
    }
    positive(at, "timeoutSeconds", map.get("timeoutSeconds"));
    if (!(map.get("values") instanceof Map<?, ?> values) || values.isEmpty()) throw new IllegalArgumentException(at
      + " has values that are not a non-empty map (EX-D22 point 1)");
    Set<String> names = new HashSet<>();
    for (Map.Entry<?, ?> e : values.entrySet()) {
      if (!(e.getKey() instanceof String name)) throw new IllegalArgumentException(at + " has a value name " + e.getKey()
        + " that YAML reads as " + (e.getKey() instanceof Boolean ? "a boolean" : "a value that is not text")
        + ", not as a name: write the name in quotes, such as \"on\" (JX-I24, EX-D22 point 2)");
      if (!PORT_NAME.matcher(name).matches()) throw new IllegalArgumentException(at
        + " has a value name that is not a plain name (EX-D22 point 2)");
      if (!(e.getValue() instanceof Map<?, ?> how) || how.size() != 1 || !(how.get("match") instanceof String
        || how.get("path") instanceof String)) throw new IllegalArgumentException(at + " value '" + name
          + "' is not exactly one of match and path, as text (EX-D22 point 1)");
      if (how.get("match") instanceof String match) {
        Pattern pattern;
        try {
          pattern = portablePattern(match);
        }
        catch (IllegalArgumentException ex) {
          throw new IllegalArgumentException(at + " value '" + name + "' has a match '" + match + "' that is not "
            + "portable (EX-D22 point 1): " + ex.getMessage());
        }
        if (pattern.matcher("").groupCount() < 1) throw new IllegalArgumentException(at + " value '" + name
          + "' has a match with no capture group (EX-D22 point 1)");
      }
      else if (!((String) how.get("path")).matches("[^.\\s]+(\\.[^.\\s]+)*")) throw new IllegalArgumentException(at
        + " value '" + name + "' has a path that is not a dotted path of plain names (EX-D22 point 1)");
      names.add(name);
    }
    return names;
  }

  private static void checkReady(String where, Object ready, Set<String> ports) {
    if (!(ready instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has a ready that is not a map");
    List<String> kinds = new java.util.ArrayList<>();
    for (String kind : List.of("health", "tcp", "http", "stdout"))
      if (map.containsKey(kind)) kinds.add(kind);
    if (kinds.size() != 1) throw new IllegalArgumentException(where + " has a ready with " + (kinds.isEmpty()
      ? "none" : "more than one") + " of health, tcp, http and stdout (EX-D8 point 2)");
    positive(where + " ready", "timeoutSeconds", map.get("timeoutSeconds"));
    positive(where + " ready", "intervalMillis", map.get("intervalMillis"));
    String kind = kinds.get(0);
    if (!(map.get(kind) instanceof Map<?, ?> check)) throw new IllegalArgumentException(where + " has a ready " + kind
      + " that is not a map");
    switch (kind) {
      case "health" -> {
        if (!(check.get("args") instanceof List<?> args)) throw new IllegalArgumentException(where
          + " has a ready health without an args list");
        serviceTexts(where + " ready health args", args, ports);
        okStatuses(where + " ready health", check.get("ok"), 0, Integer.MAX_VALUE);
        positive(where + " ready health", "timeoutSeconds", check.get("timeoutSeconds"));
      }
      case "tcp" -> {
        if (!(check.get("port") instanceof String port) || port.isBlank()) throw new IllegalArgumentException(where
          + " has a ready tcp without a port");
        serviceText(where + " ready tcp port", port, ports);
      }
      case "http" -> {
        if (!(check.get("url") instanceof String url) || url.isBlank()) throw new IllegalArgumentException(where
          + " has a ready http without a url");
        if (!url.startsWith("http://")) throw new IllegalArgumentException(where + " has a ready http url that is not "
          + "plain http://; a service that needs TLS uses health or tcp (EX-D8 point 2)");
        serviceText(where + " ready http url", url, ports);
        okStatuses(where + " ready http", check.get("ok"), 100, 599);
      }
      default -> {
        if (!(check.get("pattern") instanceof String pattern) || pattern.isEmpty()) throw new IllegalArgumentException(
          where + " has a ready stdout without a pattern");
        try {
          portablePattern(pattern);
        }
        catch (IllegalArgumentException ex) {
          throw new IllegalArgumentException(where + " has a ready stdout pattern '" + pattern + "' that is not "
            + "portable (EX-D8 point 2): " + ex.getMessage());
        }
      }
    }
  }

  private static void okStatuses(String where, Object ok, int min, int max) {
    if (ok == null) return;
    if (!(ok instanceof List<?> list) || list.isEmpty()) throw new IllegalArgumentException(where
      + " has an ok that is not a non-empty list of whole numbers");
    for (Object c : list)
      if (!(c instanceof Integer i) || i < min || i > max) throw new IllegalArgumentException(where + " has an ok that "
        + "is not a list of whole numbers in range");
  }

  private static void serviceTexts(String where, List<?> items, Set<String> ports) {
    for (Object item : items) {
      if (!(item instanceof String text)) throw new IllegalArgumentException(where + " has an item that is not text");
      serviceText(where, text, ports);
    }
  }

  private static void serviceEnv(String where, Object env, Set<String> ports) {
    if (env == null) return;
    if (!(env instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has an env that is not a map");
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!(e.getKey() instanceof String name) || name.isBlank() || name.contains("{") || name.contains("="))
        throw new IllegalArgumentException(where + " has an env name that is not plain text (EX-D5 point 4)");
      if (!(e.getValue() instanceof String value)) throw new IllegalArgumentException(where + " has the env value of '"
        + name + "' that is not text");
      serviceText(where + " env", value, ports);
    }
  }

  /** Checks the placeholders of a text of a service: there are no parameters, and {@code {port.x}} needs x in ports. */
  private static void serviceText(String where, String text, Set<String> ports) {
    serviceText(where, text, ports, null);
  }

  /** As above; {@code found} is null where {@code {found.x}} is not allowed, else the names of the discovery values. */
  private static void serviceText(String where, String text, Set<String> ports, Set<String> found) {
    Matcher m = PLACEHOLDER.matcher(text);
    while (m.find()) {
      String p = m.group(1);
      if (found != null && p.startsWith("found.")) {
        if (!found.contains(p.substring("found.".length()))) throw new IllegalArgumentException(where + " uses '{" + p
          + "}', but discover values does not name it (EX-D22 point 2)");
        continue;
      }
      if (isConfig(p) || p.equals("tempDir") || p.equals("instanceId") || p.equals("port")) continue;
      if (p.startsWith("port.")) {
        if (!ports.contains(p.substring("port.".length()))) throw new IllegalArgumentException(where + " uses '{" + p
          + "}', but ports does not name it (EX-D8 point 4)");
        continue;
      }
      throw new IllegalArgumentException(where + " has the placeholder '{" + p + "}', and a service has no parameters");
    }
  }

  /**
   * The name of a method in the schema: its {@code @ContractMethod}, or its Java name (JX-D9 point 4, JH-D30).
   *
   * @param method a method of a contract
   * @return the name that the binding uses
   */
  static String schemaName(Method method) {
    ContractMethod annotation = method.getAnnotation(ContractMethod.class);
    return annotation == null ? method.getName() : annotation.value();
  }

  /** The parameters (name to type) of the method of that schema name, or null when it is missing, overloaded or unnamed. */
  private static Map<String, Class<?>> parametersOf(Class<?> iface, String name) {
    Method found = null;
    for (Method m : iface.getMethods()) {
      if (!schemaName(m).equals(name)) continue;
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

  private static void checkMethod(String name, Map<?, ?> method, Map<String, Class<?>> parameters, Class<?> iface) {
    String where = "the method '" + name + "'";
    Set<String> optional = new HashSet<>();
    if (parameters != null) {
      for (Map.Entry<String, Class<?>> p : parameters.entrySet()) {
        Class<?> t = p.getValue();
        if (t == Long.class || t == Double.class || t == Boolean.class || t == Optional.class) optional.add(p.getKey());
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
    checkResult(where, method.get("result"), parameters, optional, iface);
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
      Object errors = m.get("errors");
      if (errors != null) {
        if (!(errors instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has an exitCodes errors that "
          + "are not a map");
        for (Map.Entry<?, ?> e : map.entrySet()) {
          if (!(e.getKey() instanceof Integer)) throw new IllegalArgumentException(where + " has an exitCodes errors key "
            + "that is not a whole number (EX-D7 point 1)");
          declaredEntry(where, e.getValue(), Set.of("error", "message"));
        }
      }
    }
    checkStderr(where, method.get("stderr"));
  }

  /** The {@code stderr} policy of a method (EX-D7 point 2, EX-D9). */
  private static void checkStderr(String where, Object stderr) {
    if (stderr == null) return;
    if (!(stderr instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has a stderr that is not a map");
    Object policy = map.get("policy") == null ? "ignore" : map.get("policy");
    if (!(policy instanceof String p) || !Set.of("ignore", "error-if-nonempty", "patterns").contains(p))
      throw new IllegalArgumentException(where + " has the stderr policy '" + policy + "', which is not ignore, "
        + "error-if-nonempty or patterns");
    if (p.equals("error-if-nonempty")) {
      if (!map.containsKey("error")) throw new IllegalArgumentException(where + " has the stderr policy "
        + "error-if-nonempty without an error (EX-D9 point 1)");
      declaredError(where, map.get("error"));
      messagePath(where, map.get("message"));
    }
    else if (map.containsKey("error")) throw new IllegalArgumentException(where + " has a stderr error, which only the "
      + "policy error-if-nonempty allows (EX-D9 point 1)");
    else if (map.containsKey("message")) throw new IllegalArgumentException(where + " has a stderr message, which only "
      + "the policy error-if-nonempty allows (EX-D13)");
    if (p.equals("patterns")) {
      if (!(map.get("patterns") instanceof List<?> list)) throw new IllegalArgumentException(where + " has the stderr "
        + "policy patterns without a patterns list");
      for (Object item : list) {
        if (!(item instanceof Map<?, ?> entry) || !(entry.get("match") instanceof String match)) throw new IllegalArgumentException(
          where + " has a stderr pattern without a match text");
        declaredError(where, entry.get("error"));
        messagePath(where, entry.get("message"));
        try {
          portablePattern(match);
        }
        catch (IllegalArgumentException ex) {
          throw new IllegalArgumentException(where + " has a stderr match '" + match + "' that is not portable (EX-D9 "
            + "point 2): " + ex.getMessage());
        }
      }
    }
  }

  /** An {@code errors} entry: a bare error name or an object {@code {error, message}} (EX-D10 point 1). */
  private static void declaredEntry(String where, Object entry, Set<String> keys) {
    if (!(entry instanceof Map<?, ?> map)) {
      declaredError(where, entry);
      return;
    }
    for (Object key : map.keySet())
      if (!keys.contains(String.valueOf(key))) throw new IllegalArgumentException(where + " has an exitCodes errors "
        + "entry with the key '" + key + "', which is not error or message (EX-D10 point 1)");
    declaredError(where, map.get("error"));
    messagePath(where, map.get("message"));
  }

  /** A {@code message} path: absent, or a dotted path of plain names (EX-D10 point 1). */
  private static void messagePath(String where, Object path) {
    if (path == null) return;
    if (!(path instanceof String s) || !s.matches("[^.\\s]+(\\.[^.\\s]+)*")) throw new IllegalArgumentException(where
      + " has a message that is not a dotted path (EX-D10 point 1)");
  }

  private static void declaredError(String where, Object name) {
    if (!(name instanceof String s) || s.isBlank() || !s.trim().equals(s)) throw new IllegalArgumentException(where
      + " names an error that is not a plain name (EX-D7)");
  }

  /**
   * Compiles a {@code match} of a {@code stderr} pattern, and refuses what Java, Python and Rust {@code regex} do not
   * share (EX-D9 point 2): a look-behind, a back-reference, an atomic group and a possessive quantifier.
   *
   * @param regex the regex
   * @return the compiled pattern
   * @throws IllegalArgumentException when it is not a valid regex or not in the portable subset
   */
  static Pattern portablePattern(String regex) {
    boolean inClass = false;
    for (int i = 0; i < regex.length(); i++) {
      char c = regex.charAt(i);
      if (c == '\\') {
        char n = i + 1 < regex.length() ? regex.charAt(i + 1) : ' ';
        if (!inClass && ((n >= '1' && n <= '9') || n == 'k')) throw new IllegalArgumentException("a back-reference");
        i++;
        continue;
      }
      if (inClass) {
        if (c == ']') inClass = false;
        continue;
      }
      if (c == '[') {
        inClass = true;
        if (regex.startsWith("^]", i + 1)) i += 2;
        else if (regex.startsWith("]", i + 1)) i++;
        continue;
      }
      if (c == '(' && regex.startsWith("?", i + 1)) {
        if (regex.startsWith(">", i + 2)) throw new IllegalArgumentException("an atomic group");
        if (regex.startsWith("<=", i + 2) || regex.startsWith("<!", i + 2)) throw new IllegalArgumentException(
          "a look-behind");
      }
      if (c == '+' && i > 0 && isQuantifierEnd(regex, i - 1)) throw new IllegalArgumentException(
        "a possessive quantifier");
    }
    return Pattern.compile(regex);
  }

  /** Whether the character at {@code at} ends a quantifier: {@code *}, {@code +}, {@code ?} or a closing brace of one. */
  private static boolean isQuantifierEnd(String regex, int at) {
    char c = regex.charAt(at);
    if (at > 0 && regex.charAt(at - 1) == '\\') {
      // an escaped character is a literal, unless the backslash itself is escaped
      int backslashes = 0;
      for (int k = at - 1; k >= 0 && regex.charAt(k) == '\\'; k--)
        backslashes++;
      if (backslashes % 2 == 1) return false;
    }
    if (c == '*' || c == '+') return !(at > 0 && regex.charAt(at - 1) == '(');
    if (c == '?') return !(at > 0 && regex.charAt(at - 1) == '(');
    if (c == '}') return regex.substring(0, at + 1).matches("(?s).*\\{\\d+(,\\d*)?\\}");
    return false;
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

  /** Whether a method of that schema name has a parameter named {@code handle} (EX-D14), which would shadow the handle. */
  private static boolean hasHandleParameter(Class<?> iface, String schemaName) {
    for (Method m : iface.getMethods()) {
      if (!schemaName(m).equals(schemaName)) continue;
      for (Parameter p : m.getParameters())
        if (p.isNamePresent() && p.getName().equals("handle")) return true;
    }
    return false;
  }

  /** The parameters of a command of an instance for a handle: the handle (EX-D11 point 2). */
  private static Map<String, Class<?>> handleParameters(Map<String, Class<?>> parameters) {
    Map<String, Class<?>> result = new LinkedHashMap<>();
    if (parameters != null) result.putAll(parameters);
    result.put("handle", String.class);
    return result;
  }

  /** Checks the nested {@code methods} and the {@code release} of a {@code handle} result (EX-D11 points 2 and 3). */
  private static void checkHandle(String where, Map<?, ?> map, Class<?> iface) {
    Object path = map.get("path");
    if (path != null && !(path instanceof String)) throw new IllegalArgumentException(where
      + " has a handle result path that is not text");
    Object methods = map.get("methods");
    if (methods != null) {
      if (!(methods instanceof Map<?, ?> nested)) throw new IllegalArgumentException(where
        + " has nested methods that are not a map");
      for (Map.Entry<?, ?> e : nested.entrySet()) {
        String name = String.valueOf(e.getKey());
        if (!(e.getValue() instanceof Map<?, ?> method)) throw new IllegalArgumentException(where
          + " has a nested method '" + name + "' that is not a map");
        if (iface != null && hasHandleParameter(iface, name)) throw new IllegalArgumentException("the method '" + name
          + "' of a nested binding has a parameter named 'handle' in the contract (EX-D14)");
        // the instance for a handle is of the same contract, so its methods have the parameters of its parent, and the handle
        Map<String, Class<?>> parameters = iface == null ? null : parametersOf(iface, name);
        checkMethod(name, method, parameters == null ? null : handleParameters(parameters), iface);
      }
    }
    Object release = map.get("release");
    if (release != null) {
      if (!(release instanceof Map<?, ?> command)) throw new IllegalArgumentException(where
        + " has a release that is not a map");
      checkMethod("release", command, handleParameters(null), null);
    }
    // EX-D15 point 3: a nested binding may have its own report, beside the nested methods and the release
    checkReport(where, map, handleParameters(Map.of("described", Object.class)), null);
  }

  private static void checkResult(String where, Object result, Map<String, Class<?>> parameters,
    Set<String> optional, Class<?> iface) {
    if (result == null) return;
    if (!(result instanceof Map<?, ?> map)) throw new IllegalArgumentException(where + " has a result that is not a map");
    if (!(map.get("encoding") instanceof String e) || !RESULT_ENCODINGS.contains(e)) throw new IllegalArgumentException(
      where + " has a result encoding that is not none, text, json, bytes, file or handle");
    if (e.equals("handle")) checkHandle(where, map, iface);
    else if (map.containsKey("methods") || map.containsKey("release") || map.containsKey("report")) throw new IllegalArgumentException(
      where + " has nested methods, a release or a report, which only a handle result has (EX-D11, EX-D15)");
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
