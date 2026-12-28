package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the {@code request} of a binding (EH-D3) and the values of a call into an HTTP request. The values come from a
 * {@link Scope}: the config entries of the instance and the parameters of the method (JP-D8). A health request has no
 * parameters.
 */
final class BindingRequest {

  /** The place of the values that the placeholders of a request name. */
  interface Scope {

    /**
     * @param name the name of a config entry
     * @return its effective value, or null when the instance has none
     */
    String config(String name);

    /**
     * @param name the name of a parameter
     * @return true when the method has a parameter of this name
     */
    boolean hasParam(String name);

    /**
     * @param name the name of a parameter that the method has
     * @return the value, null for an absent optional parameter
     */
    Object param(String name);
  }

  private static final Set<String> VERBS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

  /** A text that is exactly one placeholder. */
  private static final Pattern WHOLE = Pattern.compile("\\{([^{}]+)\\}");

  /** The value of a part of the request that is left out, because a parameter of it is absent. */
  private static final Object ABSENT = new Object();

  private BindingRequest() {
  }

  /**
   * Builds the HTTP request of a {@code request} of the binding.
   *
   * @param base the base URL of the server
   * @param timeout the timeout of the request
   * @param request the {@code request} map of the binding
   * @param scope the values of the placeholders
   * @return the HTTP request
   * @throws IllegalArgumentException when the binding is malformed
   * @throws TengriException when the binding names a parameter or a config entry that does not exist
   * @throws TengriInvalidCallException when a value cannot be written where the binding puts it
   */
  static HttpRequest build(URI base, Duration timeout, Map<?, ?> request, Scope scope) {
    String verb = text(request.get("verb"), "verb");
    if (!VERBS.contains(verb)) throw new IllegalArgumentException("the verb '" + verb + "' is not supported");
    String path = substitute(text(request.get("path"), "path"), scope, true);
    if (path == null) throw new TengriInvalidCallException("A parameter of the path of the request is absent");
    StringBuilder url = new StringBuilder(base.toString());
    if (url.charAt(url.length() - 1) == '/') url.setLength(url.length() - 1);
    if (!path.startsWith("/")) url.append('/');
    url.append(path);
    boolean first = true;
    for (Map.Entry<String, String> e : textMap(request.get("query"), "query").entrySet()) {
      String value = substitute(e.getValue(), scope, true);
      if (value == null) continue;
      url.append(first ? '?' : '&').append(encode(e.getKey())).append('=').append(value);
      first = false;
    }
    Map<String, String> headers = new LinkedHashMap<>();
    for (Map.Entry<String, String> e : textMap(request.get("headers"), "headers").entrySet()) {
      String value = substitute(e.getValue(), scope, false);
      if (value != null) headers.put(e.getKey(), value);
    }
    HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.noBody();
    String contentType = null;
    if (request.get("body") != null) {
      if (!(request.get("body") instanceof Map<?, ?> b)) throw new IllegalArgumentException("the body is not a map");
      String encoding = text(b.get("encoding"), "encoding");
      byte[] content;
      switch (encoding) {
        case "json" -> {
          contentType = "application/json";
          Object json;
          if (b.containsKey("param")) json = Values.toJson(param(text(b.get("param"), "param"), scope), text(b.get(
            "param"), "param"));
          else {
            json = jsonValue(fields(b.get("fields")), scope);
            if (json == ABSENT) json = new LinkedHashMap<>();
          }
          content = json == null ? null : Json.write(json).getBytes(StandardCharsets.UTF_8);
        }
        case "form" -> {
          contentType = "application/x-www-form-urlencoded";
          List<String> parts = new ArrayList<>();
          for (Map.Entry<String, Object> e : fields(b.get("fields")).entrySet()) {
            String value = e.getValue() instanceof String s ? substitute(s, scope, false) : String.valueOf(e
              .getValue());
            if (value != null) parts.add(encode(e.getKey()) + "=" + encode(value));
          }
          content = String.join("&", parts).getBytes(StandardCharsets.UTF_8);
        }
        case "bytes" -> {
          contentType = "application/octet-stream";
          String name = text(b.get("param"), "param");
          content = bytes(param(name, scope), name);
        }
        case "multipart" -> {
          String boundary = "tengri-" + UUID.randomUUID();
          contentType = "multipart/form-data; boundary=" + boundary;
          content = multipart(b.get("parts"), boundary, scope);
        }
        default -> throw new IllegalArgumentException("the body encoding '" + encoding + "' is not supported");
      }
      if (content != null) publisher = HttpRequest.BodyPublishers.ofByteArray(content);
    }
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString())).timeout(timeout).method(verb,
      publisher);
    boolean hasContentType = false;
    for (Map.Entry<String, String> e : headers.entrySet()) {
      if (e.getKey().equalsIgnoreCase("Content-Type")) hasContentType = true;
      builder.header(e.getKey(), e.getValue());
    }
    if (contentType != null && !hasContentType) builder.header("Content-Type", contentType);
    return builder.build();
  }

  private static Object param(String name, Scope scope) {
    if (!scope.hasParam(name)) throw unknown(name);
    return scope.param(name);
  }

  private static TengriException unknown(String name) {
    return new TengriException("The binding names '" + name + "', which is no parameter of the method");
  }

  /**
   * The content of a {@code bytes} parameter: the bytes as they are, or the content of the file that a file reference
   * names (JP-D3 point 4).
   */
  private static byte[] bytes(Object value, String name) {
    if (value == null) return null;
    if (value instanceof byte[] b) return b;
    if (value instanceof Path p) {
      try {
        return Files.readAllBytes(p);
      }
      catch (IOException | RuntimeException ex) {
        throw new TengriInvalidCallException("The file of the parameter '" + name + "' cannot be read: " + p + " ("
          + ex.getMessage() + ")");
      }
    }
    throw new TengriInvalidCallException("The parameter '" + name + "' is a " + value.getClass().getSimpleName()
      + ", not bytes or a file reference");
  }

  private static byte[] multipart(Object parts, String boundary, Scope scope) {
    if (!(parts instanceof List<?> list)) throw new IllegalArgumentException("the multipart body has no parts list");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> part)) throw new IllegalArgumentException("a multipart part is not a map");
      String name = text(part.get("name"), "name");
      String paramName = text(part.get("param"), "param");
      Object value = param(paramName, scope);
      if (value == null) continue;
      boolean file = value instanceof byte[] || Values.isFile(value);
      byte[] content = file ? bytes(value, paramName) : Values.text(value, paramName).getBytes(StandardCharsets.UTF_8);
      String quoted = name.replace("\\", "\\\\").replace("\"", "\\\"");
      StringBuilder head = new StringBuilder("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"")
        .append(quoted).append('"');
      if (file) head.append("; filename=\"").append(quoted).append("\"\r\nContent-Type: application/octet-stream");
      head.append("\r\n\r\n");
      out.writeBytes(head.toString().getBytes(StandardCharsets.UTF_8));
      out.writeBytes(content);
      out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
    }
    out.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    return out.toByteArray();
  }

  /**
   * Replaces each placeholder of a text (EH-D3 point 1).
   *
   * @param template the text
   * @param scope the values
   * @param encode true to percent-encode each value, for a path or a query
   * @return the text, or null when a parameter of it is absent (JP-D8 point 2)
   */
  private static String substitute(String template, Scope scope, boolean encode) {
    Matcher m = HttpTransport.PLACEHOLDER.matcher(template);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String value = value(m.group(1), scope);
      if (value == null) return null;
      m.appendReplacement(out, Matcher.quoteReplacement(encode ? encode(value) : value));
    }
    m.appendTail(out);
    return out.toString();
  }

  private static String value(String name, Scope scope) {
    if (name.startsWith(HttpTransport.CONFIG_PREFIX)) {
      String value = scope.config(name.substring(HttpTransport.CONFIG_PREFIX.length()));
      if (value == null) throw new TengriException("The binding names the config entry '" + name.substring(
        HttpTransport.CONFIG_PREFIX.length()) + "', which the instance does not have");
      return value;
    }
    Object value = param(name, scope);
    return value == null ? null : Values.text(value, name);
  }

  /**
   * Fills the placeholders of a JSON structure of a body (EH-D3 point 3): a text that is exactly one placeholder keeps
   * the type of its parameter, any other text is text, and a part with an absent parameter is left out (JP-D8 point 3).
   */
  private static Object jsonValue(Object node, Scope scope) {
    if (node instanceof String s) {
      Matcher whole = WHOLE.matcher(s);
      if (whole.matches() && !whole.group(1).startsWith(HttpTransport.CONFIG_PREFIX)) {
        Object value = param(whole.group(1), scope);
        return value == null ? ABSENT : Values.toJson(value, whole.group(1));
      }
      String text = substitute(s, scope, false);
      return text == null ? ABSENT : text;
    }
    if (node instanceof Map<?, ?> map) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : map.entrySet()) {
        Object v = jsonValue(e.getValue(), scope);
        if (v != ABSENT) out.put(String.valueOf(e.getKey()), v);
      }
      return out;
    }
    if (node instanceof List<?> list) {
      List<Object> out = new ArrayList<>();
      for (Object item : list) {
        Object v = jsonValue(item, scope);
        if (v != ABSENT) out.add(v);
      }
      return out;
    }
    return node;
  }

  private static String encode(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private static String text(Object value, String what) {
    if (!(value instanceof String s) || s.isBlank()) throw new IllegalArgumentException("there is no text " + what);
    return s;
  }

  private static Map<String, String> textMap(Object value, String what) {
    Map<String, String> result = new LinkedHashMap<>();
    if (value == null) return result;
    if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException("the " + what + " is not a map");
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!(e.getKey() instanceof String k) || !(e.getValue() instanceof String v))
        throw new IllegalArgumentException("the " + what + " is not a map of text to text");
      result.put(k, v);
    }
    return result;
  }

  private static Map<String, Object> fields(Object value) {
    Map<String, Object> result = new LinkedHashMap<>();
    if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException("the body has no fields");
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!(e.getKey() instanceof String k)) throw new IllegalArgumentException("a body field name is not text");
      result.put(k, e.getValue());
    }
    return result;
  }
}
