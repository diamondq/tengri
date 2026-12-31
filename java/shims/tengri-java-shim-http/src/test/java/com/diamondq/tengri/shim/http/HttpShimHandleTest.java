package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TestHost;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigInvalidException;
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

/** A method that returns a handle gives an ordinary, independent instance (EH-D8, EO-D35, EO-D36, JP-D17, JH-D49). */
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

  private Tengri mTengri;

  private HttpServer mServer;

  private final List<String> mSeen = new CopyOnWriteArrayList<>();

  private final Map<String, String> mBodies = new ConcurrentHashMap<>();

  private final AtomicInteger mCounter = new AtomicInteger();

  private volatile String mFixed;

  private volatile String mCreatorCaps = "null";

  private volatile String mHandleCaps = "null";

  private volatile int mHandleCapsStatus = 200;

  private volatile int mCreatorCapsStatus = 200;

  private volatile int mHealthStatus = 200;

  @BeforeEach
  void setUp() throws Exception {
    // the host knows the instances of the shim, so that a handle is turned into the proxy of its instance (JH-D49 point 1)
    mTengri = TestHost.host("http", mShim, new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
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
      else if (verb.equals("GET") && path.equals("/name")) reply = "creator";
      else if (verb.equals("GET") && path.endsWith("/name")) {
        String[] parts = path.split("/");
        reply = "name-" + parts[parts.length - 2];
      }
      else if (path.equals("/health")) status = mHealthStatus;
      else if (verb.equals("DELETE")) status = 204;
      else if (path.equals("/caps")) {
        reply = mCreatorCaps;
        status = mCreatorCapsStatus;
      }
      else if (path.endsWith("/caps")) {
        reply = mHandleCaps;
        status = mHandleCapsStatus;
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

  /** The instances that were made for a handle: those whose component is named after the method. */
  private List<InstanceRef> handles() {
    return mShim.running().stream().filter(i -> i.component().componentId().contains("/")).toList();
  }

  /** A second server, whose every answer is {@code other}, except the empty answers of a release and a report. */
  private HttpServer otherServer(List<String> seen) throws IOException {
    HttpServer other = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    other.createContext("/", ex -> {
      ex.getRequestBody().readAllBytes();
      String path = ex.getRequestURI().getPath();
      seen.add(ex.getRequestMethod() + " " + path);
      boolean delete = ex.getRequestMethod().equals("DELETE");
      byte[] out = delete ? new byte[0] : (path.endsWith("/caps") ? "null" : "other").getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(delete ? 204 : 200, out.length == 0 ? -1 : out.length);
      if (out.length > 0) ex.getResponseBody().write(out);
      ex.close();
    });
    other.start();
    return other;
  }

  private static ComponentConfig configOf(HttpServer server) {
    return new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, "http://" + server.getAddress().getHostString() + ":"
      + server.getAddress().getPort(), "token", "t0", "region", "eu"));
  }

  private long count(String request) {
    return mSeen.stream().filter(request::equals).count();
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new HandleApi.HandleApiCapabilities(streaming, limit).toValues();
  }

  @Test
  void eh_d8_a_handle_is_read_from_the_body_and_the_calls_of_the_handle_instance_carry_it() throws Exception {
    HandleApi creator = object(start("handles"));
    HandleApi made = creator.withModel("big");
    assertEquals("{\"model\":\"big\"}", mBodies.get("/models"));
    assertEquals("name-h1", made.name());
    assertTrue(mSeen.contains("GET /models/h1/name"));
    // the creator keeps its own methods, and the instance for the handle does not reuse them
    assertEquals("creator", creator.name());
    assertThrows(TengriException.class, () -> made.maybeModel("x"));
  }

  @Test
  void eo_d35_the_instance_for_a_handle_is_an_ordinary_instance_with_its_own_id_and_component_ref() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("big");
    List<InstanceRef> handles = handles();
    assertEquals(1, handles.size());
    InstanceRef instance = handles.get(0);
    assertEquals(new ComponentRef("handles/withModel", "com.diamondq.tengri.test.HandleApi"), instance.component());
    assertNotEquals(started.instanceId(), instance.instanceId());
    // its capability values start from its own described values, and not from those of its creator
    assertEquals(values(false, 1), instance.capabilities());
    assertEquals(2, mShim.running().size());
    assertEquals(made.name(), ((HandleApi) mShim.resolve(instance)).name());
    // the host finds it, by the component id of the instance and as the instance of its object
    assertEquals(1, mTengri.finder(HandleApi.class).find("(componentId=handles/withModel)").size());
    assertEquals(instance.instanceId(), mTengri.instanceOf(made).orElseThrow().instanceId().replaceFirst("^[^:]*:", ""));
  }

  @Test
  void jh_d49_the_result_is_the_proxy_of_the_instance_that_the_host_knows() throws Exception {
    HandleApi made = object(start("handles")).withModel("big");
    assertSame(made, mShim.resolve(handles().get(0)));
    assertTrue(mTengri.knownInstance(made).isPresent());
  }

  @Test
  void jp_d17_the_stop_of_an_instance_for_a_handle_sends_the_release_request_once() throws Exception {
    InstanceRef started = start("handles");
    HandleApi creator = object(started);
    HandleApi made = creator.withModel("big");
    InstanceRef instance = handles().get(0);
    assertEquals(0, count("DELETE /models/h1"));
    mShim.stop(instance);
    mShim.stop(instance);
    assertEquals(1, count("DELETE /models/h1"));
    assertTrue(handles().isEmpty());
    assertThrows(IllegalStateException.class, made::name);
    // the creator goes on
    assertEquals("creator", creator.name());
    assertEquals(1, mShim.running().size());
  }

  @Test
  void eo_d36_the_instance_is_stopped_by_whoever_has_its_proxy_through_the_finder() throws Exception {
    HandleApi made = object(start("handles")).withModel("big");
    var finder = mTengri.finder(HandleApi.class);
    finder.stop(finder.instanceOf(made).orElseThrow());
    assertEquals(1, count("DELETE /models/h1"));
    assertTrue(handles().isEmpty());
    assertThrows(IllegalStateException.class, made::name);
  }

  @Test
  void eo_d35_the_stop_of_the_creator_stops_no_instance_that_it_made() throws Exception {
    InstanceRef started = start("handles");
    HandleApi first = object(started).withModel("a");
    HandleApi second = object(started).withModel("b");
    mShim.stop(started);
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals(0, count("DELETE /models/h2"));
    assertEquals(2, mShim.running().size());
    assertEquals("name-h1", first.name());
    assertEquals("name-h2", second.name());
    // the instances end with the close of the host, which releases each
    mShim.close();
    assertEquals(1, count("DELETE /models/h1"));
    assertEquals(1, count("DELETE /models/h2"));
    assertThrows(IllegalStateException.class, first::name);
  }

  @Test
  void eo_d36_the_close_of_the_shim_releases_the_instances_for_handles() throws Exception {
    object(start("handles")).withModel("a");
    mShim.close();
    assertEquals(1, count("DELETE /models/h1"));
  }

  @Test
  void eo_d36_a_second_call_that_gives_the_same_handle_makes_a_second_instance() throws Exception {
    mFixed = "same";
    HandleApi creator = object(start("handles"));
    HandleApi first = creator.withModel("a");
    HandleApi second = creator.withModel("b");
    List<InstanceRef> handles = handles();
    assertEquals(2, handles.size());
    assertNotEquals(handles.get(0).instanceId(), handles.get(1).instanceId());
    mShim.stop(handles.get(0));
    assertEquals(1, count("DELETE /models/same"));
    assertThrows(IllegalStateException.class, first::name);
    assertEquals("name-same", second.name());
    mShim.stop(handles.get(1));
    assertEquals(2, count("DELETE /models/same"));
  }

  @Test
  void eo_d35_an_instance_for_a_handle_may_make_another_and_each_is_independent() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    HandleApi inner = made.withModel("b");
    assertEquals("name-i2", inner.name());
    List<InstanceRef> handles = handles();
    assertEquals(2, handles.size());
    mShim.stop(handles.get(0));
    // the stop of the first sends its own release, and the second goes on
    assertEquals(1, count("DELETE /models/h1"));
    assertEquals(0, count("DELETE /inner/i2"));
    assertEquals("name-i2", inner.name());
    assertEquals(1, handles().size());
    mShim.stop(handles.get(1));
    assertEquals(1, count("DELETE /inner/i2"));
    assertTrue(handles().isEmpty());
  }

  @Test
  void eh_d8_a_binding_with_no_nested_methods_gives_an_instance_whose_methods_are_unavailable() throws Exception {
    HandleApi made = object(start("bare")).withModel("a");
    assertEquals(1, handles().size());
    assertThrows(TengriException.class, made::name);
    mShim.stop(handles().get(0));
    assertTrue(mSeen.stream().noneMatch(s -> s.startsWith("DELETE")));
  }

  @Test
  void eh_d8_a_missing_handle_is_an_http_failure_or_an_empty_optional() throws Exception {
    HandleApi creator = object(start("handles"));
    assertEquals(Optional.empty(), creator.maybeModel("x"));
    assertTrue(handles().isEmpty());
  }

  @Test
  void eo_d35_an_instance_for_a_handle_is_restarted_as_any_other() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    InstanceRef instance = handles().get(0);
    mShim.restart(instance);
    // the handle stays, and nothing is released
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals("name-h1", made.name());
    assertEquals(1, handles().size());
    assertEquals(instance.instanceId(), handles().get(0).instanceId());
  }

  @Test
  void eo_d35_an_instance_for_a_handle_is_reconfigured_and_its_release_goes_to_its_new_transport() throws Exception {
    List<String> otherSeen = new CopyOnWriteArrayList<>();
    HttpServer other = otherServer(otherSeen);
    try {
      HandleApi made = object(start("handles")).withModel("a");
      InstanceRef instance = handles().get(0);
      mShim.reconfigure(instance, configOf(other));
      assertEquals("other", made.name());
      assertEquals(0, count("DELETE /models/h1"));
      mShim.stop(instance);
      assertTrue(otherSeen.contains("DELETE /models/h1"));
      assertEquals(0, count("DELETE /models/h1"));
    }
    finally {
      other.stop(0);
    }
  }

  @Test
  void eo_d35_a_failed_reconfigure_of_an_instance_for_a_handle_keeps_it_as_it_was() throws Exception {
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    ComponentConfig bad = new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, "ftp://nowhere"));
    assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(instance, bad));
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals("name-h1", made.name());
  }

  @Test
  void eo_d35_a_restart_of_the_creator_stops_and_releases_no_instance_that_it_made() throws Exception {
    InstanceRef started = start("handles");
    HandleApi creator = object(started);
    HandleApi made = creator.withModel("a");
    HandleApi inner = made.withModel("b");
    mShim.restart(started);
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals(0, count("DELETE /inner/i2"));
    assertEquals(2, handles().size());
    assertEquals("name-h1", made.name());
    assertEquals("name-i2", inner.name());
    assertEquals("creator", creator.name());
    // the creator makes a new one, and the others stay
    assertEquals("name-h3", creator.withModel("c").name());
    assertEquals(3, handles().size());
  }

  @Test
  void eo_d35_a_reconfigure_of_the_creator_stops_and_releases_no_instance_that_it_made() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    mShim.reconfigure(started, config());
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals(1, handles().size());
    assertEquals("name-h1", made.name());
    assertEquals("name-h2", object(started).withModel("b").name());
  }

  @Test
  void eo_d36_the_release_goes_to_the_transport_of_the_instance_and_the_old_transport_of_the_creator_is_not_kept() throws Exception {
    List<String> otherSeen = new CopyOnWriteArrayList<>();
    HttpServer other = otherServer(otherSeen);
    try {
      InstanceRef started = start("handles");
      HandleApi made = object(started).withModel("a");
      mShim.reconfigure(started, configOf(other));
      // the instance for the handle still calls the server that gave the handle, with its own transport
      assertEquals("name-h1", made.name());
      mShim.stop(handles().get(0));
      assertEquals(1, count("DELETE /models/h1"));
      assertTrue(otherSeen.stream().noneMatch(r -> r.startsWith("DELETE")));
    }
    finally {
      other.stop(0);
    }
  }

  @Test
  void eo_d37_a_restart_of_an_instance_for_a_handle_makes_the_health_request_and_asks_for_the_capabilities() throws Exception {
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    // a new instance for a handle makes no health request of its own
    assertEquals(1, count("GET /health"));
    assertEquals(1, count("POST /models/h1/caps"));
    mHandleCaps = "{\"streaming\":false,\"limit\":9}";
    mShim.restart(instance);
    assertEquals(2, count("GET /health"));
    assertEquals(2, count("POST /models/h1/caps"));
    assertEquals(values(false, 9), handles().get(0).capabilities());
    assertEquals("name-h1", made.name());
  }

  @Test
  void eo_d37_a_restart_of_an_instance_for_a_handle_whose_health_check_fails_keeps_it_as_it_was() throws Exception {
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    mHealthStatus = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.restart(instance));
    // no capabilities call is made after a failed health check, and nothing is released
    assertEquals(1, count("POST /models/h1/caps"));
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals(1, handles().size());
    mHealthStatus = 200;
    assertEquals("name-h1", made.name());
  }

  @Test
  void eo_d37_a_restart_of_an_instance_for_a_handle_whose_capabilities_call_fails_keeps_it_as_it_was() throws Exception {
    mHandleCaps = "{\"streaming\":false,\"limit\":9}";
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    mHandleCaps = "{\"streaming\":true,\"limit\":3}";
    mHandleCapsStatus = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.restart(instance));
    assertEquals(values(false, 9), handles().get(0).capabilities());
    mHandleCapsStatus = 200;
    assertEquals("name-h1", made.name());
    assertEquals(0, count("DELETE /models/h1"));
  }

  @Test
  void eo_d37_a_reconfigure_of_an_instance_for_a_handle_makes_the_health_request_of_the_new_config() throws Exception {
    List<String> otherSeen = new CopyOnWriteArrayList<>();
    HttpServer other = otherServer(otherSeen);
    try {
      HandleApi made = object(start("handles")).withModel("a");
      InstanceRef instance = handles().get(0);
      mShim.reconfigure(instance, configOf(other));
      assertTrue(otherSeen.contains("GET /health"));
      assertTrue(otherSeen.contains("POST /models/h1/caps"));
      assertEquals(1, count("GET /health"));
      assertEquals("other", made.name());
    }
    finally {
      other.stop(0);
    }
  }

  @Test
  void eo_d37_a_reconfigure_of_an_instance_for_a_handle_whose_health_check_fails_keeps_it_as_it_was() throws Exception {
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    mHealthStatus = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(instance, config()));
    assertEquals(1, count("POST /models/h1/caps"));
    assertEquals(0, count("DELETE /models/h1"));
    mHealthStatus = 200;
    assertEquals("name-h1", made.name());
    assertEquals(1, handles().size());
  }

  @Test
  void eo_d30_a_reconfigure_of_the_creator_whose_report_call_fails_leaves_the_instances_running() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    mCreatorCapsStatus = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(started, config()));
    assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    assertEquals(1, handles().size());
    assertEquals(0, count("DELETE /models/h1"));
    assertEquals("name-h1", made.name());
    assertEquals("creator", object(started).name());
  }

  @Test
  void eo_d36_an_instance_for_a_handle_is_asked_for_its_capabilities_with_its_own_described_values() throws Exception {
    mCreatorCaps = "{\"streaming\":true,\"limit\":5}";
    mHandleCaps = "{\"streaming\":false,\"limit\":9}";
    InstanceRef started = start("handles");
    assertEquals(values(true, 5), started.capabilities());
    object(started).withModel("a");
    // the described values of the contract, and not the values that its creator reported (EO-D36 point 4)
    assertEquals(Map.of("streaming", false, "limit", 1L), Json.parse(mBodies.get("/models/h1/caps")));
    assertEquals(values(false, 9), handles().get(0).capabilities());
    // the creator keeps its own
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d36_an_instance_with_no_answer_keeps_its_described_values_and_not_those_of_its_creator() throws Exception {
    mCreatorCaps = "{\"streaming\":true,\"limit\":5}";
    object(start("handles")).withModel("a");
    assertEquals(values(false, 1), handles().get(0).capabilities());
  }

  @Test
  void eh_d10_an_instance_with_no_report_sends_no_request_and_keeps_its_described_values() throws Exception {
    mCreatorCaps = "{\"streaming\":true,\"limit\":5}";
    mHandleCaps = "{\"streaming\":false,\"limit\":9}";
    HandleApi made = object(start("bare")).withModel("a");
    assertEquals(1, handles().size());
    assertEquals(values(false, 1), handles().get(0).capabilities());
    assertTrue(mBodies.keySet().stream().noneMatch(p -> p.endsWith("/caps")));
    assertThrows(TengriException.class, made::name);
  }

  @Test
  void eh_d10_a_failing_report_of_a_new_instance_releases_the_handle_and_makes_no_instance() throws Exception {
    mHandleCapsStatus = 500;
    mHandleCaps = "{}";
    HandleApi creator = object(start("handles"));
    assertThrows(TengriException.class, () -> creator.withModel("a"));
    assertTrue(handles().isEmpty());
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
    assertEquals("name-h1", ((HandleApi) mShim.resolve(handles().get(0))).name());
    mShim.stop(handles().get(0));
    assertEquals(1, count("DELETE /models/h1"));
  }
}
