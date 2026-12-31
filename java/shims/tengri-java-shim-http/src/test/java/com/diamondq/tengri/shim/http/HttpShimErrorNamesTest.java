package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.http.lib.BoomChildException;
import com.diamondq.tengri.shim.http.lib.BoomException;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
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

/**
 * The names in {@code errors} are resolved against the contract, and the contract id of a file is the full id (EH-D11,
 * JH-D45 point 4, JP-D10).
 */
class HttpShimErrorNamesTest {

  private static final String ID = "com.diamondq.tengri.test.ImportedErrorsApi";

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private HttpServer mServer;

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
    mServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    mServer.createContext("/", ex -> {
      byte[] out = "{\"code\":3}".getBytes(StandardCharsets.UTF_8);
      boolean health = ex.getRequestURI().toString().equals("/health");
      ex.sendResponseHeaders(health ? 200 : 409, health ? -1 : out.length);
      if (!health) ex.getResponseBody().write(out);
      ex.close();
    });
    mServer.start();
  }

  @AfterEach
  void tearDown() {
    mServer.stop(0);
    mShim.close();
  }

  private ImportedErrorsApi api(String errors, String id) throws Exception {
    String method = "{request: {verb: GET, path: /x}, response: {errors: {409: " + errors + "}}}";
    Files.writeString(mTemp.resolve("api.yaml"), "componentId: api\ncontractId: " + id + "\njavaInterface: "
      + ImportedErrorsApi.class.getName() + "\nbinding:\n  health: {request: {verb: GET, path: /health}}\n  methods:\n"
      + "    own: " + method + "\n    imported: " + method + "\n    qualified: " + method + "\n    unknown: " + method + "\n",
      StandardCharsets.UTF_8);
    String url = "http://" + mServer.getAddress().getHostString() + ":" + mServer.getAddress().getPort();
    return (ImportedErrorsApi) mShim.resolve(mShim.start(new ComponentRef("api", id), new ComponentConfig(Map.of(
      HttpShim.ENTRY_BASE_URL, url))));
  }

  @Test
  void eh_d11_a_bare_error_that_the_contract_declares_is_in_the_package_of_the_contract() throws Exception {
    ImportedErrorsApi api = api("NotFound", ID);
    NotFoundException ex = assertThrows(NotFoundException.class, api::own);
    assertEquals(3, ex.code());
  }

  @Test
  void jh_d45_a_bare_error_that_the_contract_imports_is_the_class_of_the_contract_that_declares_it() throws Exception {
    ImportedErrorsApi api = api("Boom", ID);
    BoomException ex = assertThrows(BoomException.class, api::imported);
    assertEquals("{\"code\":3}", ex.getMessage());
    assertInstanceOf(HttpFailureException.class, ex.getCause());
  }

  @Test
  void eh_d12_a_family_member_that_the_method_does_not_list_is_raised_by_its_full_id() throws Exception {
    ImportedErrorsApi api = api("com.diamondq.tengri.shim.http.lib.BoomChild", ID);
    BoomChildException ex = assertThrows(BoomChildException.class, api::qualified);
    assertInstanceOf(HttpFailureException.class, ex.getCause());
  }

  @Test
  void eh_d12_the_contract_name_form_is_refused() throws Exception {
    ImportedErrorsApi api = api("Lib.Boom", ID);
    HttpFailureException ex = assertThrows(HttpFailureException.class, api::qualified);
    assertEquals(409, ex.status());
  }

  @Test
  void eh_d12_an_unknown_full_id_is_the_http_failure_of_the_shim() throws Exception {
    ImportedErrorsApi api = api("com.diamondq.tengri.shim.http.lib.Nope", ID);
    HttpFailureException ex = assertThrows(HttpFailureException.class, api::qualified);
    assertEquals(409, ex.status());
    assertTrue(ex.getMessage().contains("Nope"), ex.getMessage());
  }

  @Test
  void eh_d11_an_unknown_name_is_the_http_failure_of_the_shim() throws Exception {
    ImportedErrorsApi api = api("Nope", ID);
    HttpFailureException ex = assertThrows(HttpFailureException.class, api::unknown);
    assertEquals(409, ex.status());
    assertTrue(ex.getMessage().contains("Nope"), ex.getMessage());
  }

  @Test
  void jh_d46_a_file_with_a_short_contract_id_makes_discover_raise() throws Exception {
    Files.writeString(mTemp.resolve("short.yaml"), "componentId: short\ncontractId: ImportedErrorsApi\nbinding: {}\n",
      StandardCharsets.UTF_8);
    Files.writeString(mTemp.resolve("full.yaml"), "componentId: full\ncontractId: " + ID + "\nbinding: {}\n",
      StandardCharsets.UTF_8);
    com.diamondq.tengri.shim.DiscoverFailedException ex = assertThrows(com.diamondq.tengri.shim.DiscoverFailedException.class,
      () -> mShim.discover(null));
    assertTrue(ex.reason().contains("short.yaml") && !ex.reason().contains("full.yaml"), ex.reason());
    Files.delete(mTemp.resolve("short.yaml"));
    var components = mShim.discover(null).components();
    assertEquals(1, components.size());
    assertEquals("full", components.get(0).componentId());
    assertEquals(ID, components.get(0).contractId());
  }
}
