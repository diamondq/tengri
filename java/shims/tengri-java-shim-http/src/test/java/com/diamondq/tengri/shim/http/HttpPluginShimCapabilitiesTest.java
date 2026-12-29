package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The HTTP shim asks an instance for its capabilities (EO-D23, JP-D17 point 3). */
class HttpPluginShimCapabilitiesTest {

  private static final String MAPPED = """
    capabilities: {streaming: false, limit: 1}
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        ping: {request: {verb: GET, path: /ping}, response: {result: {encoding: text}}}
        capabilities:
          request: {verb: POST, path: /caps, body: {encoding: json, param: described}}
          response: {result: {encoding: json}}
    """;

  private static final String NONE = """
    capabilities: {streaming: false, limit: 1}
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        ping: {request: {verb: GET, path: /ping}, response: {result: {encoding: text}}}
        capabilities:
          request: {verb: POST, path: /caps, body: {encoding: json, param: described}}
    """;

  private static final String UNMAPPED = """
    capabilities: {streaming: false, limit: 1}
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        ping: {request: {verb: GET, path: /ping}, response: {result: {encoding: text}}}
    """;

  @TempDir
  Path mTemp;

  private final HttpPluginShim mShim = new HttpPluginShim();

  private HttpServer mServer;

  private final List<String> mSeen = new CopyOnWriteArrayList<>();

  private volatile String mReply = "{}";

  private volatile int mStatus = 200;

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new PluginShimConfig(Map.of(HttpPluginShim.ENTRY_FOLDERS, mTemp.toString())));
    mServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    mServer.createContext("/", ex -> {
      String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      String uri = ex.getRequestURI().toString();
      boolean caps = uri.equals("/caps");
      if (caps) mSeen.add(body);
      byte[] out = caps ? mReply.getBytes(StandardCharsets.UTF_8) : uri.equals("/ping") ? "pong".getBytes(
        StandardCharsets.UTF_8) : new byte[0];
      ex.sendResponseHeaders(caps ? mStatus : 200, out.length == 0 ? -1 : out.length);
      if (out.length > 0) ex.getResponseBody().write(out);
      ex.close();
    });
    mServer.start();
    write("mapped", MAPPED);
    write("none", NONE);
    write("unmapped", UNMAPPED);
  }

  @AfterEach
  void tearDown() {
    mServer.stop(0);
    mShim.close();
  }

  private void write(String id, String content)
    throws IOException {
    Files.writeString(mTemp.resolve(id + ".yaml"), "pluginId: " + id + "\ninterfaceId: CapApi\njavaInterface: "
      + CapApi.class.getName() + "\n" + content, StandardCharsets.UTF_8);
  }

  private PluginConfig config() {
    return new PluginConfig(Map.of(HttpPluginShim.ENTRY_BASE_URL, "http://" + mServer.getAddress().getHostString() + ":"
      + mServer.getAddress().getPort()));
  }

  private PluginInstance start(String id)
    throws Exception {
    return mShim.start(new PluginRef(id, "CapApi"), config());
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new CapApi.CapApiCapabilities(streaming, limit).toValues();
  }

  @Test
  void eo_d23_an_answer_replaces_the_values_before_start_returns() throws Exception {
    mReply = "{\"streaming\":true,\"limit\":5}";
    PluginInstance started = start("mapped");
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    // the call carried the described values of the descriptor
    assertEquals(1, mSeen.size());
    assertEquals(Map.of("streaming", false, "limit", 1L), Json.parse(mSeen.get(0)));
  }

  @Test
  void jp_d17_an_unmapped_capabilities_method_gives_no_answer_and_sends_no_request() throws Exception {
    PluginInstance started = start("unmapped");
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
    assertTrue(mSeen.isEmpty());
  }

  @Test
  void eo_d23_an_absent_answer_leaves_the_described_values() throws Exception {
    PluginInstance started = start("none");
    assertEquals(1, mSeen.size());
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again() throws Exception {
    mReply = "{\"streaming\":true,\"limit\":5}";
    PluginInstance started = start("mapped");
    mReply = "{\"streaming\":false,\"limit\":9}";
    mShim.reconfigure(started, config());
    assertEquals(values(false, 9), mShim.running().get(0).capabilities());
    mReply = "{\"streaming\":true,\"limit\":2}";
    mShim.restart(started);
    assertEquals(values(true, 2), mShim.running().get(0).capabilities());
    assertEquals(3, mSeen.size());
  }

  @Test
  void jp_d17_a_restart_with_no_answer_goes_back_to_the_described_values() throws Exception {
    mReply = "{\"streaming\":true,\"limit\":5}";
    PluginInstance started = start("mapped");
    mReply = "null";
    mShim.restart(started);
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void jp_d17_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    mStatus = 500;
    assertThrows(PluginFailedException.class, () -> start("mapped"));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void eo_d30_an_answer_that_does_not_fit_the_record_fails_start() throws Exception {
    mReply = "{\"streaming\":\"yes\",\"limit\":\"many\"}";
    assertThrows(PluginFailedException.class, () -> start("mapped"));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void eo_d30_a_failing_restart_keeps_the_old_values_and_the_instance_answers() throws Exception {
    mReply = "{\"streaming\":true,\"limit\":5}";
    PluginInstance started = start("mapped");
    mStatus = 500;
    assertThrows(PluginFailedException.class, () -> mShim.restart(started));
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    mStatus = 200;
    assertEquals("pong", ((CapApi) mShim.resolve(started)).ping());
    mReply = "{\"streaming\":false,\"limit\":7}";
    mShim.restart(started);
    assertEquals(values(false, 7), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d30_a_misfit_answer_at_restart_keeps_the_old_values() throws Exception {
    mReply = "{\"streaming\":true,\"limit\":5}";
    PluginInstance started = start("mapped");
    mReply = "{\"streaming\":\"yes\",\"limit\":\"many\"}";
    assertThrows(PluginFailedException.class, () -> mShim.restart(started));
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    assertEquals("pong", ((CapApi) mShim.resolve(started)).ping());
  }

  @Test
  void eo_d30_a_failing_reconfigure_keeps_the_old_config_and_transport() throws Exception {
    mReply = "{\"streaming\":true,\"limit\":5}";
    PluginInstance started = start("mapped");
    HttpServer other = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    List<String> otherSeen = new CopyOnWriteArrayList<>();
    other.createContext("/", ex -> {
      ex.getRequestBody().readAllBytes();
      otherSeen.add(ex.getRequestURI().toString());
      ex.sendResponseHeaders(ex.getRequestURI().toString().equals("/caps") ? 500 : 200, -1);
      ex.close();
    });
    other.start();
    try {
      PluginConfig toOther = new PluginConfig(Map.of(HttpPluginShim.ENTRY_BASE_URL, "http://" + other.getAddress()
        .getHostString() + ":" + other.getAddress().getPort()));
      assertThrows(PluginFailedException.class, () -> mShim.reconfigure(started, toOther));
      assertEquals(values(true, 5), mShim.running().get(0).capabilities());
      int before = mSeen.size();
      assertEquals("pong", ((CapApi) mShim.resolve(started)).ping());
      assertEquals(before, mSeen.size());
      // the call went to the old server, which still answers, and not to the one that failed
      assertTrue(otherSeen.stream().noneMatch(u -> u.equals("/ping")));
    }
    finally {
      other.stop(0);
    }
  }
}
