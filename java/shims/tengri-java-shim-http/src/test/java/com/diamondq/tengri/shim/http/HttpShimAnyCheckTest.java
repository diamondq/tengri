package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tag check of an {@code any} in a call of the HTTP shim (JH-D35 point 2): the arguments are checked before the
 * envelope is written and the result after it is read, so that a remote component behaves as an embedded one.
 */
class HttpShimAnyCheckTest {

  private static final String METHODS = """
    binding:
      health: {request: {verb: GET, path: /health}}
      methods:
        anyValue: {request: {verb: GET, path: /any}, response: {result: {encoding: json}}}
        anyList: {request: {verb: GET, path: /anylist}, response: {result: {encoding: json}}}
        anyMap: {request: {verb: GET, path: /anymap}, response: {result: {encoding: json}}}
        anyOptional: {request: {verb: GET, path: /anyoptional}, response: {result: {encoding: json}}}
        box: {request: {verb: GET, path: /box}, response: {result: {encoding: json}}}
        sendAny:
          request: {verb: POST, path: /any, body: {encoding: json, param: value}}
          response: {result: {encoding: text}}
        sendList:
          request: {verb: POST, path: /list, body: {encoding: json, param: values}}
          response: {result: {encoding: text}}
        sendMap:
          request: {verb: POST, path: /map, body: {encoding: json, param: values}}
          response: {result: {encoding: text}}
        sendBox:
          request: {verb: POST, path: /box, body: {encoding: json, param: box}}
          response: {result: {encoding: text}}
        sendOptional:
          request: {verb: POST, path: /optional, body: {encoding: json, param: value}}
          response: {result: {encoding: text}}
        plain:
          request: {verb: POST, path: /plain, body: {encoding: json, fields: {text: "{text}"}}}
          response: {result: {encoding: text}}
    """;

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private HttpServer mServer;

  private final List<String> mSeen = new CopyOnWriteArrayList<>();

  private volatile String mReply = "";

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
    mServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    mServer.createContext("/", ex -> {
      ex.getRequestBody().readAllBytes();
      String uri = ex.getRequestURI().toString();
      byte[] out = uri.equals("/health") ? new byte[0] : mReply.getBytes(StandardCharsets.UTF_8);
      if (!uri.equals("/health"))
        mSeen.add(uri);
      ex.sendResponseHeaders(200, out.length == 0 ? -1 : out.length);
      if (out.length > 0)
        ex.getResponseBody().write(out);
      ex.close();
    });
    mServer.start();
    Files.writeString(mTemp.resolve("chk.yaml"), "componentId: chk\ncontractId: com.diamondq.tengri.test.AnyCheckApi\njavaInterface: "
      + AnyCheckApi.class.getName() + "\n" + METHODS, StandardCharsets.UTF_8);
  }

  @AfterEach
  void tearDown() {
    mServer.stop(0);
    mShim.close();
  }

  private AnyCheckApi api()
    throws Exception {
    String url = "http://" + mServer.getAddress().getHostString() + ":" + mServer.getAddress().getPort();
    return (AnyCheckApi) mShim.resolve(mShim.start(new ComponentRef("chk", "com.diamondq.tengri.test.AnyCheckApi"), new ComponentConfig(Map.of(
      HttpShim.ENTRY_BASE_URL, url))));
  }

  private void refused(org.junit.jupiter.api.function.Executable call) {
    assertThrows(TengriInvalidCallException.class, call);
    assertTrue(mSeen.isEmpty(), "a refused call sent a request: " + mSeen);
  }

  @Test
  void jh_d35_a_bad_any_argument_raises_the_invalid_call_error_and_sends_nothing() throws Exception {
    AnyCheckApi api = api();
    refused(() -> api.sendAny(7));
    refused(() -> api.sendAny(new Object()));
    refused(() -> api.sendAny(null));
    refused(() -> api.sendAny(Optional.of("x")));
    refused(() -> api.sendAny(Map.of(AnyCheckApi.Kind.RED, 1L)));
  }

  @Test
  void jh_d35_a_bad_any_inside_a_list_a_map_a_record_and_an_optional_is_refused() throws Exception {
    AnyCheckApi api = api();
    refused(() -> api.sendList(List.of(1L, 2)));
    refused(() -> api.sendList(new ArrayList<>(java.util.Arrays.asList(1L, null))));
    refused(() -> api.sendMap(Map.of("k", 1)));
    refused(() -> api.sendBox(new AnyCheckApi.Box(1, Optional.empty())));
    refused(() -> api.sendBox(new AnyCheckApi.Box(1L, Optional.of(2))));
    refused(() -> api.sendBox(new AnyCheckApi.Box(null, Optional.empty())));
    refused(() -> api.sendOptional(Optional.of(3)));
  }

  @Test
  void jh_d35_a_good_any_is_still_written() throws Exception {
    mReply = "ok";
    AnyCheckApi api = api();
    assertEquals("ok", api.sendAny(5L));
    assertEquals("ok", api.sendList(List.of(1L, "a")));
    assertEquals("ok", api.sendMap(Map.of("k", true)));
    assertEquals("ok", api.sendBox(new AnyCheckApi.Box(AnyCheckApi.Kind.RED, Optional.of("e"))));
    assertEquals("ok", api.sendOptional(Optional.empty()));
    assertEquals("ok", api.sendOptional(Optional.of(1L)));
    assertEquals(6, mSeen.size());
  }

  @Test
  void jh_d35_a_bad_any_result_raises_the_invalid_call_error() throws Exception {
    AnyCheckApi api = api();
    for (String bad : new String[] {"null", "{\"type\":\"any\",\"value\":1}", "{\"type\":\"int\",\"value\":\"x\"}",
      "{\"type\":\"Nope\",\"value\":1}", "{\"type\":\"bytes\",\"value\":\"x\"}"}) {
      mReply = bad;
      assertThrows(TengriInvalidCallException.class, api::anyValue, bad);
    }
    mReply = "[{\"type\":\"int\",\"value\":1},null]";
    assertThrows(TengriInvalidCallException.class, api::anyList);
    mReply = "[{\"type\":\"int\",\"value\":\"x\"}]";
    assertThrows(TengriInvalidCallException.class, api::anyList);
    mReply = "{\"k\":null}";
    assertThrows(TengriInvalidCallException.class, api::anyMap);
    mReply = "{\"k\":{\"type\":\"text\",\"value\":1}}";
    assertThrows(TengriInvalidCallException.class, api::anyMap);
    mReply = "{}";
    assertThrows(TengriInvalidCallException.class, api::box);
    mReply = "{\"value\":{\"type\":\"int\",\"value\":1},\"extra\":{\"type\":\"int\",\"value\":\"x\"}}";
    assertThrows(TengriInvalidCallException.class, api::box);
  }

  @Test
  void jh_d35_a_good_any_result_is_read_also_with_a_map_keyed_by_an_enum() throws Exception {
    AnyCheckApi api = api();
    mReply = "{\"type\":\"int\",\"value\":5}";
    assertEquals(5L, api.anyValue());
    mReply = "{\"type\":\"{Kind: int}\",\"value\":{\"RED\":1}}";
    assertEquals(Map.of(AnyCheckApi.Kind.RED, 1L), api.anyValue());
    mReply = "[{\"type\":\"int\",\"value\":1},{\"type\":\"text\",\"value\":\"x\"}]";
    assertEquals(List.of(1L, "x"), api.anyList());
    mReply = "{\"k\":{\"type\":\"bool\",\"value\":true}}";
    assertEquals(Map.of("k", true), api.anyMap());
    mReply = "{\"value\":{\"type\":\"int\",\"value\":3}}";
    assertEquals(new AnyCheckApi.Box(3L, Optional.empty()), api.box());
    assertEquals(Optional.empty(), apiOptionalEmpty(api));
  }

  private Object apiOptionalEmpty(AnyCheckApi api) {
    mReply = "null";
    return api.anyOptional();
  }

  @Test
  void jh_d35_a_call_with_no_any_is_unchanged() throws Exception {
    mReply = "done";
    assertEquals("done", api().plain("hello"));
    assertEquals(List.of("/plain"), mSeen);
  }
}
