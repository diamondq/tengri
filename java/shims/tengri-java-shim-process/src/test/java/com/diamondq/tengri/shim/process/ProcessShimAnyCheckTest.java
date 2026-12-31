package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tag check of an {@code any} in a call of the process shim (JH-D35 point 2): the arguments are checked before the
 * envelope is written and the result after it is read, so that a remote component behaves as an embedded one. The program
 * is the {@code cat} mode of {@link ToolHelper}, which writes stdin to stdout.
 */
class ProcessShimAnyCheckTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String CAT = "[-cp, \"{config.cp}\", " + ToolHelper.class.getName() + ", cat]";

  private static final String METHODS = send("sendAny", "value") + send("sendList", "values") + send("sendMap", "values")
    + send("sendBox", "box") + send("sendOptional", "value") + parse("anyValue") + parse("anyList") + parse("anyMap")
    + parse("box") + parse("anyOptional") + "    plain:\n      args: " + CAT
    + "\n      stdin: {encoding: text, param: text}\n      result: {encoding: text}\n";

  @TempDir
  Path mTemp;

  private final ProcessShim mShim = new ProcessShim();

  private static String send(String name, String param) {
    return "    " + name + ":\n      args: " + CAT + "\n      stdin: {encoding: json, param: " + param
      + "}\n      result: {encoding: text}\n";
  }

  private static String parse(String name) {
    return "    " + name + ":\n      args: " + CAT + "\n      stdin: {encoding: text, param: raw}\n"
      + "      result: {encoding: json}\n";
  }

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
    Files.writeString(mTemp.resolve("chk.yaml"), "componentId: chk\ncontractId: com.diamondq.tengri.test.AnyCheckApi\njavaInterface: "
      + AnyCheckApi.class.getName() + "\nbinding:\n  program: {name: java, config: java}\n  methods:\n" + METHODS,
      StandardCharsets.UTF_8);
  }

  private AnyCheckApi api()
    throws Exception {
    return (AnyCheckApi) mShim.resolve(mShim.start(new ComponentRef("chk", "com.diamondq.tengri.test.AnyCheckApi"), new ComponentConfig(Map.of("java",
      JAVA, "cp", classesDir()))));
  }

  @Test
  void jh_d35_a_bad_any_argument_raises_the_invalid_call_error() throws Exception {
    AnyCheckApi api = api();
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(7));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(new Object()));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(null));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(Optional.of("x")));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(Map.of(AnyCheckApi.Kind.RED, 1L)));
  }

  @Test
  void jh_d35_a_bad_any_inside_a_list_a_map_a_record_and_an_optional_is_refused() throws Exception {
    AnyCheckApi api = api();
    assertThrows(TengriInvalidCallException.class, () -> api.sendList(List.of(1L, 2)));
    assertThrows(TengriInvalidCallException.class, () -> api.sendList(new ArrayList<>(Arrays.asList(1L, null))));
    assertThrows(TengriInvalidCallException.class, () -> api.sendMap(Map.of("k", 1)));
    assertThrows(TengriInvalidCallException.class, () -> api.sendBox(new AnyCheckApi.Box(1, Optional.empty())));
    assertThrows(TengriInvalidCallException.class, () -> api.sendBox(new AnyCheckApi.Box(1L, Optional.of(2))));
    assertThrows(TengriInvalidCallException.class, () -> api.sendBox(new AnyCheckApi.Box(null, Optional.empty())));
    assertThrows(TengriInvalidCallException.class, () -> api.sendOptional(Optional.of(3)));
  }

  @Test
  void jh_d35_a_good_any_is_still_written() throws Exception {
    AnyCheckApi api = api();
    assertEquals(Map.of("type", "int", "value", 5L), Json.parse(api.sendAny(5L)));
    assertEquals(List.of(Map.of("type", "int", "value", 1L), Map.of("type", "text", "value", "a")), Json.parse(api
      .sendList(List.of(1L, "a"))));
    assertEquals(Map.of("k", Map.of("type", "bool", "value", true)), Json.parse(api.sendMap(Map.of("k", true))));
    assertEquals(Map.of("value", Map.of("type", "Kind", "value", "RED")), Json.parse(api.sendBox(new AnyCheckApi.Box(
      AnyCheckApi.Kind.RED, Optional.empty()))));
    assertEquals(Map.of("type", "int", "value", 1L), Json.parse(api.sendOptional(Optional.of(1L))));
  }

  @Test
  void jh_d35_a_bad_any_result_raises_the_invalid_call_error() throws Exception {
    AnyCheckApi api = api();
    for (String bad : new String[] {"null", "{\"type\":\"any\",\"value\":1}", "{\"type\":\"int\",\"value\":\"x\"}",
      "{\"type\":\"Nope\",\"value\":1}", "{\"type\":\"bytes\",\"value\":\"x\"}"})
      assertThrows(TengriInvalidCallException.class, () -> api.anyValue(bad), bad);
    assertThrows(TengriInvalidCallException.class, () -> api.anyList("[{\"type\":\"int\",\"value\":1},null]"));
    assertThrows(TengriInvalidCallException.class, () -> api.anyList("[{\"type\":\"int\",\"value\":\"x\"}]"));
    assertThrows(TengriInvalidCallException.class, () -> api.anyMap("{\"k\":null}"));
    assertThrows(TengriInvalidCallException.class, () -> api.anyMap("{\"k\":{\"type\":\"text\",\"value\":1}}"));
    assertThrows(TengriInvalidCallException.class, () -> api.box("{}"));
    assertThrows(TengriInvalidCallException.class, () -> api.box(
      "{\"value\":{\"type\":\"int\",\"value\":1},\"extra\":{\"type\":\"int\",\"value\":\"x\"}}"));
  }

  @Test
  void jh_d35_a_good_any_result_is_read() throws Exception {
    AnyCheckApi api = api();
    assertEquals(5L, api.anyValue("{\"type\":\"int\",\"value\":5}"));
    assertEquals(Map.of(AnyCheckApi.Kind.RED, 1L), api.anyValue("{\"type\":\"{Kind: int}\",\"value\":{\"RED\":1}}"));
    assertEquals(List.of(1L, "x"), api.anyList("[{\"type\":\"int\",\"value\":1},{\"type\":\"text\",\"value\":\"x\"}]"));
    assertEquals(Map.of("k", true), api.anyMap("{\"k\":{\"type\":\"bool\",\"value\":true}}"));
    assertEquals(new AnyCheckApi.Box(3L, Optional.empty()), api.box("{\"value\":{\"type\":\"int\",\"value\":3}}"));
    assertEquals(Optional.empty(), api.anyOptional("null"));
  }

  @Test
  void jh_d35_a_call_with_no_any_is_unchanged() throws Exception {
    assertEquals("hello", api().plain("hello"));
  }
}
