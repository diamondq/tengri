package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The marshalling of the HTTP shim by the declared Java type (JP-D15): an {@code Optional}, a map keyed by an enum, an
 * {@code any} envelope and the schema name of an overloaded method. A host generated with {@code optional} and a host
 * generated without it talk to the same mock server, which stands for a component in either mode.
 */
class HttpShimValuesTest {

  private static final String METHODS = """
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        item: {request: {verb: GET, path: "/item/{id}"}, response: {result: {encoding: json}}}
        maybe: {request: {verb: GET, path: "/maybe/{id}"}, response: {result: {encoding: json}}}
        maybeText: {request: {verb: GET, path: /text}, response: {result: {encoding: text}}}
        maybeNone: {request: {verb: GET, path: /none}}
        byKind: {request: {verb: GET, path: /kinds}, response: {result: {encoding: json}}}
        sendKinds:
          request: {verb: POST, path: /kinds, body: {encoding: json, param: kinds}}
          response: {result: {encoding: text}}
        sendItem:
          request: {verb: POST, path: /item, body: {encoding: json, param: item}}
          response: {result: {encoding: text}}
        anyValue: {request: {verb: GET, path: /any}, response: {result: {encoding: json}}}
        anyList: {request: {verb: GET, path: /anylist}, response: {result: {encoding: json}}}
        box: {request: {verb: GET, path: /box}, response: {result: {encoding: json}}}
        sendAny:
          request: {verb: POST, path: /any, body: {encoding: json, param: value}}
          response: {result: {encoding: text}}
        sendAnyList:
          request: {verb: POST, path: /anylist, body: {encoding: json, param: values}}
          response: {result: {encoding: text}}
        sendBox:
          request: {verb: POST, path: /box, body: {encoding: json, param: box}}
          response: {result: {encoding: text}}
        renderText:
          request: {verb: POST, path: /render/text, body: {encoding: json, fields: {text: "{text}"}}}
          response: {result: {encoding: text}}
        renderCount:
          request: {verb: POST, path: /render/count, body: {encoding: json, fields: {count: "{count}"}}}
          response: {result: {encoding: text}}
    """;

  /** A request as the mock server saw it. */
  private record Seen(String method, String uri, String body) {
  }

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private HttpServer mServer;

  private final List<Seen> mSeen = new CopyOnWriteArrayList<>();

  private volatile String mReply = "";

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
    mServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    mServer.createContext("/", ex -> {
      byte[] body = ex.getRequestBody().readAllBytes();
      String uri = ex.getRequestURI().toString();
      byte[] out = uri.equals("/health") ? new byte[0] : mReply.getBytes(StandardCharsets.UTF_8);
      if (!uri.equals("/health")) mSeen.add(new Seen(ex.getRequestMethod(), uri, new String(body,
        StandardCharsets.UTF_8)));
      ex.sendResponseHeaders(200, out.length == 0 ? -1 : out.length);
      if (out.length > 0) ex.getResponseBody().write(out);
      ex.close();
    });
    mServer.start();
    write("opt", OptionalApi.class);
    write("nul", NullableApi.class);
  }

  @AfterEach
  void tearDown() {
    mServer.stop(0);
    mShim.close();
  }

  private void write(String id, Class<?> iface)
    throws IOException {
    Files.writeString(mTemp.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.ModeApi\njavaInterface: " + iface
      .getName() + "\n" + METHODS, StandardCharsets.UTF_8);
  }

  private Object proxy(String id)
    throws Exception {
    String url = "http://" + mServer.getAddress().getHostString() + ":" + mServer.getAddress().getPort();
    return mShim.resolve(mShim.start(new ComponentRef(id, "com.diamondq.tengri.test.ModeApi"), new ComponentConfig(Map.of(
      HttpShim.ENTRY_BASE_URL, url))));
  }

  private OptionalApi opt()
    throws Exception {
    return (OptionalApi) proxy("opt");
  }

  private NullableApi nul()
    throws Exception {
    return (NullableApi) proxy("nul");
  }

  private Seen last() {
    assertTrue(!mSeen.isEmpty(), "the server saw no request");
    return mSeen.get(mSeen.size() - 1);
  }

  private Object lastJson() {
    return Json.parse(last().body());
  }

  // ---- point 1: Optional ----

  @Test
  void jp_d15_an_absent_component_is_an_empty_optional_in_one_host_and_null_in_the_other() throws Exception {
    mReply = "{\"id\":\"a\"}";
    OptionalApi.Item o = opt().item("a");
    NullableApi.Item n = nul().item("a");
    assertEquals("a", o.id());
    assertEquals(Optional.empty(), o.note());
    assertEquals(Optional.empty(), o.count());
    assertEquals("a", n.id());
    assertEquals(null, n.note());
    assertEquals(null, n.count());
    mReply = "{\"id\":\"a\",\"note\":null,\"count\":null}";
    assertEquals(Optional.empty(), opt().item("a").note());
    assertEquals(null, nul().item("a").note());
  }

  @Test
  void jp_d15_a_present_component_is_the_same_value_in_both_hosts() throws Exception {
    mReply = "{\"id\":\"a\",\"note\":\"n\",\"count\":3}";
    OptionalApi.Item o = opt().item("a");
    NullableApi.Item n = nul().item("a");
    assertEquals(Optional.of("n"), o.note());
    assertEquals(Optional.of(3L), o.count());
    assertEquals("n", n.note());
    assertEquals(3L, n.count());
  }

  @Test
  void jp_d15_an_empty_optional_component_is_left_out_and_a_null_one_reads_the_same_for_the_component() throws Exception {
    mReply = "ok";
    opt().sendItem(new OptionalApi.Item("a", Optional.empty(), Optional.of(2L)));
    assertEquals(Map.of("id", "a", "count", 2L), lastJson());
    opt().sendItem(new OptionalApi.Item("a", Optional.of("x"), Optional.empty()));
    assertEquals(Map.of("id", "a", "note", "x"), lastJson());
    // the host without optional writes a null, which a component reads as absent (JP-D15 point 1)
    nul().sendItem(new NullableApi.Item("a", null, 2L));
    Map<?, ?> written = (Map<?, ?>) lastJson();
    assertEquals("a", written.get("id"));
    assertEquals(2L, written.get("count"));
    assertEquals(null, written.get("note"));
  }

  @Test
  void jp_d15_an_optional_result_is_empty_for_null_and_for_no_result_and_holds_the_value_otherwise() throws Exception {
    mReply = "null";
    assertEquals(Optional.empty(), opt().maybe("a"));
    assertEquals(null, nul().maybe("a"));
    mReply = "{\"id\":\"a\"}";
    assertEquals("a", opt().maybe("a").orElseThrow().id());
    assertEquals("a", nul().maybe("a").id());
    mReply = "hi";
    assertEquals(Optional.of("hi"), opt().maybeText());
    assertEquals("hi", nul().maybeText());
    assertEquals(Optional.empty(), opt().maybeNone());
    assertEquals(null, nul().maybeNone());
  }

  // ---- point 2: an enum as the key of a map ----

  @Test
  void jp_d15_a_map_keyed_by_an_enum_is_an_object_of_the_names_in_both_hosts() throws Exception {
    mReply = "{\"RED\":1,\"BLUE\":2}";
    assertEquals(Map.of(OptionalApi.Kind.RED, 1L, OptionalApi.Kind.BLUE, 2L), opt().byKind());
    assertEquals(Map.of(NullableApi.Kind.RED, 1L, NullableApi.Kind.BLUE, 2L), nul().byKind());
    mReply = "ok";
    opt().sendKinds(Map.of(OptionalApi.Kind.RED, 1L));
    assertEquals(Map.of("RED", 1L), lastJson());
    nul().sendKinds(Map.of(NullableApi.Kind.BLUE, 5L));
    assertEquals(Map.of("BLUE", 5L), lastJson());
  }

  @Test
  void jp_d15_an_unknown_enum_key_is_the_invalid_call_error() throws Exception {
    mReply = "{\"RED\":1,\"GREEN\":2}";
    TengriInvalidCallException ex = assertThrows(TengriInvalidCallException.class, () -> opt().byKind());
    assertTrue(ex.getMessage().contains("GREEN"), ex.getMessage());
    assertThrows(TengriInvalidCallException.class, () -> nul().byKind());
  }

  // ---- point 3: any ----

  private static Map<String, Object> envelope(String type, Object value) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("type", type);
    out.put("value", value);
    return out;
  }

  @Test
  void jp_d15_an_any_of_each_class_is_written_as_the_envelope_with_its_tag() throws Exception {
    mReply = "ok";
    OptionalApi api = opt();
    api.sendAny(5L);
    assertEquals(envelope("int", 5L), lastJson());
    api.sendAny(1.5d);
    assertEquals(envelope("float", 1.5d), lastJson());
    api.sendAny(true);
    assertEquals(envelope("bool", true), lastJson());
    api.sendAny("t");
    assertEquals(envelope("text", "t"), lastJson());
    api.sendAny(OptionalApi.Kind.BLUE);
    assertEquals(envelope("Kind", "BLUE"), lastJson());
    api.sendAny(new OptionalApi.Item("a", Optional.empty(), Optional.of(1L)));
    assertEquals(envelope("Item", Map.of("id", "a", "count", 1L)), lastJson());
    api.sendAny(List.of(1L, "x"));
    assertEquals(envelope("[any]", List.of(envelope("int", 1L), envelope("text", "x"))), lastJson());
    api.sendAny(Map.of("k", true));
    assertEquals(envelope("{text: any}", Map.of("k", envelope("bool", true))), lastJson());
  }

  @Test
  void jp_d15_an_any_is_read_from_the_envelope_for_each_tag() throws Exception {
    OptionalApi api = opt();
    mReply = "{\"type\":\"int\",\"value\":5}";
    assertEquals(5L, api.anyValue());
    mReply = "{\"type\":\"float\",\"value\":2.5}";
    assertEquals(2.5d, api.anyValue());
    mReply = "{\"type\":\"bool\",\"value\":false}";
    assertEquals(false, api.anyValue());
    mReply = "{\"type\":\"text\",\"value\":\"t\"}";
    assertEquals("t", api.anyValue());
    mReply = "{\"type\":\"Kind\",\"value\":\"RED\"}";
    assertEquals(OptionalApi.Kind.RED, api.anyValue());
    mReply = "{\"type\":\"Item\",\"value\":{\"id\":\"a\"}}";
    assertEquals(new OptionalApi.Item("a", Optional.empty(), Optional.empty()), api.anyValue());
    mReply = "{\"type\":\"[text]\",\"value\":[\"a\",\"b\"]}";
    assertEquals(List.of("a", "b"), api.anyValue());
    mReply = "{\"type\":\"{Kind: int}\",\"value\":{\"RED\":1}}";
    assertEquals(Map.of(OptionalApi.Kind.RED, 1L), api.anyValue());
    mReply = "[{\"type\":\"int\",\"value\":1},{\"type\":\"text\",\"value\":\"x\"}]";
    assertEquals(List.of(1L, "x"), api.anyList());
  }

  @Test
  void jp_d15_an_any_that_is_not_allowed_is_the_invalid_call_error() throws Exception {
    OptionalApi api = opt();
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(new byte[] {1}));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(Path.of("f")));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(7));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(Optional.of("x")));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(new Object()));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(List.of(new Object())));
    assertTrue(mSeen.isEmpty());
    for (String bad : new String[] {"\"text\"", "{\"type\":\"int\"}", "{\"type\":\"int\",\"value\":\"x\"}",
      "{\"type\":\"any\",\"value\":1}", "{\"type\":\"int?\",\"value\":1}", "{\"type\":\"Nope\",\"value\":1}",
      "{\"type\":\"text\",\"value\":null}", "{\"type\":\"[text]\",\"value\":[1]}", "{\"type\":\"bytes\",\"value\":\"x\"}",
      "{\"type\":\"[\",\"value\":1}"}) {
      mReply = bad;
      assertThrows(TengriInvalidCallException.class, api::anyValue, bad);
    }
  }

  @Test
  void jp_d15_an_any_in_a_record_and_in_a_list_parameter_is_an_envelope() throws Exception {
    mReply = "ok";
    OptionalApi api = opt();
    api.sendBox(new OptionalApi.Box(3L, Optional.of("e")));
    assertEquals(Map.of("value", envelope("int", 3L), "extra", envelope("text", "e")), lastJson());
    api.sendBox(new OptionalApi.Box("v", Optional.empty()));
    assertEquals(Map.of("value", envelope("text", "v")), lastJson());
    api.sendAnyList(List.of(1L, "x"));
    assertEquals(List.of(envelope("int", 1L), envelope("text", "x")), lastJson());
    mReply = "{\"value\":{\"type\":\"int\",\"value\":3}}";
    assertEquals(new OptionalApi.Box(3L, Optional.empty()), api.box());
    mReply = "{\"value\":{\"type\":\"int\",\"value\":3},\"extra\":{\"type\":\"text\",\"value\":\"e\"}}";
    assertEquals(new OptionalApi.Box(3L, Optional.of("e")), api.box());
  }

  // ---- point 4: overloads ----

  @Test
  void jp_d15_two_overloads_have_their_own_bindings_by_the_schema_name() throws Exception {
    mReply = "done";
    OptionalApi api = opt();
    assertEquals("done", api.render("hello"));
    assertEquals("POST", last().method());
    assertEquals("/render/text", last().uri());
    assertEquals(Map.of("text", "hello"), lastJson());
    assertEquals("done", api.render(4L));
    assertEquals("/render/count", last().uri());
    assertEquals(Map.of("count", 4L), lastJson());
  }

  @Test
  void jp_d15_a_method_with_no_binding_under_its_schema_name_is_refused() throws Exception {
    Files.writeString(mTemp.resolve("opt.yaml"), "componentId: opt\ncontractId: com.diamondq.tengri.test.ModeApi\njavaInterface: " + OptionalApi.class
      .getName() + "\n" + METHODS.replace("renderCount:", "renderOther:"), StandardCharsets.UTF_8);
    OptionalApi api = opt();
    mReply = "done";
    assertEquals("done", api.render("hello"));
    Exception ex = assertThrows(com.diamondq.tengri.TengriException.class, () -> api.render(1L));
    assertTrue(ex.getMessage().contains("renderCount"), ex.getMessage());
  }
}
