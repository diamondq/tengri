package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.shim.ConfigInvalidException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * The transport of one instance of the HTTP shim: the JDK {@link HttpClient} with the trust store and the timeout of
 * the config (JP-D3), the checks that {@code start} and {@code restart} make (JP-D2) and the requests of the calls.
 */
final class HttpTransport
  implements AutoCloseable {

  /** The prefix of a placeholder that names a config entry (EH-D3). */
  static final String CONFIG_PREFIX = "config.";

  /** A placeholder in a text value of the binding (EH-D3). */
  static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)\\}");

  private final HttpClient mClient;

  private final URI mBase;

  private final Duration mTimeout;

  private final Map<String, String> mConfig;

  /**
   * Makes the transport of an instance.
   *
   * @param config the effective config of the instance: {@code baseUrl}, the optional {@code trustStore},
   *   {@code timeoutSeconds} and the entries of the binding
   * @throws IOException when the trust store file cannot be read
   * @throws GeneralSecurityException when the trust store is not a trust store
   * @throws ConfigInvalidException when the password does not open the trust store, or it holds no certificate
   *   (JP-D11)
   */
  HttpTransport(Map<String, String> config) throws IOException, GeneralSecurityException, ConfigInvalidException {
    mConfig = Map.copyOf(config);
    mBase = URI.create(config.get(HttpPluginShim.ENTRY_BASE_URL));
    mTimeout = Duration.ofSeconds(Long.parseLong(config.get(HttpPluginShim.ENTRY_TIMEOUT_SECONDS)));
    HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(mTimeout);
    String trustStore = config.get(HttpPluginShim.ENTRY_TRUST_STORE);
    String password = config.get(HttpPluginShim.ENTRY_TRUST_STORE_PASSWORD);
    if (trustStore != null) builder.sslContext(sslContext(Path.of(trustStore), password));
    mClient = builder.build();
  }

  @Override
  public void close() {
    mClient.close();
  }

  private static SSLContext sslContext(Path file, String password)
    throws IOException, GeneralSecurityException, ConfigInvalidException {
    if (!Files.isRegularFile(file)) throw new IOException("The trust store " + file + " is not a readable file");
    KeyStore store;
    try {
      store = KeyStore.getInstance(file.toFile(), password == null ? null : password.toCharArray());
    }
    catch (IOException | GeneralSecurityException ex) {
      throw new ConfigInvalidException(HttpPluginShim.ENTRY_TRUST_STORE, "The trust store " + file
        + " cannot be opened" + (password == null ? "" : " with the password") + ": " + ex.getMessage());
    }
    boolean found = false;
    for (Enumeration<String> aliases = store.aliases(); aliases.hasMoreElements() && !found;)
      found = store.isCertificateEntry(aliases.nextElement());
    if (!found) throw new ConfigInvalidException(HttpPluginShim.ENTRY_TRUST_STORE, "The trust store " + file
      + " holds no certificate");
    TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    factory.init(store);
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(null, factory.getTrustManagers(), null);
    return context;
  }

  /**
   * @param name the name of a config entry
   * @return its effective value, or null
   */
  String config(String name) {
    return mConfig.get(name);
  }

  /**
   * Makes the HTTP request of a {@code request} of the binding.
   *
   * @param request the {@code request} map
   * @param scope the values of the placeholders
   * @return the request
   */
  HttpRequest request(Map<?, ?> request, BindingRequest.Scope scope) {
    return BindingRequest.build(mBase, mTimeout, request, scope);
  }

  /**
   * Sends a request and reads the whole response (JP-D3 point 4).
   *
   * @param request the request
   * @return the response, with its body as bytes
   * @throws HttpShimUnavailableException when the server cannot be reached or the request timed out (JP-D3 point 3)
   */
  HttpResponse<byte[]> send(HttpRequest request) {
    try {
      return mClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new HttpShimUnavailableException("The request was interrupted", ex);
    }
    catch (IOException ex) {
      throw new HttpShimUnavailableException("The server " + mBase + " cannot be reached: " + describe(ex), ex);
    }
  }

  private static String describe(IOException ex) {
    return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getClass().getSimpleName() + ": " + ex
      .getMessage();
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
      request = request(r, new BindingRequest.Scope() {

        @Override
        public String config(String name) {
          return mConfig.get(name);
        }

        @Override
        public boolean hasParam(String name) {
          return false;
        }

        @Override
        public Object param(String name) {
          return null;
        }
      });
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
    int status = response.statusCode();
    if (health != null && !ok.contains((long) status) && (status == 401 || status == 403))
      throw new HealthAuthenticationException(status);
    if (health != null && !ok.contains((long) status))
      throw new IOException("the health request got the status " + response.statusCode());
  }

  /**
   * Reads the {@code ok} of a binding: one status or a list of them.
   *
   * @param value the YAML value
   * @return the statuses
   * @throws IllegalArgumentException when a status is not a whole number
   */
  static Set<Long> statuses(Object value) {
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
}
