package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.CapabilityFilter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import java.util.List;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The HTTP shim checks the rules of the capabilities (ES-D25 point 3, ES-D26, EO-D30). */
class HttpShimRulesTest {

  private static final String BODY = """
    binding:
      health: {request: {verb: GET, path: /health}}
      report:
        request: {verb: POST, path: /caps, body: {encoding: json, param: described}}
        response: {result: {encoding: json}}
      methods:
        ping: {request: {verb: GET, path: /ping}, response: {result: {encoding: text}}}
    """;

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private HttpServer mServer;

  private volatile String mReply = "{}";

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
    mServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    mServer.createContext("/", ex -> {
      ex.getRequestBody().readAllBytes();
      boolean caps = ex.getRequestURI().toString().equals("/caps");
      byte[] out = (caps ? mReply : "pong").getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(200, out.length);
      ex.getResponseBody().write(out);
      ex.close();
    });
    mServer.start();
    write("good", "{low: 1, high: 5}");
    write("bad", "{low: 5, high: 1}");
  }

  @AfterEach
  void tearDown() {
    mServer.stop(0);
    mShim.close();
  }

  private void write(String id, String capabilities)
    throws Exception {
    Files.writeString(mTemp.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.RuleApi\njavaInterface: "
      + RuleApi.class.getName() + "\ncapabilities: " + capabilities + "\n" + BODY, StandardCharsets.UTF_8);
  }

  private ComponentConfig config() {
    return new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, "http://" + mServer.getAddress().getHostString() + ":"
      + mServer.getAddress().getPort()));
  }

  private InstanceRef start(String id)
    throws Exception {
    return mShim.start(new ComponentRef(id, "com.diamondq.tengri.test.RuleApi"), config());
  }

  private static Map<String, CapabilityValue> values(long lo, long hi, String label) {
    return new RuleApi.RuleApiCapabilities(lo, hi, label).toValues();
  }

  @Test
  void es_d39_a_descriptor_that_breaks_a_rule_is_a_failing_candidate() throws Exception {
    assertEquals(List.of("bad", "good"), mShim.discover(null).components().stream().map(ComponentRef::componentId).sorted()
      .toList());
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("bad", "com.diamondq.tengri.test.RuleApi")));
    assertTrue(ex.reason().contains("bad.yaml") && ex.reason().contains("'bad'") && ex.reason().contains("ordered"), ex.reason());
    ComponentFailedException started = assertThrows(ComponentFailedException.class, () -> start("bad"));
    assertTrue(started.reason().contains("bad.yaml") && started.reason().contains("'bad'") && started.reason().contains("ordered"),
      started.reason());
    assertEquals(values(1, 5, null), mShim.describe(new ComponentRef("good", "com.diamondq.tengri.test.RuleApi")).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_start() throws Exception {
    mReply = "{\"low\":9,\"high\":2}";
    assertThrows(ComponentFailedException.class, () -> start("good"));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_restart_and_reconfigure_and_keeps_the_old_values() throws Exception {
    mReply = "{\"low\":2,\"high\":3,\"label\":\"x\"}";
    InstanceRef started = start("good");
    assertEquals(values(2, 3, "x"), started.capabilities());
    mReply = "{\"low\":9,\"high\":2}";
    assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(started, config()));
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
  }

  @Test
  void es_d26_an_absent_optional_value_in_an_answer_is_left_out() throws Exception {
    mReply = "{\"low\":2,\"high\":3}";
    InstanceRef started = start("good");
    assertFalse(started.capabilities().containsKey("label"));
    assertEquals(values(2, 3, null), started.capabilities());
    // the filter is false on a comparison and true on the negated presence test (JH-I50)
    Map<String, Object> raw = Map.of("low", 2L, "high", 3L);
    assertFalse(CapabilityFilter.parse("(label=x)").matches(raw));
    assertTrue(CapabilityFilter.parse("(!(label=*))").matches(raw));
  }
}
