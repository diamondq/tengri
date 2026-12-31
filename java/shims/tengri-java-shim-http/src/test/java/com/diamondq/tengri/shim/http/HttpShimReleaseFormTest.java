package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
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
class HttpShimReleaseFormTest {

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
  }

  @AfterEach
  void tearDown() {
    mShim.close();
  }

  private static String file(String id, String contractId, Class<?> iface, String nested) {
    return "componentId: " + id + "\ncontractId: " + contractId + "\njavaInterface: " + iface.getName() + "\n"
      + "binding:\n  methods:\n    withModel:\n      request: {verb: POST, path: /models}\n      response:\n"
      + "        result: {encoding: handle, path: data.id}\n        binding:\n" + nested;
  }

  private void write(String id, String contractId, Class<?> iface, String nested)
    throws IOException {
    Files.writeString(mTemp.resolve(id + ".yaml"), file(id, contractId, iface, nested), StandardCharsets.UTF_8);
  }

  private List<String> loaded() throws Exception {
    return mShim.discover(null).components().stream().map(ComponentRef::componentId).sorted().toList();
  }

  /** EH-D13: the file is listed, and describe and start of it raise ComponentFailed that names the file and the method. */
  private void assertFailing(String id, String contractId, String methodName) throws Exception {
    assertTrue(loaded().contains(id));
    ComponentRef ref = new ComponentRef(id, contractId);
    for (ComponentFailedException ex : new ComponentFailedException[] {assertThrows(ComponentFailedException.class,
      () -> mShim.describe(ref)), assertThrows(ComponentFailedException.class,
        () -> mShim.start(ref, new ComponentConfig(Map.of("baseUrl", "http://localhost:1"))))}) {
      assertTrue(ex.reason().contains(id + ".yaml"), ex.reason());
      assertTrue(ex.reason().contains("'" + id + "'"), ex.reason());
      if (methodName != null) assertTrue(ex.reason().contains(methodName), ex.reason());
    }
  }

  private static final String NAME = "          methods:\n            name: {request: {verb: GET, path: \"/m/{handle}\"}}\n";

  @Test
  void eh_d9_a_release_with_a_request_is_accepted_with_and_without_ok() throws Exception {
    write("plain", "com.diamondq.tengri.test.HandleApi", HandleApi.class, "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}}\n"
      + NAME);
    write("one", "com.diamondq.tengri.test.HandleApi", HandleApi.class, "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}, ok: 204}\n"
      + NAME);
    write("many", "com.diamondq.tengri.test.HandleApi", HandleApi.class,
      "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}, ok: [200, 404]}\n" + NAME);
    assertEquals(List.of("many", "one", "plain"), loaded());
  }

  @Test
  void eh_d13_a_bare_release_request_is_a_failing_candidate() throws Exception {
    write("bare", "com.diamondq.tengri.test.HandleApi", HandleApi.class, "          release: {verb: DELETE, path: \"/m/{handle}\"}\n" + NAME);
    write("good", "com.diamondq.tengri.test.HandleApi", HandleApi.class, "          release: {request: {verb: DELETE, path: \"/m/{handle}\"}}\n"
      + NAME);
    assertEquals(List.of("bare", "good"), loaded());
    assertFailing("bare", "com.diamondq.tengri.test.HandleApi", "withModel");
  }

  @Test
  void eh_d13_a_release_that_is_not_a_map_is_a_failing_candidate() throws Exception {
    write("text", "com.diamondq.tengri.test.HandleApi", HandleApi.class, "          release: DELETE\n" + NAME);
    assertEquals(List.of("text"), loaded());
    assertFailing("text", "com.diamondq.tengri.test.HandleApi", "withModel");
  }

  @Test
  void eh_d13_a_nested_method_with_a_handle_parameter_is_a_failing_candidate() throws Exception {
    write("clash", "com.diamondq.tengri.test.HandleParamApi", HandleParamApi.class,
      "          methods:\n            byHandle: {request: {verb: GET, path: \"/m/{handle}\"}}\n");
    write("fine", "com.diamondq.tengri.test.HandleParamApi", HandleParamApi.class, NAME);
    assertEquals(List.of("clash", "fine"), loaded());
    assertFailing("clash", "com.diamondq.tengri.test.HandleParamApi", "byHandle");
  }

  @Test
  void eh_d13_a_handle_parameter_in_a_nested_handle_binding_is_a_failing_candidate() throws Exception {
    write("deep", "com.diamondq.tengri.test.HandleParamApi", HandleParamApi.class, "          methods:\n            withModel:\n"
      + "              request: {verb: POST, path: /inner}\n              response:\n"
      + "                result: {encoding: handle, path: data.id}\n                binding:\n"
      + "                  methods:\n                    byHandle: {request: {verb: GET, path: \"/i/{handle}\"}}\n");
    assertFailing("deep", "com.diamondq.tengri.test.HandleParamApi", "byHandle");
  }

  @Test
  void eh_d9_a_handle_parameter_of_a_method_of_the_component_itself_is_not_refused() throws Exception {
    Files.writeString(mTemp.resolve("top.yaml"), "componentId: top\ncontractId: com.diamondq.tengri.test.HandleParamApi\njavaInterface: "
      + HandleParamApi.class.getName() + "\nbinding:\n  methods:\n    byHandle: {request: {verb: GET, path: \"/x/{handle}\"}}\n",
      StandardCharsets.UTF_8);
    assertEquals(List.of("top"), loaded());
  }
}
