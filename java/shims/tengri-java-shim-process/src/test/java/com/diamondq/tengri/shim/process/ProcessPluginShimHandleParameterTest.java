package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A nested method whose interface method has a parameter named {@code handle} skips the file (EX-D14). */
class ProcessPluginShimHandleParameterTest {

  @TempDir
  Path mTemp;

  private final ProcessPluginShim mShim = new ProcessPluginShim();

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new PluginShimConfig(Map.of(ProcessPluginShim.ENTRY_FOLDERS, mTemp.toString())));
  }

  @AfterEach
  void tearDown() {
    mShim.close();
  }

  private void write(String id, String methods) throws Exception {
    Files.writeString(mTemp.resolve(id + ".yaml"), "pluginId: " + id + "\ninterfaceId: HandleParamApi\n"
      + "javaInterface: " + HandleParamApi.class.getName() + "\nbinding:\n  program: {name: tool}\n  methods:\n"
      + "    withModel:\n      args: [make, \"{model}\"]\n      result:\n        encoding: handle\n" + methods,
      StandardCharsets.UTF_8);
  }

  private List<String> loaded() {
    return mShim.discover(null).plugins().stream().map(PluginRef::pluginId).sorted().toList();
  }

  private static final String NAME = "        methods:\n          name: {args: [name, \"{handle}\"], result: {encoding: text}}\n";

  @Test
  void ex_d14_a_nested_method_with_a_handle_parameter_is_skipped() throws Exception {
    write("clash", "        methods:\n          byHandle: {args: [by, \"{handle}\"], result: {encoding: text}}\n");
    write("fine", NAME);
    assertEquals(List.of("fine"), loaded());
  }

  @Test
  void ex_d14_a_handle_parameter_in_a_grandchild_is_skipped() throws Exception {
    write("deep", "        methods:\n          withModel:\n            args: [make, inner]\n            result:\n"
      + "              encoding: handle\n              methods:\n                byHandle: {args: [by, \"{handle}\"], "
      + "result: {encoding: text}}\n");
    assertEquals(List.of(), loaded());
  }

  @Test
  void ex_d14_a_handle_parameter_of_a_method_of_the_plugin_itself_is_not_refused() throws Exception {
    Files.writeString(mTemp.resolve("top.yaml"), "pluginId: top\ninterfaceId: HandleParamApi\njavaInterface: "
      + HandleParamApi.class.getName() + "\nbinding:\n  program: {name: tool}\n  methods:\n    byHandle:\n"
      + "      args: [by, \"{handle}\"]\n      result: {encoding: text}\n", StandardCharsets.UTF_8);
    assertEquals(List.of("top"), loaded());
  }
}
