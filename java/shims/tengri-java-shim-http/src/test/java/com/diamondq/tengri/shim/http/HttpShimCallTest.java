package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.AuthenticationFailedException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The calls of an instance of the HTTP shim, against a mock server of the JDK: the binding turned into requests and
 * responses (EH-D2 to EH-D4, EH-D6), the transport, the errors and the proxy (JP-D3, JP-D4, JP-D8 to JP-D10) and the
 * adapter (JP-D4, JP-D7).
 */
class HttpShimCallTest {

  /** A request as the mock server saw it. */
  private record Seen(String method, String uri, Map<String, String> headers, byte[] body) {

    String text() {
      return new String(body, StandardCharsets.UTF_8);
    }
  }

  /** A mock server that records the requests and answers each with the reply that the test sets. */
  private static final class Mock {

    final HttpServer server;

    final List<Seen> seen = new CopyOnWriteArrayList<>();

    volatile int status = 200;

    volatile byte[] reply = new byte[0];

    volatile Map<String, String> replyHeaders = Map.of();

    volatile long delayMillis;

    Mock() throws IOException {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext("/", ex -> {
        Map<String, String> headers = new LinkedHashMap<>();
        ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), v.get(0)));
        byte[] body = ex.getRequestBody().readAllBytes();
        String uri = ex.getRequestURI().toString();
        if (!uri.equals("/health")) seen.add(new Seen(ex.getRequestMethod(), uri, headers, body));
        if (delayMillis > 0) {
          try {
            Thread.sleep(delayMillis);
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        }
        replyHeaders.forEach((k, v) -> ex.getResponseHeaders().add(k, v));
        byte[] out = uri.equals("/health") ? new byte[0] : reply;
        try {
          ex.sendResponseHeaders(uri.equals("/health") ? 200 : status, out.length == 0 ? -1 : out.length);
          if (out.length > 0) ex.getResponseBody().write(out);
        }
        catch (IOException e) {
          // the client gave up (a timeout test)
        }
        ex.close();
      });
      server.start();
    }

    String url() {
      return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    Mock reply(int pStatus, String text) {
      status = pStatus;
      reply = text.getBytes(StandardCharsets.UTF_8);
      return this;
    }

    Seen last() {
      assertFalse(seen.isEmpty(), "the server saw no request");
      return seen.get(seen.size() - 1);
    }

    void stop() {
      server.stop(0);
    }
  }

  private static final String HEAD = """
    componentId: api
    contractId: com.diamondq.tengri.test.CallApi
    javaInterface: com.diamondq.tengri.shim.http.CallApi
    """;

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private final List<Mock> mMocks = new CopyOnWriteArrayList<>();

  private static final ComponentRef REF = new ComponentRef("api", "com.diamondq.tengri.test.CallApi");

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

  private static String indent(String text, String prefix) {
    StringBuilder sb = new StringBuilder();
    for (String line : text.split("\n"))
      sb.append(prefix).append(line).append('\n');
    return sb.toString();
  }

  /** Writes the component file {@code api.yaml} with the methods of the binding (indented by this helper). */
  private void file(String head, String methods) throws IOException {
    String binding = "binding:\n  health: {request: {verb: GET, path: /health}}\n  methods:\n" + indent(methods, "    ");
    Files.writeString(mTemp.resolve("api.yaml"), head + binding, StandardCharsets.UTF_8);
  }

  private InstanceRef start(Mock m, String... keyValues) throws Exception {
    Map<String, String> settings = new LinkedHashMap<>();
    settings.put(HttpShim.ENTRY_BASE_URL, m.url());
    for (int i = 0; i < keyValues.length; i += 2)
      settings.put(keyValues[i], keyValues[i + 1]);
    return mShim.start(REF, new ComponentConfig(settings));
  }

  /** Writes the file with the methods, starts an instance against the mock and gives the proxy. */
  private CallApi api(Mock m, String methods, String... config) throws Exception {
    file(HEAD, methods);
    return (CallApi) mShim.resolve(start(m, config));
  }

  private static Object json(String text) {
    return Json.parse(text);
  }

  // ---- EH-D2: the example binding end to end ----

  @Test
  void eh_d2_the_example_binding_makes_the_request_and_gives_the_result() throws Exception {
    Files.copy(Path.of("src/test/resources/kokoro-tts.yaml"), mTemp.resolve("kokoro-tts.yaml"));
    Mock m = mock();
    m.status = 200;
    m.reply = new byte[] {1, 2, 3};
    InstanceRef instance = mShim.start(new ComponentRef("kokoro-tts", "com.diamondq.tengri.test.TextToSpeech"), new ComponentConfig(Map.of(
      HttpShim.ENTRY_BASE_URL, m.url(), "token", "s3cret")));
    TextToSpeech tts = (TextToSpeech) mShim.resolve(instance);
    assertArrayEquals(new byte[] {1, 2, 3}, tts.synthesize("hello", "af"));
    Seen seen = m.last();
    assertEquals("POST", seen.method());
    assertEquals("/v1/audio/speech", seen.uri());
    assertEquals("Bearer s3cret", seen.headers().get("authorization"));
    assertEquals("application/json", seen.headers().get("content-type"));
    assertEquals(json("{\"input\":\"hello\",\"voice\":\"af\",\"response_format\":\"wav\"}"), json(seen.text()));
  }

  @Test
  void eh_d2_the_example_binding_maps_a_400_to_the_declared_error() throws Exception {
    Files.copy(Path.of("src/test/resources/kokoro-tts.yaml"), mTemp.resolve("kokoro-tts.yaml"));
    Mock m = mock().reply(400, "no text");
    InstanceRef instance = mShim.start(new ComponentRef("kokoro-tts", "com.diamondq.tengri.test.TextToSpeech"), new ComponentConfig(Map.of(
      HttpShim.ENTRY_BASE_URL, m.url(), "token", "s3cret")));
    TextToSpeech tts = (TextToSpeech) mShim.resolve(instance);
    InvalidTextException ex = assertThrows(InvalidTextException.class, () -> tts.synthesize("", "af"));
    assertEquals("no text", ex.getMessage());
  }

  // ---- EH-D3: the request ----

  @Test
  void eh_d3_the_path_query_and_headers_are_filled_and_percent_encoded() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      plain:
        request:
          verb: GET
          path: /plain/{id}
          query: {f: "{filter}", n: "{count}", r: "{ratio}", b: "{flag}", m: "{mode}"}
          headers: {X-Id: "{id}", Authorization: "Bearer {config.token}"}
        response: {result: {encoding: text}}
      """, "token", "tk");
    assertEquals("done", api.plain("a b/c", "x&y", 7, 1.5, true, CallApi.Mode.SLOW));
    Seen seen = m.last();
    assertEquals("GET", seen.method());
    assertEquals("/plain/a%20b%2Fc?f=x%26y&n=7&r=1.5&b=true&m=SLOW", seen.uri());
    assertEquals("a b/c", seen.headers().get("x-id"));
    assertEquals("Bearer tk", seen.headers().get("authorization"));
  }

  @Test
  void eh_d3_an_absent_optional_parameter_leaves_out_its_query_entry_header_and_form_field() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      plain:
        request:
          verb: GET
          path: /p/{id}
          query: {f: "{filter}", n: "{count}"}
          headers: {X-F: "{filter}", X-N: "{count}"}
        response: {result: {encoding: text}}
      form:
        request:
          verb: POST
          path: /form
          body: {encoding: form, fields: {user: "{user}", note: "{note}"}}
        response: {result: {encoding: text}}
      """);
    api.plain("i", null, 5, 0, false, null);
    assertEquals("/p/i?n=5", m.last().uri());
    assertFalse(m.last().headers().containsKey("x-f"));
    assertEquals("5", m.last().headers().get("x-n"));
    api.form("bob", null);
    assertEquals("user=bob", m.last().text());
  }

  @Test
  void eh_d3_a_form_body_is_urlencoded_with_its_content_type() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      form:
        request:
          verb: POST
          path: /form
          body: {encoding: form, fields: {user: "{user}", note: "{note}", fixed: a b}}
        response: {result: {encoding: text}}
      """);
    api.form("a b", "x&y");
    assertEquals("user=a%20b&note=x%26y&fixed=a%20b", m.last().text());
    assertEquals("application/x-www-form-urlencoded", m.last().headers().get("content-type"));
  }

  @Test
  void eh_d3_a_json_field_that_is_one_placeholder_keeps_the_type_of_its_parameter() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      jsonTyped:
        request:
          verb: PUT
          path: /typed
          body:
            encoding: json
            fields:
              count: "{count}"
              ratio: "{ratio}"
              flag: "{flag}"
              tags: "{tags}"
              sizes: "{sizes}"
              info: "{info}"
              mode: "{mode}"
              label: "n={count}"
              note: "{note}"
              absent: "{absent}"
              fixed: 5
              nested: {a: "{note}", b: [1, "{mode}"]}
        response: {result: {encoding: text}}
      """);
    CallApi.Info info = new CallApi.Info("i", 1, 2.0, true, CallApi.Mode.FAST, List.of("t"), Map.of());
    api.jsonTyped(3, 0.5, true, List.of("a", "b"), Map.of("k", 2L), info, CallApi.Mode.FAST, "hello", null);
    Seen seen = m.last();
    assertEquals("PUT", seen.method());
    assertEquals(json("""
      {"count":3,"ratio":0.5,"flag":true,"tags":["a","b"],"sizes":{"k":2},
       "info":{"id":"i","count":1,"ratio":2.0,"ok":true,"mode":"FAST","tags":["t"],"sizes":{}},
       "mode":"FAST","label":"n=3","note":"hello","fixed":5,"nested":{"a":"hello","b":[1,"FAST"]}}
      """), json(seen.text()));
    assertEquals("application/json", seen.headers().get("content-type"));
  }

  @Test
  void eh_d3_a_json_param_is_the_whole_body() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      jsonParam:
        request:
          verb: POST
          path: /whole
          body: {encoding: json, param: info}
        response: {result: {encoding: text}}
      """);
    api.jsonParam(new CallApi.Info("i", 1, 2.5, false, null, null, null));
    assertEquals(json("{\"id\":\"i\",\"count\":1,\"ratio\":2.5,\"ok\":false,\"mode\":null,\"tags\":null,\"sizes\":null}"),
      json(m.last().text()));
  }

  @Test
  void eh_d3_a_bytes_body_is_sent_as_it_is_and_the_headers_may_set_the_content_type() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      uploadBytes:
        request:
          verb: POST
          path: /raw
          body: {encoding: bytes, param: data}
        response: {result: {encoding: text}}
      """);
    api.uploadBytes(new byte[] {0, 1, (byte) 255});
    assertArrayEquals(new byte[] {0, 1, (byte) 255}, m.last().body());
    assertEquals("application/octet-stream", m.last().headers().get("content-type"));
    api = api(m, """
      uploadBytes:
        request:
          verb: POST
          path: /raw
          headers: {Content-Type: image/png}
          body: {encoding: bytes, param: data}
        response: {result: {encoding: text}}
      """);
    api.uploadBytes(new byte[] {7});
    assertEquals("image/png", m.last().headers().get("content-type"));
  }

  @Test
  void eh_d3_a_binding_that_names_no_parameter_or_config_entry_is_refused() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      plain:
        request: {verb: GET, path: "/p/{nothing}"}
      """);
    TengriException ex = assertThrows(TengriException.class, () -> api.plain("i", null, 0, 0, false, null));
    assertTrue(ex.getMessage().contains("nothing"), ex.getMessage());
    assertTrue(m.seen.isEmpty());
  }

  // ---- EH-D6: the parts of a multipart body ----

  @Test
  void eh_d6_a_multipart_body_has_a_text_part_and_a_file_part_for_bytes_and_for_a_file_reference() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      multi:
        request:
          verb: POST
          path: /multi
          body:
            encoding: multipart
            parts: [{name: title, param: title}, {name: data, param: data}, {name: file, param: file}]
        response: {result: {encoding: text}}
      """);
    Path file = mTemp.resolve("in.bin");
    Files.write(file, new byte[] {9, 8});
    api.multi("T", new byte[] {1, 2}, file);
    Seen seen = m.last();
    String contentType = seen.headers().get("content-type");
    assertTrue(contentType.startsWith("multipart/form-data; boundary="), contentType);
    String boundary = contentType.substring(contentType.indexOf('=') + 1);
    String body = new String(seen.body(), StandardCharsets.ISO_8859_1);
    String expected = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\nT\r\n--" + boundary
      + "\r\nContent-Disposition: form-data; name=\"data\"; filename=\"data\"\r\nContent-Type: application/octet-stream"
      + "\r\n\r\n\u0001\u0002\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"file\""
      + "\r\nContent-Type: application/octet-stream\r\n\r\n\t\b\r\n--" + boundary + "--\r\n";
    assertEquals(expected, body);
  }

  @Test
  void eh_d6_a_part_with_an_absent_parameter_is_left_out() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      multi:
        request:
          verb: POST
          path: /multi
          body: {encoding: multipart, parts: [{name: title, param: title}, {name: data, param: data}]}
        response: {result: {encoding: text}}
      """);
    api.multi(null, new byte[] {1}, null);
    String body = new String(m.last().body(), StandardCharsets.ISO_8859_1);
    assertFalse(body.contains("name=\"title\""));
    assertTrue(body.contains("name=\"data\"; filename=\"data\""));
  }

  // ---- EH-D4: the response ----

  @Test
  void eh_d4_ok_lists_the_statuses_that_succeed_and_defaults_to_200() throws Exception {
    Mock m = mock().reply(201, "made");
    CallApi api = api(m, """
      text:
        request: {verb: POST, path: /t}
        response: {ok: [200, 201], result: {encoding: text}}
      plain:
        request: {verb: GET, path: "/p/{id}"}
        response: {result: {encoding: text}}
      """);
    assertEquals("made", api.text());
    HttpFailureException ex = assertThrows(HttpFailureException.class, () -> api.plain("i", null, 0, 0, false, null));
    assertEquals(201, ex.status());
  }

  @Test
  void eh_d4_a_json_result_is_read_from_a_dotted_path() throws Exception {
    Mock m = mock().reply(200, """
      {"data":{"item":{"id":"z","count":4,"ratio":0.25,"ok":true,"mode":"SLOW","tags":["a"],"sizes":{"x":9}}}}
      """);
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {result: {encoding: json, path: data.item}}
      """);
    assertEquals(new CallApi.Info("z", 4, 0.25, true, CallApi.Mode.SLOW, List.of("a"), Map.of("x", 9L)), api.info("z"));
  }

  @Test
  void eh_d4_a_status_in_errors_is_the_declared_error_with_the_body_as_its_cause() throws Exception {
    Mock m = mock().reply(404, "{\"id\":\"q\",\"code\":7,\"retry\":true}");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {result: {encoding: json}, errors: {404: NotFound}}
      """);
    NotFoundException ex = assertThrows(NotFoundException.class, () -> api.info("q"));
    assertEquals("{\"id\":\"q\",\"code\":7,\"retry\":true}", ex.getMessage());
    assertEquals("q", ex.id());
    assertEquals(7, ex.code());
    assertTrue(ex.retry());
    HttpFailureException cause = assertInstanceOf(HttpFailureException.class, ex.getCause());
    assertEquals(404, cause.status());
    assertEquals("{\"id\":\"q\",\"code\":7,\"retry\":true}", cause.getMessage());
    assertEquals(cause.getMessage(), cause.body());
  }

  @Test
  void eh_d4_the_result_encodings_text_bytes_and_none() throws Exception {
    Mock m = mock().reply(200, "héllo");
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      raw:
        request: {verb: GET, path: /r}
        response: {result: {encoding: bytes}}
      ping:
        request: {verb: POST, path: /ping}
        response: {result: {encoding: none}}
      """);
    assertEquals("héllo", api.text());
    assertArrayEquals("héllo".getBytes(StandardCharsets.UTF_8), api.raw());
    api.ping();
    assertEquals("/ping", m.last().uri());
  }

  // ---- EH-D4 and JP-D9: the result of a call ----

  @Test
  void jp_d9_a_record_is_made_from_the_fields_by_name_and_a_missing_field_is_null_or_zero() throws Exception {
    Mock m = mock().reply(200, "[{\"id\":\"a\"},{\"id\":\"b\",\"count\":2,\"extra\":1}]");
    CallApi api = api(m, """
      list:
        request: {verb: GET, path: /l}
        response: {result: {encoding: json}}
      """);
    assertEquals(List.of(new CallApi.Info("a", 0, 0.0, false, null, null, null), new CallApi.Info("b", 2, 0.0, false,
      null, null, null)), api.list());
  }

  @Test
  void jp_d9_a_map_an_enum_and_a_number_are_made_from_the_matching_json() throws Exception {
    Mock m = mock();
    CallApi api = api(m, """
      counts:
        request: {verb: GET, path: /c}
        response: {result: {encoding: json}}
      mode:
        request: {verb: GET, path: /m}
        response: {result: {encoding: json}}
      number:
        request: {verb: GET, path: /n}
        response: {result: {encoding: json}}
      """);
    m.reply(200, "{\"a\":1,\"b\":2}");
    assertEquals(Map.of("a", 1L, "b", 2L), api.counts());
    m.reply(200, "\"SLOW\"");
    assertEquals(CallApi.Mode.SLOW, api.mode());
    m.reply(200, "42");
    assertEquals(42L, api.number());
  }

  @Test
  void jp_d9_a_body_that_does_not_fit_the_type_is_an_http_failure() throws Exception {
    Mock m = mock().reply(200, "[1]");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {result: {encoding: json}}
      mode:
        request: {verb: GET, path: /m}
        response: {result: {encoding: json}}
      """);
    HttpFailureException ex = assertThrows(HttpFailureException.class, () -> api.info("i"));
    assertEquals(200, ex.status());
    assertEquals("[1]", ex.body());
    m.reply(200, "not json");
    assertThrows(HttpFailureException.class, () -> api.mode());
    m.reply(200, "\"NOPE\"");
    assertThrows(HttpFailureException.class, () -> api.mode());
  }

  @Test
  void jp_d9_the_headers_of_a_json_result_are_fields_of_the_record() throws Exception {
    Mock m = mock().reply(200, "{\"ratio\":0.5}");
    m.replyHeaders = Map.of("X-Id", "abc", "X-Count", "12");
    CallApi api = api(m, """
      withHeaders:
        request: {verb: GET, path: /h}
        response: {result: {encoding: json, headers: {id: X-Id, count: X-Count}}}
      """);
    assertEquals(new CallApi.Info("abc", 12, 0.5, false, null, null, null), api.withHeaders());
  }

  @Test
  void jp_d9_a_none_result_is_null_and_cannot_fill_a_primitive() throws Exception {
    Mock m = mock().reply(200, "ignored");
    CallApi api = api(m, """
      none:
        request: {verb: GET, path: /n}
      ping:
        request: {verb: GET, path: /p}
      """);
    api.ping();
    assertThrows(TengriException.class, () -> api.none());
  }

  // ---- JP-D3: the errors of the shim and the transport ----

  @Test
  void jp_d3_a_401_or_403_that_the_binding_does_not_map_is_an_authentication_failure() throws Exception {
    Mock m = mock().reply(401, "no");
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      """);
    AuthenticationFailedException ex = assertThrows(AuthenticationFailedException.class, () -> api.text());
    assertEquals("api", ex.componentId());
    m.reply(403, "no");
    assertThrows(AuthenticationFailedException.class, () -> api.text());
  }

  @Test
  void jp_d3_a_401_that_the_binding_maps_is_the_declared_error() throws Exception {
    Mock m = mock().reply(401, "{}");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {errors: {401: NotFound}}
      """);
    assertThrows(NotFoundException.class, () -> api.info("i"));
  }

  @Test
  void jp_d3_an_unmapped_status_is_an_http_failure_with_the_status_and_the_body() throws Exception {
    Mock m = mock().reply(500, "boom");
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      """);
    HttpFailureException ex = assertThrows(HttpFailureException.class, () -> api.text());
    assertEquals(500, ex.status());
    assertEquals("boom", ex.body());
    assertInstanceOf(TengriException.class, ex);
  }

  @Test
  void jp_d3_a_refused_connection_is_http_shim_unavailable() throws Exception {
    Mock m = mock();
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      """);
    m.stop();
    HttpShimUnavailableException ex = assertThrows(HttpShimUnavailableException.class, () -> api.text());
    assertInstanceOf(TengriException.class, ex);
  }

  @Test
  void jp_d3_a_request_that_times_out_is_http_shim_unavailable() throws Exception {
    Mock m = mock().reply(200, "late");
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      """, HttpShim.ENTRY_TIMEOUT_SECONDS, "1");
    m.delayMillis = 3000;
    assertThrows(HttpShimUnavailableException.class, () -> api.text());
  }

  @Test
  void jp_d3_a_file_reference_is_read_and_sent_as_bytes() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      uploadFile:
        request:
          verb: POST
          path: /up
          body: {encoding: bytes, param: file}
        response: {result: {encoding: text}}
      """);
    Path file = mTemp.resolve("audio.bin");
    Files.write(file, new byte[] {5, 6, 7});
    api.uploadFile(file);
    assertArrayEquals(new byte[] {5, 6, 7}, m.last().body());
  }

  @Test
  void jp_d3_a_file_reference_that_cannot_be_read_is_an_invalid_call() throws Exception {
    Mock m = mock().reply(200, "done");
    CallApi api = api(m, """
      uploadFile:
        request:
          verb: POST
          path: /up
          body: {encoding: bytes, param: file}
        response: {result: {encoding: text}}
      """);
    assertThrows(TengriInvalidCallException.class, () -> api.uploadFile(mTemp.resolve("missing.bin")));
    assertTrue(m.seen.isEmpty());
  }

  @Test
  void jp_d3_a_call_after_stop_is_http_shim_unavailable() throws Exception {
    Mock m = mock().reply(200, "done");
    file(HEAD, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      """);
    InstanceRef instance = start(m);
    CallApi api = (CallApi) mShim.resolve(instance);
    assertEquals("done", api.text());
    mShim.stop(instance);
    assertThrows(HttpShimUnavailableException.class, () -> api.text());
  }

  @Test
  void jp_d3_the_trust_store_lets_the_client_trust_an_https_server() throws Exception {
    CallApiSupport.Tls tls = CallApiSupport.tls(mTemp);
    try {
      file(HEAD, """
        text:
          request: {verb: GET, path: /t}
          response: {result: {encoding: text}}
        """);
      ComponentRef ref = REF;
      assertThrows(ComponentFailedException.class, () -> mShim.start(ref, new ComponentConfig(Map.of(
        HttpShim.ENTRY_BASE_URL, tls.url()))));
      InstanceRef instance = mShim.start(ref, new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, tls.url(),
        HttpShim.ENTRY_TRUST_STORE, tls.trustStore().toString())));
      CallApi api = (CallApi) mShim.resolve(instance);
      assertEquals("secure", api.text());
    }
    finally {
      tls.stop();
    }
  }

  // ---- JP-D4: the proxy and the adapter ----

  @Test
  void jp_d4_resolve_gives_one_proxy_of_the_contract_for_an_instance_and_another_for_a_second() throws Exception {
    Mock m = mock();
    file(HEAD, """
      text:
        request: {verb: GET, path: /t}
      """);
    InstanceRef one = start(m);
    InstanceRef two = start(m);
    Object a = mShim.resolve(one);
    assertTrue(Proxy.isProxyClass(a.getClass()));
    assertInstanceOf(CallApi.class, a);
    assertSame(a, mShim.resolve(one));
    assertNotSame(a, mShim.resolve(two));
    assertNotEquals(a, mShim.resolve(two));
    assertEquals(a, a);
    assertEquals(System.identityHashCode(a), a.hashCode());
    assertTrue(a.toString().contains("api"), a.toString());
  }

  @Test
  void jp_d4_a_method_that_the_binding_does_not_have_raises_a_tengri_exception() throws Exception {
    Mock m = mock();
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
      """);
    TengriException ex = assertThrows(TengriException.class, () -> api.missingFromBinding());
    assertTrue(ex.getMessage().contains("missingFromBinding"), ex.getMessage());
  }

  @Test
  void jp_d4_reconfigure_makes_the_proxy_use_the_new_config() throws Exception {
    Mock one = mock().reply(200, "one");
    Mock two = mock().reply(200, "two");
    file(HEAD, """
      text:
        request: {verb: GET, path: /t}
        response: {result: {encoding: text}}
      """);
    InstanceRef instance = start(one);
    CallApi api = (CallApi) mShim.resolve(instance);
    assertEquals("one", api.text());
    mShim.reconfigure(instance, new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, two.url())));
    assertEquals("two", api.text());
    assertSame(api, mShim.resolve(instance));
  }

  @Test
  void jp_d4_a_component_with_an_adapter_gets_the_adapter_in_place_of_the_proxy() throws Exception {
    Mock m = mock();
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\nadapter: "
      + DirectAdapter.class.getName() + "\nbinding: {}\n", StandardCharsets.UTF_8);
    InstanceRef instance = start(m, "extra", "ignored");
    Object object = mShim.resolve(instance);
    DirectAdapter adapter = assertInstanceOf(DirectAdapter.class, object);
    assertFalse(Proxy.isProxyClass(object.getClass()));
    assertEquals("adapter", adapter.plain("i", null, 0, 0, false, null));
    assertSame(object, mShim.resolve(instance));
  }

  // ---- JP-D7: the Java interface and the adapter of the file ----

  @Test
  void jp_d7_the_adapter_gets_the_effective_config_with_the_defaults_and_the_secrets() throws Exception {
    Mock m = mock();
    Files.writeString(mTemp.resolve("api.yaml"), """
      componentId: api
      contractId: com.diamondq.tengri.test.CallApi
      adapter: %s
      defaults: {tenant: t1}
      binding:
        methods:
          x:
            request: {verb: GET, path: "/x/{config.tenant}", headers: {Authorization: "Bearer {config.token}"}}
      """.formatted(DirectAdapter.class.getName()), StandardCharsets.UTF_8);
    InstanceRef instance = start(m, "token", "sekret");
    DirectAdapter adapter = (DirectAdapter) mShim.resolve(instance);
    Map<String, String> settings = adapter.config().settings();
    assertEquals(m.url(), settings.get(HttpShim.ENTRY_BASE_URL));
    assertEquals("sekret", settings.get("token"));
    assertEquals("t1", settings.get("tenant"));
    assertEquals("30", settings.get(HttpShim.ENTRY_TIMEOUT_SECONDS));
  }

  @Test
  void jp_d7_an_adapter_with_a_java_contract_must_implement_it() throws Exception {
    Mock m = mock();
    Files.writeString(mTemp.resolve("api.yaml"), HEAD + "adapter: " + DirectAdapter.class.getName()
      + "\nbinding: {}\n", StandardCharsets.UTF_8);
    assertInstanceOf(DirectAdapter.class, mShim.resolve(start(m)));
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\njavaInterface: "
      + CallApi.class.getName() + "\nadapter: java.util.ArrayList\nbinding: {}\n", StandardCharsets.UTF_8);
    TengriException ex = assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
    assertTrue(ex.getMessage().contains("does not implement"), ex.getMessage());
  }

  @Test
  void jp_d7_an_adapter_with_no_java_contract_must_implement_an_contract_with_the_contract_id() throws Exception {
    Mock m = mock();
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\nadapter: java.util.ArrayList\n"
      + "binding: {}\n", StandardCharsets.UTF_8);
    assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.Other\nadapter: " + DirectAdapter.class
      .getName() + "\nbinding: {}\n", StandardCharsets.UTF_8);
    assertThrows(TengriException.class, () -> mShim.resolve(mShim.start(new ComponentRef("api", "com.diamondq.tengri.test.Other"),
      new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, m.url())))));
  }

  @Test
  void jp_d7_an_adapter_that_cannot_be_made_raises_a_tengri_exception() throws Exception {
    Mock m = mock();
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\nadapter: "
      + NoConfigAdapter.class.getName() + "\nbinding: {}\n", StandardCharsets.UTF_8);
    TengriException ex = assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
    assertTrue(ex.getMessage().contains("ComponentConfig"), ex.getMessage());
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\nadapter: no.such.Adapter\n"
      + "binding: {}\n", StandardCharsets.UTF_8);
    assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
  }

  @Test
  void jp_d7_a_file_with_neither_key_has_no_java_object() throws Exception {
    Mock m = mock();
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\nbinding: {}\n",
      StandardCharsets.UTF_8);
    TengriException ex = assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
    assertTrue(ex.getMessage().contains("javaInterface"), ex.getMessage());
  }

  @Test
  void jp_d7_a_java_contract_must_exist_be_an_contract_and_carry_the_contract_id() throws Exception {
    Mock m = mock();
    String tail = "\nbinding: {}\n";
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\njavaInterface: no.such.Api"
      + tail, StandardCharsets.UTF_8);
    assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\njavaInterface: java.lang.String"
      + tail, StandardCharsets.UTF_8);
    assertThrows(TengriException.class, () -> mShim.resolve(start(m)));
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.Different\njavaInterface: "
      + CallApi.class.getName() + tail, StandardCharsets.UTF_8);
    TengriException ex = assertThrows(TengriException.class, () -> mShim.resolve(mShim.start(new ComponentRef("api",
      "com.diamondq.tengri.test.Different"), new ComponentConfig(Map.of(HttpShim.ENTRY_BASE_URL, m.url())))));
    assertTrue(ex.getMessage().contains("com.diamondq.tengri.test.Different"), ex.getMessage());
  }

  @Test
  void jp_d19_a_key_that_is_not_text_makes_the_file_a_failing_candidate() throws Exception {
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: com.diamondq.tengri.test.CallApi\nadapter: [a]\nbinding: {}\n",
      StandardCharsets.UTF_8);
    assertEquals(1, mShim.discover(null).components().size());
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("api", "com.diamondq.tengri.test.CallApi")));
    assertTrue(ex.reason().contains("api.yaml") && ex.reason().contains("adapter"), ex.reason());
  }

  // ---- JP-D8: the parameters of a call ----

  @Test
  void jp_d8_a_list_in_a_text_is_an_invalid_call() throws Exception {
    Mock m = mock();
    CallApi api = api(m, """
      listInText:
        request: {verb: GET, path: /l, query: {i: "{items}"}}
      """);
    assertThrows(TengriInvalidCallException.class, () -> api.listInText(List.of("a")));
    assertTrue(m.seen.isEmpty());
  }

  @Test
  void jp_d8_a_parameter_with_no_name_is_an_invalid_call() throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    Path src = mTemp.resolve("src");
    Path out = mTemp.resolve("out");
    Files.createDirectories(src);
    Files.createDirectories(out);
    Files.writeString(src.resolve("NoNames.java"), "public interface NoNames { String m(String a); }");
    assertEquals(0, compiler.run(null, null, null, "-d", out.toString(), src.resolve("NoNames.java").toString()));
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> iface = loader.loadClass("NoNames");
      Map<String, Object> binding = Map.of("methods", Map.of("m", Map.of("request", Map.of("verb", "GET", "path",
        "/x"))));
      Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {iface}, new HttpProxy("p", iface, binding, () -> {
        throw new IllegalStateException("no call must be made");
      }));
      var method = iface.getMethod("m", String.class);
      var ex = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> method.invoke(proxy, "x"));
      assertInstanceOf(TengriInvalidCallException.class, ex.getCause());
      assertTrue(ex.getCause().getMessage().contains("-parameters"), ex.getCause().getMessage());
    }
  }

  // ---- JP-D10: the declared errors and the errors of the shim ----

  @Test
  void jp_d10_a_declared_error_gets_null_or_zero_fields_when_the_body_is_not_json() throws Exception {
    Mock m = mock().reply(404, "gone");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {errors: {404: NotFound}}
      """);
    NotFoundException ex = assertThrows(NotFoundException.class, () -> api.info("i"));
    assertNull(ex.id());
    assertEquals(0, ex.code());
    assertFalse(ex.retry());
    assertEquals("gone", ex.getCause().getMessage());
  }

  // ---- EH-D7, JP-D16: the message, the cause and the family of a declared error ----

  private static final String CLIP_BINDING = """
    clip:
      request: {verb: GET, path: "/c/{id}"}
      response: {errors: {422: {error: ClipSilent, message: detail}}}
    """;

  @Test
  void eh_d7_a_message_path_gives_the_text_at_the_path() throws Exception {
    Mock m = mock().reply(422, "{\"clipId\": \"x\", \"detail\": \"The clip is silent\"}");
    CallApi api = api(m, CLIP_BINDING);
    ClipSilentException ex = assertThrows(ClipSilentException.class, () -> api.clip("x"));
    assertEquals("The clip is silent", ex.getMessage());
    assertEquals("x", ex.clipId());
    HttpFailureException cause = assertInstanceOf(HttpFailureException.class, ex.getCause());
    assertEquals(422, cause.status());
    assertEquals("{\"clipId\": \"x\", \"detail\": \"The clip is silent\"}", cause.body());
  }

  @Test
  void eh_d7_a_nested_message_path_is_dotted() throws Exception {
    Mock m = mock().reply(422, "{\"clipId\": \"x\", \"err\": {\"text\": \"deep\"}}");
    CallApi api = api(m, """
      clip:
        request: {verb: GET, path: "/c/{id}"}
        response: {errors: {422: {error: ClipSilent, message: err.text}}}
      """);
    assertEquals("deep", assertThrows(ClipSilentException.class, () -> api.clip("x")).getMessage());
  }

  @Test
  void eh_d7_a_missing_path_gives_the_declared_message() throws Exception {
    Mock m = mock().reply(422, "{\"clipId\": \"x\"}");
    CallApi api = api(m, CLIP_BINDING);
    ClipSilentException ex = assertThrows(ClipSilentException.class, () -> api.clip("x"));
    assertEquals(ClipSilentException.MESSAGE, ex.getMessage());
    assertEquals("x", ex.clipId());
  }

  @Test
  void eh_d7_a_path_that_leads_to_a_non_text_value_gives_the_declared_message() throws Exception {
    Mock m = mock().reply(422, "{\"clipId\": \"x\", \"detail\": {\"a\": 1}}");
    CallApi api = api(m, CLIP_BINDING);
    assertEquals(ClipSilentException.MESSAGE, assertThrows(ClipSilentException.class, () -> api.clip("x"))
      .getMessage());
  }

  @Test
  void eh_d7_a_body_that_is_not_json_with_a_path_gives_the_declared_message() throws Exception {
    Mock m = mock().reply(422, "plain words");
    CallApi api = api(m, CLIP_BINDING);
    ClipSilentException ex = assertThrows(ClipSilentException.class, () -> api.clip("x"));
    assertEquals(ClipSilentException.MESSAGE, ex.getMessage());
    assertNull(ex.clipId());
    assertEquals("plain words", assertInstanceOf(HttpFailureException.class, ex.getCause()).body());
  }

  @Test
  void eh_d7_a_bare_name_gives_the_body_as_the_message() throws Exception {
    Mock m = mock().reply(422, "plain words");
    CallApi api = api(m, """
      clip:
        request: {verb: GET, path: "/c/{id}"}
        response: {errors: {422: ClipSilent}}
      """);
    assertEquals("plain words", assertThrows(ClipSilentException.class, () -> api.clip("x")).getMessage());
  }

  @Test
  void jp_d16_a_subclass_of_a_listed_error_is_accepted() throws Exception {
    Mock m = mock().reply(410, "{\"id\":\"q\",\"code\":3,\"retry\":false}");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {errors: {410: Gone}}
      """);
    GoneException ex = assertThrows(GoneException.class, () -> api.info("q"));
    assertEquals("q", ex.id());
    assertEquals(3, ex.code());
    assertEquals("{\"id\":\"q\",\"code\":3,\"retry\":false}", ex.getMessage());
    assertInstanceOf(HttpFailureException.class, ex.getCause());
  }

  @Test
  void jp_d16_an_error_without_the_constructor_with_a_cause_is_an_http_failure() throws Exception {
    Mock m = mock().reply(404, "gone");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {errors: {404: OldStyle}}
      """);
    // a class whose public constructors do not end in a Throwable cannot be made
    HttpFailureException ex = assertThrows(HttpFailureException.class, () -> api.info("i"));
    assertEquals(404, ex.status());
  }

  @Test
  void jp_d16_an_entry_without_an_error_name_is_a_malformed_binding() throws Exception {
    Mock m = mock().reply(404, "gone");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {errors: {404: {message: detail}}}
      """);
    assertThrows(TengriException.class, () -> api.info("i"));
  }

  @Test
  void jp_d10_an_error_class_that_cannot_be_made_is_an_http_failure() throws Exception {
    Mock m = mock().reply(404, "gone");
    CallApi api = api(m, """
      info:
        request: {verb: GET, path: "/i/{id}"}
        response: {errors: {404: Missing}}
      text:
        request: {verb: GET, path: /t}
        response: {errors: {404: TengriError}}
      """);
    HttpFailureException ex = assertThrows(HttpFailureException.class, () -> api.info("i"));
    assertEquals(404, ex.status());
    assertEquals("gone", ex.body());
    assertThrows(HttpFailureException.class, () -> api.text());
  }

  @Test
  void jp_d10_a_checked_error_that_the_method_does_not_declare_is_an_http_failure() throws Exception {
    Mock m = mock().reply(404, "gone");
    CallApi api = api(m, """
      text:
        request: {verb: GET, path: /t}
        response: {errors: {404: NotFound}}
      """);
    HttpFailureException ex = assertThrows(HttpFailureException.class, () -> api.text());
    assertEquals(404, ex.status());
  }

  @Test
  void jp_d10_the_errors_of_the_shim_are_unchecked_tengri_exceptions() {
    assertTrue(TengriException.class.isAssignableFrom(HttpShimUnavailableException.class));
    assertTrue(TengriException.class.isAssignableFrom(HttpFailureException.class));
    assertTrue(RuntimeException.class.isAssignableFrom(TengriException.class));
    assertEquals(500, new HttpFailureException("m", 500, "b").status());
    assertEquals("b", new HttpFailureException("m", 500, "b").body());
  }
}
