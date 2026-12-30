package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A method that returns an instance as a handle gives a child instance (EH-D8, EO-D25, JP-D17). */
class HttpShimHandleTest {

  private static final String HANDLES = """
    capabilities: {streaming: false, limit: 1}
    binding:
      health: {request: {verb: GET, path: /health}}
      report:
        request: {verb: POST, path: /caps, body: {encoding: json, param: described}}
        response: {result: {encoding: json}}
      methods:
        name: {request: {verb: GET, path: /name}, response: {result: {encoding: text}}}
        withModel:
          request: {verb: POST, path: /models, body: {encoding: json, fields: {model: "{model}"}}}
          response:
            result: {encoding: handle, path: data.id}
            binding:
              release: {request: {verb: DELETE, path: "/models/{handle}"}}
              report:
                request: {verb: POST, path: "/models/{handle}/caps", body: {encoding: json, param: described}}
                response: {result: {encoding: json}}
              methods:
                name: {request: {verb: GET, path: "/models/{handle}/name"}, response: {result: {encoding: text}}}
                withModel:
                  request: {verb: POST, path: "/models/{handle}/models", body: {encoding: json, fields: {model: "{model}"}}}
                  response:
                    result: {encoding: handle, path: data.id}
                    binding:
                      release: {request: {verb: DELETE, path: "/inner/{handle}"}}
                      methods:
                        name: {request: {verb: GET, path: "/inner/{handle}/name"}, response: {result: {encoding: text}}}
        maybeModel:
          request: {verb: POST, path: /maybe, body: {encoding: json, fields: {model: "{model}"}}}
          response:
            result: {encoding: handle, path: data.id}
            binding:
              methods:
                name: {request: {verb: GET, path: "/models/{handle}/name"}, response: {result: {encoding: text}}}
    """;

  private static final String BARE = """
    capabilities: {streaming: false, limit: 1}
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        withModel:
          request: {verb: POST, path: /models, body: {encoding: json, fields: {model: "{model}"}}}
          response:
            result: {encoding: handle, path: data.id}
    """;

  private static final String SECRET = """
    capabilities: {streaming: false, limit: 1}
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        withModel:
          request: {verb: POST, path: /models, body: {encoding: json, fields: {model: "{model}"}}}
          response:
            result: {encoding: handle, path: data.id}
            binding:
              release: {request: {verb: DELETE, path: "/models/{handle}", headers: {Authorization: "Bearer {config.token}"}}}
              methods:
                name:
                  request: {verb: GET, path: "/models/{handle}/name", query: {region: "{config.region}"}}
                  response: {result: {encoding: text}}
    """;

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private HttpServer mServer;

  private final List<String> mSeen = new CopyOnWriteArrayList<>();

  private final Map<String, String> mBodies = new ConcurrentHashMap<>();

  private final AtomicInteger mCounter = new AtomicInteger();

  private volatile String mFixed;

  private volatile String mParentCaps = "null";

  private volatile String mChildCaps = "null";

  private volatile int mChildCapsStatus = 200;

  private volatile int mParentCapsStatus = 200;

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString())));
    mServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    mServer.createContext("/", ex -> {
      String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      String path = ex.getRequestURI().getPath();
      String verb = ex.getRequestMethod();
      mSeen.add(verb + " " + path);
      mBodies.put(path, body);
      int status = 200;
      String reply = "";
      if (verb.equals("POST") && (path.equals("/models") || path.endsWith("/models")))
        reply = "{\"data\":{\"id\":\"" + (mFixed != null ? mFixed : (path.startsWith("/models/") ? "i" : "h") + mCounter
          .incrementAndGet()) + "\"}}";
      else if (verb.equals("POST") && path.equals("/maybe")) reply = "{\"data\":{}}";
      else if (verb.equals("GET") && path.equals("/name")) reply = "parent";
      else if (verb.equals("GET") && path.endsWith("/name")) {
        String[] parts = path.split("/");
        reply = "name-" + parts[parts.length - 2];
      }
      else if (verb.equals("DELETE")) status = 204;
      else if (path.equals("/caps")) {
        reply = mParentCaps;
        status = mParentCapsStatus;
      }
      else if (path.endsWith("/caps")) {
        reply = mChildCaps;
        status = mChildCapsStatus;
      }
      byte[] out = reply.getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
      if (out.length > 0) ex.getResponseBody().write(out);
      ex.close();
    });
    mServer.start();
    write("handles", HANDLES);
    write("bare", BARE);
    write("secret", SECRET);
  }

  @AfterEach
  void tearDown() {
    mServer.stop(0);
    mShim.close();
  }

  private void write(String id, String content)
    throws IOException {
    Files.writeString(mTemp.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.HandleApi\njavaInterface: "
      + HandleApi.class.getName() + "\n" + content, StandardCharsets.UTF_8);
  }

  private ComponentConfig config() {
    return new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, "http://" + mServer.getAddress().getHostString() + ":"
      + mServer.getAddress().getPort(), "token", "t0", "region", "eu"));
  }

  private InstanceRef start(String id)
    throws Exception {
    return mShim.start(new ComponentRef(id, "com.diamondq.tengri.test.HandleApi"), config());
  }

  private HandleApi object(InstanceRef instance)
    throws Exception {
    return (HandleApi) mShim.resolve(instance);
  }

  private List<InstanceRef> children() {
    return mShim.running().stream().filter(i -> i.parentInstanceId() != null).toList();
  }

  private long count(String request) {
    return mSeen.stream().filter(request::equals).count();
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new HandleApi.HandleApiCapabilities(streaming, limit).toValues();
  }

  @Test
  void eh_d8_a_handle_is_read_from_the_body_and_the_calls_of_the_child_carry_it() throws Exception {
    HandleApi parent = object(start("handles"));
    HandleApi child = parent.withModel("big");
    assertEquals("{\"model\":\"big\"}", mBodies.get("/models"));
    assertEquals("name-h1", child.name());
    assertTrue(mSeen.contains("GET /models/h1/name"));
    // the parent keeps its own methods, and the child does not reuse them
    assertEquals("parent", parent.name());
    assertThrows(TengriException.class, () -> child.maybeModel("x"));
  }

  @Test
  void eo_d25_the_child_is_an_instance_with_the_parent_id_and_the_component_id_of_the_method() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("big");
    List<InstanceRef> children = children();
    assertEquals(1, children.size());
    InstanceRef instance = children.get(0);
    assertEquals(started.instanceId(), instance.parentInstanceId());
    assertEquals(new ComponentRef("handles/withModel", "com.diamondq.tengri.test.HandleApi"), instance.component());
    assertNotEquals(started.instanceId(), instance.instanceId());
    assertEquals(values(false, 1), instance.capabilities());
    assertEquals(2, mShim.running().size());
    assertEquals(child.name(), ((HandleApi) mShim.resolve(instance)).name());
  }

  @Test
  void jp_d17_the_stop_of_a_child_sends_the_release_request_once() throws Exception {
    InstanceRef started = start("handles");
    HandleApi parent = object(started);
    HandleApi child = parent.withModel("big");
    InstanceRef instance = children().get(0);
    assertEquals(0, count("DELETE /models/h1"));
    mShim.stop(instance);
    mShim.stop(instance);
    assertEquals(1, count("DELETE /models/h1"));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    // the parent goes on
    assertEquals("parent", parent.name());
    assertEquals(1, mShim.running().size());
  }

  @Test
  void jp_d17_the_stop_of_a_parent_releases_its_children_first() throws Exception {
    InstanceRef started = start("handles");
    HandleApi parent = object(started);
    HandleApi first = parent.withModel("a");
    HandleApi second = parent.withModel("b");
    mShim.stop(started);
    assertEquals(1, count("DELETE /models/h1"));
    assertEquals(1, count("DELETE /models/h2"));
    assertTrue(mShim.running().isEmpty());
    assertThrows(IllegalStateException.class, first::name);
    assertThrows(IllegalStateException.class, second::name);
  }

  @Test
  void jp_d17_the_close_of_the_shim_releases_the_children() throws Exception {
    object(start("handles")).withModel("a");
    mShim.close();
    assertEquals(1, count("DELETE /models/h1"));
  }

  @Test
  void eh_d8_a_second_call_that_gives_the_same_handle_makes_a_second_child() throws Exception {
    mFixed = "same";
    HandleApi parent = object(start("handles"));
    HandleApi first = parent.withModel("a");
    HandleApi second = parent.withModel("b");
    List<InstanceRef> children = children();
    assertEquals(2, children.size());
    assertNotEquals(children.get(0).instanceId(), children.get(1).instanceId());
    mShim.stop(children.get(0));
    assertEquals(1, count("DELETE /models/same"));
    assertThrows(IllegalStateException.class, first::name);
    assertEquals("name-same", second.name());
    mShim.stop(children.get(1));
    assertEquals(2, count("DELETE /models/same"));
  }

  @Test
  void eh_d8_a_child_may_return_a_child_that_ends_with_it() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    HandleApi inner = child.withModel("b");
    assertEquals("name-i2", inner.name());
    List<InstanceRef> children = children();
    assertEquals(2, children.size());
    assertEquals(children.get(0).instanceId(), children.get(1).parentInstanceId());
    mShim.stop(children.get(0));
    assertEquals(1, count("DELETE /inner/i2"));
    assertEquals(1, count("DELETE /models/h1"));
    assertTrue(children().isEmpty());
  }

  @Test
  void eh_d8_a_binding_with_no_nested_methods_gives_a_child_whose_methods_are_unavailable() throws Exception {
    HandleApi child = object(start("bare")).withModel("a");
    assertEquals(1, children().size());
    assertThrows(TengriException.class, child::name);
    mShim.stop(children().get(0));
    assertTrue(mSeen.stream().noneMatch(s -> s.startsWith("DELETE")));
  }

  @Test
  void eh_d8_a_missing_handle_is_an_http_failure_or_an_empty_optional() throws Exception {
    HandleApi parent = object(start("handles"));
    assertEquals(Optional.empty(), parent.maybeModel("x"));
    assertTrue(children().isEmpty());
  }

  @Test
  void eo_d25_restart_and_reconfigure_of_a_child_raise_not_restartable() throws Exception {
    InstanceRef started = start("handles");
    object(started).withModel("a");
    InstanceRef instance = children().get(0);
    assertThrows(NotRestartableException.class, () -> mShim.restart(instance));
    assertThrows(NotRestartableException.class, () -> mShim.reconfigure(instance, config()));
    // the failed calls leave the child as it was
    assertEquals(1, children().size());
    assertEquals(0, count("DELETE /models/h1"));
  }

  @Test
  void eo_d28_a_restart_stops_and_releases_the_children_and_the_parent_makes_a_new_one() throws Exception {
    InstanceRef started = start("handles");
    HandleApi parent = object(started);
    HandleApi child = parent.withModel("a");
    HandleApi inner = child.withModel("b");
    mShim.restart(started);
    assertEquals(1, count("DELETE /models/h1"));
    assertEquals(1, count("DELETE /inner/i2"));
    // the deepest first
    assertTrue(mSeen.indexOf("DELETE /inner/i2") < mSeen.indexOf("DELETE /models/h1"));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, inner::name);
    assertEquals(1, mShim.running().size());
    // the parent serves calls and makes a new child
    assertEquals("parent", object(started).name());
    HandleApi again = object(started).withModel("c");
    assertEquals(1, children().size());
    assertEquals("name-" + mCounterHandle(), again.name());
  }

  @Test
  void eo_d28_a_reconfigure_stops_and_releases_the_children() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    mShim.reconfigure(started, config());
    assertEquals(1, count("DELETE /models/h1"));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("name-h2", object(started).withModel("b").name());
  }

  @Test
  void eo_d28_a_failed_reconfigure_leaves_the_children_running() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    ComponentConfig bad = new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, "ftp://nowhere"));
    assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(started, bad));
    assertEquals(1, children().size());
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals("name-h1", child.name());
  }

  @Test
  void eo_d30_a_reconfigure_whose_report_call_fails_leaves_the_children_running() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    mParentCapsStatus = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(started, config()));
    assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    assertEquals(1, children().size());
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals("name-h1", child.name());
    assertEquals("parent", object(started).name());
  }

  @Test
  void eo_d28_the_release_of_a_child_goes_to_the_transport_that_issued_its_handle() throws Exception {
    InstanceRef started = start("handles");
    object(started).withModel("a");
    HttpServer other = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    List<String> otherSeen = new CopyOnWriteArrayList<>();
    other.createContext("/", ex -> {
      ex.getRequestBody().readAllBytes();
      otherSeen.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath());
      boolean caps = ex.getRequestURI().getPath().equals("/caps");
      byte[] out = caps ? "null".getBytes(StandardCharsets.UTF_8) : new byte[0];
      ex.sendResponseHeaders(200, out.length == 0 ? -1 : out.length);
      if (out.length > 0) ex.getResponseBody().write(out);
      ex.close();
    });
    other.start();
    try {
      mShim.reconfigure(started, new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, "http://" + other.getAddress()
        .getHostString() + ":" + other.getAddress().getPort())));
      assertEquals(1, count("DELETE /models/h1"));
      assertTrue(otherSeen.stream().noneMatch(r -> r.startsWith("DELETE")));
      assertTrue(children().isEmpty());
    }
    finally {
      other.stop(0);
    }
  }

  private String mCounterHandle() {
    return "h" + mCounter.get();
  }

  @Test
  void eh_d10_a_child_is_asked_for_its_capabilities_with_the_values_of_its_parent() throws Exception {
    mParentCaps = "{\"streaming\":true,\"limit\":5}";
    mChildCaps = "{\"streaming\":false,\"limit\":9}";
    InstanceRef started = start("handles");
    assertEquals(values(true, 5), started.capabilities());
    object(started).withModel("a");
    assertEquals(Map.of("streaming", true, "limit", 5L), Json.parse(mBodies.get("/models/h1/caps")));
    assertEquals(values(false, 9), children().get(0).capabilities());
    // the parent keeps its own
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
  }

  @Test
  void eh_d10_a_child_with_no_answer_keeps_the_values_of_its_parent() throws Exception {
    mParentCaps = "{\"streaming\":true,\"limit\":5}";
    object(start("handles")).withModel("a");
    assertEquals(values(true, 5), children().get(0).capabilities());
  }

  @Test
  void eh_d10_a_child_with_no_report_sends_no_request_and_keeps_the_values_of_its_parent() throws Exception {
    mParentCaps = "{\"streaming\":true,\"limit\":5}";
    mChildCaps = "{\"streaming\":false,\"limit\":9}";
    HandleApi child = object(start("bare")).withModel("a");
    assertEquals(1, children().size());
    assertEquals(values(false, 1), children().get(0).capabilities());
    assertTrue(mBodies.keySet().stream().noneMatch(p -> p.endsWith("/caps")));
    assertThrows(TengriException.class, child::name);
  }

  @Test
  void eh_d10_a_failing_report_of_a_child_releases_the_handle_and_makes_no_child() throws Exception {
    mChildCapsStatus = 500;
    mChildCaps = "{}";
    HandleApi parent = object(start("handles"));
    assertThrows(TengriException.class, () -> parent.withModel("a"));
    assertTrue(children().isEmpty());
    assertEquals(1, count("DELETE /models/h1"));
  }

  @Test
  void eh_d8_the_binding_check_finds_the_config_entries_of_the_nested_binding() throws Exception {
    Map<String, ConfigEntryDescription> entries = new java.util.LinkedHashMap<>();
    for (ConfigEntryDescription e : mShim.describe(new ComponentRef("secret", "com.diamondq.tengri.test.HandleApi")).entries())
      entries.put(e.name(), e);
    assertTrue(entries.get("token").required());
    // the request of a release is a request, so a header that names a config entry is secret
    assertTrue(entries.get("token").secret());
    assertFalse(entries.get("region").secret());
    // and the release sends it
    InstanceRef started = start("secret");
    object(started).withModel("a");
    assertEquals("name-h1", ((HandleApi) mShim.resolve(children().get(0))).name());
    mShim.stop(children().get(0));
    assertEquals(1, count("DELETE /models/h1"));
  }
}
