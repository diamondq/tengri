package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The form of {@code release} and a method with a parameter named {@code handle} (EH-D9). */
class HttpPluginShimReleaseFormTest {

  @TempDir
  Path mTemp;

  private final HttpPluginShim mShim = new HttpPluginShim();

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new PluginShimConfig(Map.of(HttpPluginShim.ENTRY_FOLDERS, mTemp.toString())));
  }

  @AfterEach
  void tearDown() {
    mShim.close();
  }

  private static String file(String id, String interfaceId, Class<?> iface, String nested) {
    return "pluginId: " + id + "\ninterfaceId: " + interfaceId + "\njavaInterface: " + iface.getName() + "\n"
      + "binding:\n  methods:\n    withModel:\n      request: {verb: POST, path: /models}\n      response:\n"
      + "        result: {encoding: handle, path: data.id}\n        binding:\n" + nested;
  }

  private void write(String id, String interfaceId, Class<?> iface, String nested)
    throws IOException {
    Files.writeString(mTemp.resolve(id + ".yaml"), file(id, interfaceId, iface, nested), StandardCharsets.UTF_8);
  }

  private List<String> loaded() {
    return mShim.discover(null).plugins().stream().map(PluginRef::pluginId).sorted().toList();
  }

  private static final String NAME = "          methods:\n            name: {request: {verb: GET, path: \"/m/{handle}\"}}\n";

  @Test
  void eh_d9_a_release_with_a_request_is_accepted_with_and_without_ok() throws Exception {
    write("plain", "HandleApi", HandleApi.class, "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}}\n"
      + NAME);
    write("one", "HandleApi", HandleApi.class, "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}, ok: 204}\n"
      + NAME);
    write("many", "HandleApi", HandleApi.class,
      "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}, ok: [200, 404]}\n" + NAME);
    assertEquals(List.of("many", "one", "plain"), loaded());
  }

  @Test
  void eh_d9_a_bare_release_request_is_skipped() throws Exception {
    write("bare", "HandleApi", HandleApi.class, "          release: {verb: DELETE, path: \"/m/{handle}\"}\n" + NAME);
    write("good", "HandleApi", HandleApi.class, "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}}\n"
      + NAME);
    assertEquals(List.of("good"), loaded());
  }

  @Test
  void eh_d9_a_release_that_is_not_a_map_is_skipped() throws Exception {
    write("text", "HandleApi", HandleApi.class, "          release: DELETE\n" + NAME);
    assertEquals(List.of(), loaded());
  }

  @Test
  void eh_d9_a_nested_method_with_a_handle_parameter_is_skipped() throws Exception {
    write("clash", "HandleParamApi", HandleParamApi.class,
      "          methods:\n            byHandle: {request: {verb: GET, path: \"/m/{handle}\"}}\n");
    write("fine", "HandleParamApi", HandleParamApi.class, NAME);
    assertEquals(List.of("fine"), loaded());
  }

  @Test
  void eh_d9_a_handle_parameter_in_a_grandchild_is_skipped() throws Exception {
    write("deep", "HandleParamApi", HandleParamApi.class, "          methods:\n            withModel:\n"
      + "              request: {verb: POST, path: /inner}\n              response:\n"
      + "                result: {encoding: handle, path: data.id}\n                binding:\n"
      + "                  methods:\n                    byHandle: {request: {verb: GET, path: \"/i/{handle}\"}}\n");
    assertEquals(List.of(), loaded());
  }

  @Test
  void eh_d9_a_handle_parameter_of_a_method_of_the_plugin_itself_is_not_refused() throws Exception {
    Files.writeString(mTemp.resolve("top.yaml"), "pluginId: top\ninterfaceId: HandleParamApi\njavaInterface: "
      + HandleParamApi.class.getName() + "\nbinding:\n  methods:\n    byHandle: {request: {verb: GET, path: \"/x/{handle}\"}}\n",
      StandardCharsets.UTF_8);
    assertEquals(List.of("top"), loaded());
  }
}
