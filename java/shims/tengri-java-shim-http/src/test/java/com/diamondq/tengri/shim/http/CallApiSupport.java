package com.diamondq.tengri.shim.http;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Test support: an HTTPS server with a self-signed certificate that the test makes with the {@code keytool} of the JDK,
 * and the trust store that holds that certificate (JP-D3 point 1).
 */
final class CallApiSupport {

  private static final String PASSWORD = "changeit";

  /** The server, its URL and the trust store file. */
  record Tls(HttpsServer server, String url, Path trustStore, Path passwordTrustStore, String password) {

    void stop() {
      server.stop(0);
    }
  }

  private CallApiSupport() {
  }

  private static void keytool(String... args)
    throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
    command.addAll(List.of(args));
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output;
    try (InputStream in = process.getInputStream()) {
      output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    if (process.waitFor() != 0) throw new IOException("keytool failed: " + output);
  }

  /**
   * Starts an HTTPS server that answers {@code /health} with 200 and every other path with the text {@code secure}.
   *
   * @param dir a folder for the key stores
   * @return the server
   */
  static Tls tls(Path dir)
    throws Exception {
    Path serverStore = dir.resolve("server.p12");
    Path certificate = dir.resolve("server.crt");
    // A JKS trust store: the shim reads the trust store with no password, and a keytool PKCS12 store read that way
    // has no entries.
    Path trust = dir.resolve("trust.jks");
    keytool("-genkeypair", "-alias", "s", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost", "-ext",
      "san=dns:localhost,ip:127.0.0.1", "-validity", "2", "-storetype", "PKCS12", "-keystore", serverStore.toString(),
      "-storepass", PASSWORD);
    keytool("-exportcert", "-alias", "s", "-keystore", serverStore.toString(), "-storepass", PASSWORD, "-file",
      certificate.toString());
    keytool("-importcert", "-noprompt", "-alias", "s", "-file", certificate.toString(), "-storetype", "JKS",
      "-keystore", trust.toString(), "-storepass", PASSWORD);
    // A PKCS12 trust store as keytool makes it, which needs its password (JP-D11)
    Path passwordTrust = dir.resolve("trust.p12");
    keytool("-importcert", "-noprompt", "-alias", "s", "-file", certificate.toString(), "-storetype", "PKCS12",
      "-keystore", passwordTrust.toString(), "-storepass", PASSWORD);
    KeyStore keys = KeyStore.getInstance("PKCS12");
    try (InputStream in = Files.newInputStream(serverStore)) {
      keys.load(in, PASSWORD.toCharArray());
    }
    KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    factory.init(keys, PASSWORD.toCharArray());
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(factory.getKeyManagers(), null, null);
    HttpsServer server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setHttpsConfigurator(new HttpsConfigurator(context));
    server.createContext("/", ex -> {
      byte[] out = ex.getRequestURI().getPath().equals("/health") ? new byte[0] : "secure".getBytes(
        StandardCharsets.UTF_8);
      ex.sendResponseHeaders(200, out.length == 0 ? -1 : out.length);
      if (out.length > 0) ex.getResponseBody().write(out);
      ex.close();
    });
    server.start();
    return new Tls(server, "https://localhost:" + server.getAddress().getPort(), trust, passwordTrust, PASSWORD);
  }
}
