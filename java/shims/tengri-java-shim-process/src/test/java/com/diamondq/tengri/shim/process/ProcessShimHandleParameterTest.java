package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A nested method whose interface method has a parameter named {@code handle} is a failing candidate (EX-D14). */
class ProcessShimHandleParameterTest {

  @TempDir
  Path mTemp;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
  }

  @AfterEach
  void tearDown() {
    mShim.close();
  }

  private void write(String id, String methods) throws Exception {
    Files.writeString(mTemp.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.HandleParamApi\n"
      + "javaInterface: " + HandleParamApi.class.getName() + "\nbinding:\n  program: {name: tool}\n  methods:\n"
      + "    withModel:\n      args: [make, \"{model}\"]\n      result:\n        encoding: handle\n" + methods,
      StandardCharsets.UTF_8);
  }

  private List<String> loaded() throws Exception {
    return mShim.discover(null).components().stream().map(ComponentRef::componentId).sorted().toList();
  }

  private void assertFailing(String id) {
    ComponentRef ref = new ComponentRef(id, "com.diamondq.tengri.test.HandleParamApi");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref));
    assertTrue(ex.reason().contains(id + ".yaml") && ex.reason().contains("handle"), ex.reason());
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref, null));
  }

  private static final String NAME = "        methods:\n          name: {args: [name, \"{handle}\"], result: {encoding: text}}\n";

  @Test
  void ex_d14_a_nested_method_with_a_handle_parameter_is_a_failing_candidate() throws Exception {
    write("clash", "        methods:\n          byHandle: {args: [by, \"{handle}\"], result: {encoding: text}}\n");
    write("fine", NAME);
    assertEquals(List.of("clash", "fine"), loaded());
    assertFailing("clash");
    mShim.describe(new ComponentRef("fine", "com.diamondq.tengri.test.HandleParamApi"));
  }

  @Test
  void ex_d14_a_handle_parameter_in_a_grandchild_is_a_failing_candidate() throws Exception {
    write("deep", "        methods:\n          withModel:\n            args: [make, inner]\n            result:\n"
      + "              encoding: handle\n              methods:\n                byHandle: {args: [by, \"{handle}\"], "
      + "result: {encoding: text}}\n");
    assertEquals(List.of("deep"), loaded());
    assertFailing("deep");
  }

  @Test
  void ex_d14_a_handle_parameter_of_a_method_of_the_component_itself_is_not_refused() throws Exception {
    Files.writeString(mTemp.resolve("top.yaml"), "componentId: top\ncontractId: com.diamondq.tengri.test.HandleParamApi\njavaInterface: "
      + HandleParamApi.class.getName() + "\nbinding:\n  program: {name: tool}\n  methods:\n    byHandle:\n"
      + "      args: [by, \"{handle}\"]\n      result: {encoding: text}\n", StandardCharsets.UTF_8);
    assertEquals(List.of("top"), loaded());
  }
}
