package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.Tengri;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JP-D13 and JP-D14: an HTTP component that requires a service, with the service as an embedded component of a Tengri object.
 */
class HttpShimRequiresTest {

  /** A mock server that records the requests and answers 200. */
  private static final class Mock {

    final HttpServer server;

    final List<String> seen = new CopyOnWriteArrayList<>();

    Mock() throws IOException {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext("/", ex -> {
        seen.add(ex.getRequestMethod() + " " + ex.getRequestURI());
        ex.sendResponseHeaders(200, -1);
        ex.close();
      });
      server.start();
    }

    String url() {
      return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }
  }

  /** The service object: the endpoints it gives, and whether it was closed when its instance stopped. */
  private static final class FakeService
    implements ServiceApi, AutoCloseable {

    final Map<String, String> endpoints;

    FakeService(Map<String, String> pEndpoints) {
      endpoints = pEndpoints;
    }

    @Override
    public Map<String, String> endpoints() {
      return endpoints;
    }

    @Override
    public void close() {
      sCloses.add(endpoints.toString());
    }
  }

  private static final List<String> sCloses = new CopyOnWriteArrayList<>();

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private final List<Mock> mMocks = new ArrayList<>();

  private final List<ComponentConfig> mServiceConfigs = new CopyOnWriteArrayList<>();

  private Tengri mTengri;

  @BeforeEach
  void setUp() {
    sCloses.clear();
  }

  @AfterEach
  void tearDown() {
    mShim.close();
    for (Mock m : mMocks)
      m.server.stop(0);
  }

  // ---- helpers ----

  private Mock mock() throws IOException {
    Mock m = new Mock();
    mMocks.add(m);
    return m;
  }

  /** Builds the Tengri object with a service component {@code svc} whose endpoints are given, and attaches the shim. */
  private void host(Map<String, String> endpoints)
    throws Exception {
    Path components = Files.createDirectories(mTemp.resolve("jar"));
    EmbeddedComponent service = EmbeddedComponent.of("svc", ServiceApi.class, null, null, false, true, config -> {
      mServiceConfigs.add(config);
      return new FakeService(endpoints);
    });
    mTengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", components.toString())))
      .embeddedComponent(service).build();
    mShim.attach(mTengri);
    Path files = Files.createDirectories(mTemp.resolve("http"));
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, files.toString().replace('\\', '/'))));
  }

  private ComponentRef instance(String requires)
    throws IOException {
    String content = "componentId: tts\ncontractId: com.diamondq.tengri.test.TextToSpeech\nrequires: " + requires
      + "\nbinding:\n  health: {request: {verb: GET, path: /health}}\n  methods: {}\n";
    Files.writeString(mTemp.resolve("http").resolve("tts.yaml"), content, StandardCharsets.UTF_8);
    return new ComponentRef("tts", "com.diamondq.tengri.test.TextToSpeech");
  }

  private static String requires(String shared) {
    return "[{component: svc, javaInterface: " + ServiceApi.class.getName() + shared + "}]";
  }

  private static ComponentConfig cfg(String... keyValues) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2)
      m.put(keyValues[i], keyValues[i + 1]);
    return new ComponentConfig(m);
  }

  // ---- tests ----

  @Test
  void jp_d13_start_fills_the_base_url_from_the_service_and_baseUrl_is_not_required() throws Exception {
    Mock mock = mock();
    host(Map.of("baseUrl", mock.url()));
    ComponentRef ref = instance(requires(""));
    ConfigEntryDescription base = mShim.describe(ref).entries().stream()
      .filter(e -> e.name().equals(HttpShim.ENTRY_BASE_URL)).findFirst().orElseThrow();
    assertFalse(base.required());
    mShim.start(ref, cfg());
    assertEquals(List.of("GET /health"), mock.seen);
    assertEquals(1, mServiceConfigs.size());
    assertEquals(Map.of(), mServiceConfigs.get(0).settings(), "a shared service is asked with no config");
  }

  @Test
  void jp_d13_a_base_url_in_the_config_wins_but_the_service_still_starts() throws Exception {
    Mock fromService = mock();
    Mock fromConfig = mock();
    host(Map.of("baseUrl", fromService.url()));
    ComponentRef ref = instance(requires(""));
    mShim.start(ref, cfg("baseUrl", fromConfig.url()));
    assertEquals(List.of("GET /health"), fromConfig.seen);
    assertTrue(fromService.seen.isEmpty());
    assertEquals(1, mServiceConfigs.size());
  }

  @Test
  void jp_d13_no_base_url_anywhere_is_ConfigInvalid_and_the_service_is_stopped() throws Exception {
    host(Map.of("other", "x"));
    ComponentRef ref = instance(requires(""));
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, cfg()));
    assertEquals(HttpShim.ENTRY_BASE_URL, ex.entry());
    assertEquals(1, sCloses.size(), "the service that the failed start began is stopped");
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jp_d13_a_service_that_fails_to_start_fails_start() throws Exception {
    host(Map.of("baseUrl", "http://localhost:1"));
    Files.writeString(mTemp.resolve("http").resolve("tts.yaml"), "componentId: tts\ncontractId: com.diamondq.tengri.test.TextToSpeech\n"
      + "requires: [{component: missing, javaInterface: " + ServiceApi.class.getName() + "}]\nbinding:\n  methods: {}\n",
      StandardCharsets.UTF_8);
    ComponentRef ref = new ComponentRef("tts", "com.diamondq.tengri.test.TextToSpeech");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.start(ref, cfg()));
    assertTrue(ex.reason().contains("missing"), ex.reason());
  }

  @Test
  void jp_d13_stop_stops_the_service_the_instance_started() throws Exception {
    Mock mock = mock();
    host(Map.of("baseUrl", mock.url()));
    InstanceRef instance = mShim.start(instance(requires("")), cfg());
    assertTrue(sCloses.isEmpty());
    mShim.stop(instance);
    assertEquals(1, sCloses.size());
    mShim.stop(instance);
    assertEquals(1, sCloses.size(), "a second stop does nothing");
  }

  @Test
  void jp_d13_close_stops_the_services_of_every_instance() throws Exception {
    Mock mock = mock();
    host(Map.of("baseUrl", mock.url()));
    ComponentRef ref = instance(requires(""));
    mShim.start(ref, cfg());
    mShim.start(ref, cfg());
    mShim.close();
    assertEquals(2, sCloses.size());
  }

  @Test
  void jp_d13_shared_false_asks_the_service_for_its_own_process() throws Exception {
    Mock mock = mock();
    host(Map.of("baseUrl", mock.url()));
    mShim.start(instance(requires(", shared: false")), cfg());
    assertEquals(Map.of("shared", "false"), mServiceConfigs.get(0).settings());
  }

  @Test
  void jp_d13_restart_starts_the_service_again_when_it_no_longer_runs() throws Exception {
    Mock first = mock();
    host(Map.of("baseUrl", first.url()));
    InstanceRef instance = mShim.start(instance(requires("")), cfg());
    mTengri.finder(ServiceApi.class).find("(componentId=svc)")
      .forEach(i -> mTengri.finder(ServiceApi.class).stop(i));
    assertEquals(1, sCloses.size());
    mShim.restart(instance);
    assertEquals(2, mServiceConfigs.size(), "the service started again");
    assertEquals(List.of("GET /health", "GET /health"), first.seen);
  }

  @Test
  void jp_d13_restart_keeps_a_service_that_still_runs() throws Exception {
    Mock mock = mock();
    host(Map.of("baseUrl", mock.url()));
    InstanceRef instance = mShim.start(instance(requires("")), cfg());
    mShim.restart(instance);
    assertEquals(1, mServiceConfigs.size());
    assertTrue(sCloses.isEmpty());
  }

  @Test
  void jp_d13_a_shim_that_was_not_attached_fails_start() throws Exception {
    Mock mock = mock();
    host(Map.of("baseUrl", mock.url()));
    HttpShim loose = new HttpShim();
    loose.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.resolve("http").toString().replace('\\', '/'))));
    ComponentRef ref = instance(requires(""));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> loose.start(ref, cfg()));
    assertTrue(ex.reason().contains("Tengri"), ex.reason());
    loose.close();
  }

  @Test
  void jp_d14_a_requires_class_that_is_missing_or_is_not_a_service_makes_a_failing_candidate() throws Exception {
    host(Map.of("baseUrl", "http://localhost:1"));
    String[][] broken = {{"[{component: svc, javaInterface: no.such.Service}]", "a class that is not found"},
      {"[{component: svc, javaInterface: " + TextToSpeech.class.getName() + "}]", "a contract that is not Service"},
      {"[{component: svc}]", "no javaInterface"}, {"{component: svc}", "requires is not a list"},
      {requires(", shared: maybe"), "shared is not a boolean"}};
    for (String[] b : broken) {
      ComponentRef ref = instance(b[0]);
      assertEquals(1, mShim.discover(null).components().size(), b[1]);
      ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref), b[1]);
      assertTrue(ex.reason().contains("tts.yaml"), ex.reason());
      assertThrows(ComponentFailedException.class, () -> mShim.start(ref, cfg()), b[1]);
    }
    ComponentRef ok = instance(requires(""));
    assertEquals(1, mShim.discover(null).components().size());
    assertEquals(ok.componentId(), mShim.describe(ok).component().componentId());
  }
}
