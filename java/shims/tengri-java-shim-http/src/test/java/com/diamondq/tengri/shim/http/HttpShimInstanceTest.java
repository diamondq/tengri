package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.AuthenticationFailedException;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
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

/**
 * JP-D2 and JP-D5: the config entries of a component and its instances, against a mock server of the JDK.
 */
class HttpShimInstanceTest {

  /** A mock server that records the requests and answers each with the status that the test sets. */
  private static final class Mock {

    final HttpServer server;

    final List<String> seen = new CopyOnWriteArrayList<>();

    volatile int status = 200;

    Mock() throws IOException {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext("/", ex -> {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        seen.add(ex.getRequestMethod() + " " + ex.getRequestURI() + (auth == null ? "" : " auth=" + auth));
        ex.sendResponseHeaders(status, -1);
        ex.close();
      });
      server.start();
    }

    String url() {
      return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    void stop() {
      server.stop(0);
    }
  }

  private static final String HEALTH_FILE = "componentId: tts\ncontractId: com.diamondq.tengri.test.TextToSpeech\ncapabilities: {gpu: true}\n"
    + "binding:\n  health: {request: {verb: GET, path: \"/health/{config.tenant}\", headers: {Authorization: \"Bearer "
    + "{config.token}\"}}}\n  methods:\n    speak:\n      request:\n        verb: POST\n        path: /speak/{voice}\n"
    + "        query: {key: \"{config.apiKey}\"}\n        headers: {X-Key: \"{config.apiKey}\", X-Plain: "
    + "\"{config.tenant}\"}\n        body: {encoding: json, fields: {t: \"{config.tenant}\", u: \"{text}\"}}\n";

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private final List<Mock> mMocks = new CopyOnWriteArrayList<>();

  private ComponentRef mRef;

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
  }

  @AfterEach
  void tearDown() {
    for (Mock m : mMocks)
      m.stop();
    mShim.close();
  }

  // ---- helpers ----

  private Mock mock() throws IOException {
    Mock m = new Mock();
    mMocks.add(m);
    return m;
  }

  private ComponentRef instance(String id, String content) throws IOException {
    Files.writeString(mTemp.resolve(id + ".yaml"), content, StandardCharsets.UTF_8);
    return new ComponentRef(id, "com.diamondq.tengri.test.TextToSpeech");
  }

  private static String simple(String id, String extra) {
    return "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.TextToSpeech\ncapabilities: {gpu: true}\n" + extra
      + "binding:\n  methods: {}\n";
  }

  private static ComponentConfig cfg(String... keyValues) {
    Map<String, String> m = new java.util.LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2)
      m.put(keyValues[i], keyValues[i + 1]);
    return new ComponentConfig(m);
  }

  private static ConfigEntryDescription entry(List<ConfigEntryDescription> entries, String name) {
    return entries.stream().filter(e -> e.name().equals(name)).findFirst().orElseThrow();
  }

  private String deadUrl() throws IOException {
    Mock m = new Mock();
    String url = m.url();
    m.stop();
    return url;
  }

  // ---- JP-D5: the entries ----

  @Test
  void jp_d5_describe_gives_the_three_fixed_entries_and_the_binding_entries() throws Exception {
    mRef = instance("tts", HEALTH_FILE);
    List<ConfigEntryDescription> entries = mShim.describe(mRef).entries();
    assertEquals(List.of("baseUrl", "trustStore", "trustStorePassword", "timeoutSeconds", "tenant", "token", "apiKey"), entries.stream()
      .map(ConfigEntryDescription::name).toList());
    ConfigEntryDescription base = entry(entries, "baseUrl");
    assertEquals(ConfigEntryKind.text, base.kind());
    assertTrue(base.required());
    assertFalse(base.secret());
    ConfigEntryDescription trust = entry(entries, "trustStore");
    assertEquals(ConfigEntryKind.text, trust.kind());
    assertFalse(trust.required());
    assertFalse(trust.secret());
    assertNull(trust.defaultValue());
    ConfigEntryDescription timeout = entry(entries, "timeoutSeconds");
    assertEquals(ConfigEntryKind.number, timeout.kind());
    assertFalse(timeout.required());
    assertFalse(timeout.secret());
    assertEquals("30", timeout.defaultValue());
  }

  @Test
  void jp_d5_an_entry_is_secret_only_when_it_is_in_headers_alone() throws Exception {
    mRef = instance("tts", HEALTH_FILE);
    List<ConfigEntryDescription> entries = mShim.describe(mRef).entries();
    ConfigEntryDescription token = entry(entries, "token");
    assertEquals(ConfigEntryKind.text, token.kind());
    assertTrue(token.required());
    assertTrue(token.secret(), "token is only in a header of the health request");
    assertFalse(entry(entries, "apiKey").secret(), "apiKey is also in a query");
    assertFalse(entry(entries, "tenant").secret(), "tenant is in a path, a body and a header");
  }

  @Test
  void jp_d5_an_entry_in_a_header_of_two_requests_is_secret_and_a_response_header_is_not_a_request_header()
    throws Exception {
    String file = simple("tts", "").replace("methods: {}", "methods:\n    a:\n      request: {verb: GET, path: /a, "
      + "headers: {A: \"{config.one}\"}}\n    b:\n      request: {verb: GET, path: /b, headers: {B: \"{config.one}\"}}\n"
      + "      response: {result: {encoding: json, headers: {h: \"{config.two}\"}}}\n");
    mRef = instance("tts", file);
    List<ConfigEntryDescription> entries = mShim.describe(mRef).entries();
    assertTrue(entry(entries, "one").secret());
    assertFalse(entry(entries, "two").secret());
  }

  @Test
  void jp_d5_defaults_are_the_defaults_of_the_entries_given_as_text() throws Exception {
    String file = simple("tts", "defaults: {baseUrl: \"http://localhost:8880\", timeoutSeconds: 5, token: abc, "
      + "tenant: true}\n").replace("methods: {}", "health: {request: {verb: GET, path: \"/{config.tenant}\", headers: "
        + "{A: \"{config.token}\"}}}\n  methods: {}");
    mRef = instance("tts", file);
    List<ConfigEntryDescription> entries = mShim.describe(mRef).entries();
    assertEquals("http://localhost:8880", entry(entries, "baseUrl").defaultValue());
    assertEquals("5", entry(entries, "timeoutSeconds").defaultValue());
    assertEquals("abc", entry(entries, "token").defaultValue());
    assertEquals("true", entry(entries, "tenant").defaultValue());
  }

  @Test
  void jp_d19_a_default_that_is_no_entry_makes_a_failing_candidate_that_names_it() throws Exception {
    mRef = instance("tts", simple("tts", "defaults: {nothing: x}\n"));
    assertEquals(1, mShim.discover(null).components().size());
    ComponentFailedException described = assertThrows(ComponentFailedException.class, () -> mShim.describe(mRef));
    assertTrue(described.reason().contains("nothing") && described.reason().contains("tts.yaml"), described.reason());
    ComponentFailedException started = assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg()));
    assertTrue(started.reason().contains("nothing"), started.reason());
  }

  @Test
  void jp_d19_malformed_defaults_make_failing_candidates() throws Exception {
    instance("a", simple("a", "defaults: [1, 2]\n"));
    instance("b", simple("b", "defaults: {x: [1]}\n"));
    instance("c", simple("c", "defaults: {x: 1.5}\n"));
    instance("d", simple("d", "defaults: {baseUrl: \"http://localhost:1\"}\n"));
    assertEquals(List.of("a", "b", "c", "d"), mShim.discover(null).components().stream().map(ComponentRef::componentId)
      .sorted().toList());
    for (String id : List.of("a", "b", "c")) {
      ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(
        new ComponentRef(id, "com.diamondq.tengri.test.TextToSpeech")));
      assertTrue(ex.reason().contains(id + ".yaml"), ex.reason());
    }
    assertEquals(4, mShim.describe(new ComponentRef("d", "com.diamondq.tengri.test.TextToSpeech")).entries().size());
  }

  @Test
  void jp_d5_a_config_is_applied_over_the_defaults() throws Exception {
    Mock mock = mock();
    mRef = instance("tts", simple("tts", "defaults: {baseUrl: \"" + mock.url() + "\"}\n"));
    InstanceRef first = mShim.start(mRef, cfg());
    assertEquals(1, mock.seen.size(), "the default baseUrl was used");
    Mock other = mock();
    mShim.start(mRef, cfg("baseUrl", other.url()));
    assertEquals(1, other.seen.size(), "the config wins over the default");
    assertNotEquals(first.instanceId(), mShim.running().get(1).instanceId());
  }

  @Test
  void jp_d5_a_required_entry_with_no_value_is_config_invalid_for_that_entry() throws Exception {
    mRef = instance("tts", HEALTH_FILE);
    Mock mock = mock();
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(mRef, cfg("baseUrl", mock
      .url(), "tenant", "t")));
    assertEquals("token", ex.entry());
    ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(mRef, cfg("tenant", "t", "token", "x")));
    assertEquals("baseUrl", ex.entry());
    ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(mRef, null));
    assertEquals("baseUrl", ex.entry());
    assertTrue(mock.seen.isEmpty());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jp_d5_a_base_url_that_is_not_absolute_http_or_https_is_config_invalid() throws Exception {
    mRef = instance("tts", simple("tts", ""));
    for (String bad : List.of("localhost:8880", "/relative", "ftp://host/x", "http://", "not a url", "file:///x")) {
      ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(mRef, cfg("baseUrl",
        bad)), bad);
      assertEquals("baseUrl", ex.entry(), bad);
    }
  }

  @Test
  void jp_d5_a_timeout_that_is_not_a_positive_whole_number_is_config_invalid() throws Exception {
    mRef = instance("tts", simple("tts", ""));
    Mock mock = mock();
    for (String bad : List.of("0", "-1", "1.5", "soon")) {
      ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(mRef, cfg("baseUrl", mock
        .url(), "timeoutSeconds", bad)), bad);
      assertEquals("timeoutSeconds", ex.entry(), bad);
    }
    assertNotEquals(null, mShim.start(mRef, cfg("baseUrl", mock.url(), "timeoutSeconds", "2")));
  }

  // ---- JP-D2: start, health ----

  @Test
  void jp_d2_start_makes_the_health_request_with_the_config_and_gives_the_instance_capabilities() throws Exception {
    Mock mock = mock();
    mRef = instance("tts", HEALTH_FILE);
    InstanceRef instance = mShim.start(mRef, cfg("baseUrl", mock.url() + "/", "token", "s3", "tenant", "a b",
      "apiKey", "k"));
    assertEquals(List.of("GET /health/a%20b auth=Bearer s3"), mock.seen);
    assertEquals(mRef, instance.component());
    assertEquals(Boolean.TRUE, instance.capabilities().get("gpu").flag());
    assertEquals(List.of(instance), mShim.running());
  }

  @Test
  void jp_d2_start_fails_when_the_health_status_is_not_ok() throws Exception {
    Mock mock = mock();
    mock.status = 503;
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}}\n  "
      + "methods: {}"));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", mock
      .url())));
    assertEquals("tts", ex.componentId());
    assertTrue(ex.reason().contains("503"), ex.reason());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jp_d2_health_ok_may_name_other_statuses() throws Exception {
    Mock mock = mock();
    mock.status = 204;
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}, ok: "
      + "[200, 204]}\n  methods: {}"));
    assertEquals(1, mShim.start(mRef, cfg("baseUrl", mock.url())).capabilities().size());
    mock.status = 201;
    assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", mock.url())));
  }

  private ComponentRef healthComponent(String okPart) throws IOException {
    return instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}" + okPart
      + "}\n  methods: {}"));
  }

  @Test
  void jp_d12_a_401_or_403_on_the_health_request_of_start_is_authentication_failed() throws Exception {
    Mock mock = mock();
    mRef = healthComponent("");
    for (int status : new int[] {401, 403}) {
      mock.status = status;
      AuthenticationFailedException ex = assertThrows(AuthenticationFailedException.class, () -> mShim.start(mRef,
        cfg("baseUrl", mock.url())));
      assertEquals("tts", ex.componentId());
    }
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jp_d12_other_statuses_stay_component_failed() throws Exception {
    Mock mock = mock();
    mRef = healthComponent("");
    for (int status : new int[] {400, 404, 500, 503}) {
      mock.status = status;
      assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", mock.url())));
    }
  }

  @Test
  void jp_d12_a_401_that_the_ok_of_the_health_names_is_ok() throws Exception {
    Mock mock = mock();
    mock.status = 401;
    mRef = healthComponent(", ok: [200, 401]");
    assertEquals(1, mShim.start(mRef, cfg("baseUrl", mock.url())).capabilities().size());
  }

  @Test
  void jp_d12_restart_and_reconfigure_raise_authentication_failed_and_keep_the_instance() throws Exception {
    Mock mock = mock();
    mRef = healthComponent("");
    InstanceRef instance = mShim.start(mRef, cfg("baseUrl", mock.url()));
    mock.status = 403;
    assertEquals("tts", assertThrows(AuthenticationFailedException.class, () -> mShim.restart(instance)).componentId());
    assertEquals("tts", assertThrows(AuthenticationFailedException.class, () -> mShim.reconfigure(instance, cfg(
      "baseUrl", mock.url()))).componentId());
    assertEquals(List.of(instance), mShim.running());
  }

  @Test
  void jp_d12_with_no_health_request_a_401_does_not_fail_the_start() throws Exception {
    Mock mock = mock();
    mock.status = 401;
    mRef = instance("tts", simple("tts", ""));
    assertEquals(1, mShim.start(mRef, cfg("baseUrl", mock.url())).capabilities().size());
  }

  @Test
  void jp_d2_a_wrong_base_url_fails_the_start() throws Exception {
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}}\n  "
      + "methods: {}"));
    assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", deadUrl())));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jp_d2_a_malformed_health_request_fails_the_start() throws Exception {
    Mock mock = mock();
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: \"/{x}\"}}\n  "
      + "methods: {}"));
    assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", mock.url())));
  }

  @Test
  void jp_d2_with_no_health_start_only_connects_and_any_status_counts() throws Exception {
    Mock mock = mock();
    mock.status = 404;
    mRef = instance("tts", simple("tts", ""));
    InstanceRef instance = mShim.start(mRef, cfg("baseUrl", mock.url()));
    assertEquals(1, mock.seen.size());
    assertTrue(mock.seen.get(0).startsWith("HEAD "), mock.seen.get(0));
    assertEquals(List.of(instance), mShim.running());
  }

  @Test
  void jp_d2_with_no_health_a_refused_connection_fails_the_start() throws Exception {
    mRef = instance("tts", simple("tts", ""));
    assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", deadUrl())));
  }

  @Test
  void jp_d2_a_trust_store_that_cannot_be_read_fails_the_start() throws Exception {
    Mock mock = mock();
    mRef = instance("tts", simple("tts", ""));
    assertThrows(ComponentFailedException.class, () -> mShim.start(mRef, cfg("baseUrl", mock.url(), "trustStore", mTemp
      .resolve("missing.p12").toString())));
  }

  @Test
  void jp_d2_an_unknown_component_is_not_found() {
    assertThrows(com.diamondq.tengri.shim.ComponentNotFoundException.class, () -> mShim.start(new ComponentRef("x",
      "com.diamondq.tengri.test.TextToSpeech"), cfg("baseUrl", "http://localhost")));
  }

  // ---- JP-D2: instances ----

  @Test
  void jp_d2_two_instances_of_one_component_have_their_own_ids_and_servers() throws Exception {
    Mock one = mock();
    Mock two = mock();
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}}\n  "
      + "methods: {}"));
    InstanceRef a = mShim.start(mRef, cfg("baseUrl", one.url()));
    InstanceRef b = mShim.start(mRef, cfg("baseUrl", two.url()));
    assertNotEquals(a.instanceId(), b.instanceId());
    assertEquals(List.of(a, b), mShim.running());
    mShim.restart(b);
    assertEquals(1, one.seen.size());
    assertEquals(2, two.seen.size());
  }

  @Test
  void jp_d2_stop_drops_the_instance_and_does_not_touch_the_server() throws Exception {
    Mock mock = mock();
    mRef = instance("tts", simple("tts", ""));
    InstanceRef a = mShim.start(mRef, cfg("baseUrl", mock.url()));
    InstanceRef b = mShim.start(mRef, cfg("baseUrl", mock.url()));
    int before = mock.seen.size();
    mShim.stop(a);
    assertEquals(before, mock.seen.size());
    assertEquals(List.of(b), mShim.running());
    mShim.stop(a);
    mShim.stop(new InstanceRef("nope", mRef, Map.of()));
    mShim.stop(null);
    assertEquals(List.of(b), mShim.running());
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(a));
  }

  @Test
  void jp_d2_restart_checks_again_and_keeps_the_instance() throws Exception {
    Mock mock = mock();
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}}\n  "
      + "methods: {}"));
    InstanceRef a = mShim.start(mRef, cfg("baseUrl", mock.url()));
    mShim.restart(a);
    assertEquals(2, mock.seen.size());
    mock.status = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.restart(a));
    assertEquals(List.of(a), mShim.running(), "a failed restart keeps the instance and its id");
    mock.status = 200;
    mShim.restart(a);
    assertEquals(List.of(a), mShim.running());
  }

  @Test
  void jp_d2_a_failed_reconfigure_keeps_the_old_config() throws Exception {
    Mock old = mock();
    Mock fresh = mock();
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}}\n  "
      + "methods: {}"));
    InstanceRef a = mShim.start(mRef, cfg("baseUrl", old.url()));
    assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(a, cfg("baseUrl", "nonsense")));
    fresh.status = 500;
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(a, cfg("baseUrl", fresh.url())));
    int fresh0 = fresh.seen.size();
    int old0 = old.seen.size();
    mShim.restart(a);
    assertEquals(old0 + 1, old.seen.size(), "restart still uses the old baseUrl");
    assertEquals(fresh0, fresh.seen.size());
  }

  @Test
  void jp_d2_reconfigure_changes_the_config_and_keeps_the_id() throws Exception {
    Mock old = mock();
    Mock fresh = mock();
    mRef = instance("tts", simple("tts", "").replace("methods: {}", "health: {request: {verb: GET, path: /h}}\n  "
      + "methods: {}"));
    InstanceRef a = mShim.start(mRef, cfg("baseUrl", old.url()));
    mShim.reconfigure(a, cfg("baseUrl", fresh.url()));
    assertEquals(1, fresh.seen.size());
    mShim.restart(a);
    assertEquals(2, fresh.seen.size());
    assertEquals(1, old.seen.size());
    assertEquals(a.instanceId(), mShim.running().get(0).instanceId());
  }

  @Test
  void jp_d2_an_unknown_instance_is_not_found() throws Exception {
    mRef = instance("tts", simple("tts", ""));
    InstanceRef ghost = new InstanceRef("ghost", mRef, Map.of());
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(ghost));
    assertThrows(InstanceNotFoundException.class, () -> mShim.reconfigure(ghost, cfg("baseUrl",
      "http://localhost")));
    assertThrows(InstanceNotFoundException.class, () -> mShim.resolve(ghost));
  }

  @Test
  void jp_d2_instances_need_a_configured_shim() {
    HttpShim bare = new HttpShim();
    assertThrows(ShimNotConfiguredException.class, bare::running);
    assertThrows(ShimNotConfiguredException.class, () -> bare.start(new ComponentRef("x", "com.diamondq.tengri.test.y"), cfg()));
  }
}
