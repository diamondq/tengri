package com.diamondq.tengri.shim.http;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * The transport of one instance of the HTTP shim: the JDK {@link HttpClient} with the trust store and the timeout of
 * the config (JP-D3), and the checks that {@code start} and {@code restart} make (JP-D2).
 */
final class HttpTransport
  implements AutoCloseable {

  /** The prefix of a placeholder that names a config entry (EH-D3). */
  static final String CONFIG_PREFIX = "config.";

  /** A placeholder in a text value of the binding (EH-D3). */
  static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)\\}");

  private static final Set<String> VERBS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

  private final HttpClient mClient;

  private final URI mBase;

  private final Duration mTimeout;

  private final Map<String, String> mConfig;

  /**
   * Makes the transport of an instance.
   *
   * @param config the effective config of the instance: {@code baseUrl}, the optional {@code trustStore},
   *   {@code timeoutSeconds} and the entries of the binding
   * @throws IOException when the trust store cannot be read
   * @throws GeneralSecurityException when the trust store is not a trust store
   */
  HttpTransport(Map<String, String> config) throws IOException, GeneralSecurityException {
    mConfig = Map.copyOf(config);
    mBase = URI.create(config.get(HttpPluginShim.ENTRY_BASE_URL));
    mTimeout = Duration.ofSeconds(Long.parseLong(config.get(HttpPluginShim.ENTRY_TIMEOUT_SECONDS)));
    HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(mTimeout);
    String trustStore = config.get(HttpPluginShim.ENTRY_TRUST_STORE);
    if (trustStore != null) builder.sslContext(sslContext(Path.of(trustStore)));
    mClient = builder.build();
  }

  @Override
  public void close() {
    mClient.close();
  }

  private static SSLContext sslContext(Path file)
    throws IOException, GeneralSecurityException {
    KeyStore store = KeyStore.getInstance(file.toFile(), (char[]) null);
    TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    factory.init(store);
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(null, factory.getTrustManagers(), null);
    return context;
  }

  /**
   * Runs the check of {@code start} (JP-D2): the {@code health} request of the binding, which must get one of its
   * {@code ok} statuses, or, with no {@code health}, a connection to the base URL, where any HTTP status counts.
   *
   * @param binding the {@code binding} map of the plugin file
   * @throws IOException when the server cannot be reached, or does not get an ok status
   * @throws IllegalArgumentException when the health request of the binding is malformed
   */
  void check(Map<?, ?> binding)
    throws IOException {
    Object health = binding.get("health");
    HttpRequest request;
    Set<Long> ok = Set.of(200L);
    if (health == null) request = HttpRequest.newBuilder(mBase).timeout(mTimeout).method("HEAD", HttpRequest.BodyPublishers
      .noBody()).build();
    else {
      if (!(health instanceof Map<?, ?> h)) throw new IllegalArgumentException("the health is not a map");
      if (!(h.get("request") instanceof Map<?, ?> r)) throw new IllegalArgumentException("the health has no request");
      request = request(r);
      if (h.containsKey("ok")) ok = statuses(h.get("ok"));
    }
    HttpResponse<Void> response;
    try {
      response = mClient.send(request, HttpResponse.BodyHandlers.discarding());
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted", ex);
    }
    if (health != null && !ok.contains((long) response.statusCode()))
      throw new IOException("the health request got the status " + response.statusCode());
  }

  private static Set<Long> statuses(Object value) {
    Set<Long> result = new HashSet<>();
    if (value instanceof List<?> list) {
      for (Object item : list)
        result.add(status(item));
    }
    else result.add(status(value));
    return result;
  }

  private static long status(Object value) {
    if (value instanceof Integer || value instanceof Long) return ((Number) value).longValue();
    throw new IllegalArgumentException("the ok is not a whole number or a list of them");
  }

  /**
   * Turns a {@code request} of the binding that holds only config placeholders into an HTTP request (EH-D3): the verb,
   * the path, the query, the headers and a {@code json} or {@code form} body of {@code fields}.
   */
  private HttpRequest request(Map<?, ?> request) {
    String verb = text(request.get("verb"), "verb");
    if (!VERBS.contains(verb)) throw new IllegalArgumentException("the verb '" + verb + "' is not supported");
    String path = substitute(text(request.get("path"), "path"), true);
    StringBuilder url = new StringBuilder(mBase.toString());
    if (url.charAt(url.length() - 1) == '/') url.setLength(url.length() - 1);
    if (!path.startsWith("/")) url.append('/');
    url.append(path);
    Map<String, String> query = textMap(request.get("query"), "query");
    boolean first = true;
    for (Map.Entry<String, String> e : query.entrySet()) {
      url.append(first ? '?' : '&').append(encode(e.getKey())).append('=').append(substitute(e.getValue(), true));
      first = false;
    }
    Map<String, String> headers = new LinkedHashMap<>();
    for (Map.Entry<String, String> e : textMap(request.get("headers"), "headers").entrySet())
      headers.put(e.getKey(), substitute(e.getValue(), false));
    HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.noBody();
    String contentType = null;
    if (request.get("body") != null) {
      if (!(request.get("body") instanceof Map<?, ?> b)) throw new IllegalArgumentException("the body is not a map");
      String encoding = text(b.get("encoding"), "encoding");
      Map<String, Object> fields = fields(b.get("fields"));
      if (encoding.equals("json")) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : fields.entrySet())
          out.put(e.getKey(), e.getValue() instanceof String s ? substitute(s, false) : e.getValue());
        body = HttpRequest.BodyPublishers.ofString(json(out), StandardCharsets.UTF_8);
        contentType = "application/json";
      }
      else if (encoding.equals("form")) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Object> e : fields.entrySet())
          parts.add(encode(e.getKey()) + "=" + encode(substitute(String.valueOf(e.getValue()), false)));
        body = HttpRequest.BodyPublishers.ofString(String.join("&", parts), StandardCharsets.UTF_8);
        contentType = "application/x-www-form-urlencoded";
      }
      else throw new IllegalArgumentException("the body encoding '" + encoding + "' is not supported in a health "
        + "request");
    }
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString())).timeout(mTimeout).method(verb, body);
    boolean hasContentType = false;
    for (Map.Entry<String, String> e : headers.entrySet()) {
      if (e.getKey().equalsIgnoreCase("Content-Type")) hasContentType = true;
      builder.header(e.getKey(), e.getValue());
    }
    if (contentType != null && !hasContentType) builder.header("Content-Type", contentType);
    return builder.build();
  }

  /**
   * Replaces each {@code {config.name}} with the value of the entry, and each other placeholder is an error, because a
   * health request has no parameters.
   */
  private String substitute(String template, boolean encode) {
    Matcher m = PLACEHOLDER.matcher(template);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String name = m.group(1);
      String value = name.startsWith(CONFIG_PREFIX) ? mConfig.get(name.substring(CONFIG_PREFIX.length())) : null;
      if (value == null) throw new IllegalArgumentException("the placeholder {" + name + "} has no value in a health "
        + "request");
      m.appendReplacement(out, Matcher.quoteReplacement(encode ? encode(value) : value));
    }
    m.appendTail(out);
    return out.toString();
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

  /** Writes a map of scalars and nested maps and lists as JSON. */
  static String json(Object value) {
    StringBuilder sb = new StringBuilder();
    json(value, sb);
    return sb.toString();
  }

  private static void json(Object value, StringBuilder sb) {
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
        json(e.getValue(), sb);
      }
      sb.append('}');
    }
    else if (value instanceof List<?> list) {
      sb.append('[');
      boolean first = true;
      for (Object item : list) {
        if (!first) sb.append(',');
        first = false;
        json(item, sb);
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
