package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The marshalling of the process shim by the declared Java type (JX-D9): an {@code Optional}, a map keyed by an enum, an
 * {@code any} envelope and the schema name of an overloaded method. A host generated with {@code optional} and a host
 * generated without it run the same program, the helper of {@link ToolHelper}, which stands for a component in either mode.
 */
class ProcessShimValuesTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String HELPER = ToolHelper.class.getName();

  private static final String CP = classesDir();

  @TempDir
  Path mTemp;

  private final ProcessShim mShim = new ProcessShim();

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String run(String mode, String... rest) {
    StringBuilder sb = new StringBuilder("[-cp, \"{config.cp}\", " + HELPER + ", " + mode);
    for (String r : rest)
      sb.append(", ").append(r);
    return sb.append(']').toString();
  }

  /** A method of the binding: the helper in a mode, a stdin and a result. */
  private static String method(String name, String args, String stdin, String result) {
    return "    " + name + ":\n      args: " + args + "\n" + (stdin == null ? "" : "      stdin: " + stdin + "\n") + (result
      == null ? "" : "      result: " + result + "\n");
  }

  private static String echo(String name, String param) {
    return method(name, run("cat"), "{encoding: json, param: " + param + "}", "{encoding: json}");
  }

  private static String send(String name, String param) {
    return method(name, run("cat"), "{encoding: json, param: " + param + "}", "{encoding: text}");
  }

  private static String parse(String name) {
    return method(name, run("cat"), "{encoding: text, param: raw}", "{encoding: json}");
  }

  private static final String METHODS = echo("echoItem", "item") + send("sendItem", "item") + parse("parseItem") + echo(
    "echoMaybe", "item") + method("maybeText", run("args", "hi"), null, "{encoding: text}") + method("maybeNone", run(
      "args"), null, null) + method("flagged", run("args", "{when: note, args: [--note, \"{note}\"]}"), null,
        "{encoding: text}") + echo("echoKinds", "kinds") + send("sendKinds", "kinds") + parse("parseKinds") + echo(
          "echoAny", "value") + send("sendAny", "value") + parse("parseAny") + echo("echoAnyList", "values") + echo(
            "echoBox", "box") + send("sendBox", "box") + method("renderText", run("args", "text", "\"{text}\""), null,
              "{encoding: text}") + method("renderCount", run("args", "count", "\"{count}\""), null,
                "{encoding: text}");

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mTemp.toString().replace('\\', '/'))));
    write("opt", OptionalApi.class);
    write("nul", NullableApi.class);
  }

  private void write(String id, Class<?> iface)
    throws Exception {
    Files.writeString(mTemp.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.ModeApi\njavaInterface: " + iface
      .getName() + "\nbinding:\n  program: {name: java, config: java}\n  methods:\n" + METHODS, StandardCharsets.UTF_8);
  }

  private Object proxy(String id)
    throws Exception {
    return mShim.resolve(mShim.start(new ComponentRef(id, "com.diamondq.tengri.test.ModeApi"), new ComponentConfig(Map.of("java", JAVA, "cp", CP))));
  }

  private OptionalApi opt()
    throws Exception {
    return (OptionalApi) proxy("opt");
  }

  private NullableApi nul()
    throws Exception {
    return (NullableApi) proxy("nul");
  }

  // ---- point 1: Optional ----

  @Test
  void jx_d9_the_components_of_both_modes_load() throws Exception {
    assertTrue(mShim.discover(null).components().stream().anyMatch(p -> p.componentId().equals("opt")));
    assertTrue(mShim.discover(null).components().stream().anyMatch(p -> p.componentId().equals("nul")));
  }

  @Test
  void jx_d9_an_empty_optional_component_is_left_out_of_stdin_and_a_null_one_reads_the_same_for_the_program()
    throws Exception {
    Object written = Json.parse(opt().sendItem(new OptionalApi.Item("a", Optional.empty(), Optional.of(2L))));
    assertEquals(Map.of("id", "a", "count", 2L), written);
    assertEquals(Map.of("id", "a", "note", "x"), Json.parse(opt().sendItem(new OptionalApi.Item("a", Optional.of("x"),
      Optional.empty()))));
    // the host without optional writes a null, which a program reads as absent
    Map<?, ?> nullable = (Map<?, ?>) Json.parse(nul().sendItem(new NullableApi.Item("a", null, 2L)));
    assertEquals("a", nullable.get("id"));
    assertEquals(2L, nullable.get("count"));
    assertEquals(null, nullable.get("note"));
  }

  @Test
  void jx_d9_a_call_between_a_host_with_optional_and_one_without_gives_the_same_results() throws Exception {
    OptionalApi o = opt();
    NullableApi n = nul();
    assertEquals(new OptionalApi.Item("a", Optional.empty(), Optional.empty()), o.echoItem(new OptionalApi.Item("a",
      Optional.empty(), Optional.empty())));
    assertEquals(new NullableApi.Item("a", null, null), n.echoItem(new NullableApi.Item("a", null, null)));
    assertEquals(new OptionalApi.Item("a", Optional.of("n"), Optional.of(3L)), o.echoItem(new OptionalApi.Item("a",
      Optional.of("n"), Optional.of(3L))));
    assertEquals(new NullableApi.Item("a", "n", 3L), n.echoItem(new NullableApi.Item("a", "n", 3L)));
    // an absent component and a null one are the same for the program
    assertEquals(new OptionalApi.Item("a", Optional.empty(), Optional.empty()), o.parseItem("{\"id\":\"a\"}"));
    assertEquals(new NullableApi.Item("a", null, null), n.parseItem("{\"id\":\"a\"}"));
    assertEquals(new OptionalApi.Item("a", Optional.empty(), Optional.empty()), o.parseItem(
      "{\"id\":\"a\",\"note\":null,\"count\":null}"));
    assertEquals(new NullableApi.Item("a", null, null), n.parseItem("{\"id\":\"a\",\"note\":null,\"count\":null}"));
  }

  @Test
  void jx_d9_an_optional_parameter_and_result_are_empty_for_null_and_hold_the_value_otherwise() throws Exception {
    OptionalApi o = opt();
    NullableApi n = nul();
    assertEquals(Optional.empty(), o.echoMaybe(Optional.empty()));
    assertEquals(null, n.echoMaybe(null));
    assertEquals("a", o.echoMaybe(Optional.of(new OptionalApi.Item("a", Optional.empty(), Optional.empty()))).orElseThrow()
      .id());
    assertEquals("a", n.echoMaybe(new NullableApi.Item("a", null, null)).id());
    assertEquals(Optional.of("hi"), o.maybeText());
    assertEquals("hi", n.maybeText());
    assertEquals(Optional.empty(), o.maybeNone());
    assertEquals(null, n.maybeNone());
  }

  @Test
  void jx_d9_an_empty_optional_parameter_is_absent_in_a_group_and_a_present_one_fills_a_placeholder() throws Exception {
    assertEquals(Optional.of(""), opt().flagged(Optional.empty()));
    assertEquals("", nul().flagged(null));
    assertEquals("--note\u001fx", opt().flagged(Optional.of("x")).orElseThrow());
    assertEquals("--note\u001fx", nul().flagged("x"));
  }

  // ---- point 2: an enum as the key of a map ----

  @Test
  void jx_d9_a_map_keyed_by_an_enum_is_an_object_of_the_names_in_both_hosts() throws Exception {
    assertEquals(Map.of(OptionalApi.Kind.RED, 1L, OptionalApi.Kind.BLUE, 2L), opt().parseKinds(
      "{\"RED\":1,\"BLUE\":2}"));
    assertEquals(Map.of(NullableApi.Kind.RED, 1L, NullableApi.Kind.BLUE, 2L), nul().parseKinds(
      "{\"RED\":1,\"BLUE\":2}"));
    assertEquals(Map.of("RED", 1L), Json.parse(opt().sendKinds(Map.of(OptionalApi.Kind.RED, 1L))));
    assertEquals(Map.of("BLUE", 5L), Json.parse(nul().sendKinds(Map.of(NullableApi.Kind.BLUE, 5L))));
    assertEquals(Map.of(OptionalApi.Kind.BLUE, 7L), opt().echoKinds(Map.of(OptionalApi.Kind.BLUE, 7L)));
    assertEquals(Map.of(NullableApi.Kind.BLUE, 7L), nul().echoKinds(Map.of(NullableApi.Kind.BLUE, 7L)));
  }

  @Test
  void jx_d9_an_unknown_enum_key_is_the_invalid_call_error() throws Exception {
    TengriInvalidCallException ex = assertThrows(TengriInvalidCallException.class, () -> opt().parseKinds(
      "{\"RED\":1,\"GREEN\":2}"));
    assertTrue(ex.getMessage().contains("GREEN"), ex.getMessage());
    assertThrows(TengriInvalidCallException.class, () -> nul().parseKinds("{\"GREEN\":2}"));
  }

  // ---- point 3: any ----

  private static Map<String, Object> envelope(String type, Object value) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("type", type);
    out.put("value", value);
    return out;
  }

  @Test
  void jx_d9_an_any_of_each_class_is_written_as_the_envelope_with_its_tag() throws Exception {
    OptionalApi api = opt();
    assertEquals(envelope("int", 5L), Json.parse(api.sendAny(5L)));
    assertEquals(envelope("float", 1.5d), Json.parse(api.sendAny(1.5d)));
    assertEquals(envelope("bool", true), Json.parse(api.sendAny(true)));
    assertEquals(envelope("text", "t"), Json.parse(api.sendAny("t")));
    assertEquals(envelope("Kind", "BLUE"), Json.parse(api.sendAny(OptionalApi.Kind.BLUE)));
    assertEquals(envelope("Item", Map.of("id", "a", "count", 1L)), Json.parse(api.sendAny(new OptionalApi.Item("a",
      Optional.empty(), Optional.of(1L)))));
    assertEquals(envelope("[any]", List.of(envelope("int", 1L), envelope("text", "x"))), Json.parse(api.sendAny(List.of(
      1L, "x"))));
    assertEquals(envelope("{text: any}", Map.of("k", envelope("bool", true))), Json.parse(api.sendAny(Map.of("k",
      true))));
  }

  @Test
  void jx_d9_an_any_comes_back_the_same_for_each_class() throws Exception {
    OptionalApi api = opt();
    assertEquals(5L, api.echoAny(5L));
    assertEquals(2.5d, api.echoAny(2.5d));
    assertEquals(false, api.echoAny(false));
    assertEquals("t", api.echoAny("t"));
    assertEquals(OptionalApi.Kind.RED, api.echoAny(OptionalApi.Kind.RED));
    assertEquals(new OptionalApi.Item("a", Optional.empty(), Optional.of(3L)), api.echoAny(new OptionalApi.Item("a",
      Optional.empty(), Optional.of(3L))));
    assertEquals(List.of(1L, "x"), api.echoAny(List.of(1L, "x")));
    assertEquals(Map.of(OptionalApi.Kind.RED, 1L), api.parseAny("{\"type\":\"{Kind: int}\",\"value\":{\"RED\":1}}"));
    assertEquals(List.of("a", "b"), api.parseAny("{\"type\":\"[text]\",\"value\":[\"a\",\"b\"]}"));
    assertEquals(List.of(1L, "x"), api.echoAnyList(List.of(1L, "x")));
    NullableApi n = nul();
    assertEquals("t", n.echoAny("t"));
    assertEquals(new NullableApi.Item("a", null, 3L), n.echoAny(new NullableApi.Item("a", null, 3L)));
    assertEquals(List.of(1L, "x"), n.echoAnyList(List.of(1L, "x")));
  }

  @Test
  void jx_d9_an_any_that_is_not_allowed_is_the_invalid_call_error() throws Exception {
    OptionalApi api = opt();
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(new byte[] {1}));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(Path.of("f")));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(7));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(Optional.of("x")));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(new Object()));
    assertThrows(TengriInvalidCallException.class, () -> api.sendAny(List.of(new Object())));
    for (String bad : new String[] {"\"text\"", "{\"type\":\"int\"}", "{\"type\":\"int\",\"value\":\"x\"}",
      "{\"type\":\"any\",\"value\":1}", "{\"type\":\"int?\",\"value\":1}", "{\"type\":\"Nope\",\"value\":1}",
      "{\"type\":\"text\",\"value\":null}", "{\"type\":\"[text]\",\"value\":[1]}", "{\"type\":\"bytes\",\"value\":\"x\"}",
      "{\"type\":\"[\",\"value\":1}"}) {
      assertThrows(TengriInvalidCallException.class, () -> api.parseAny(bad), bad);
    }
  }

  @Test
  void jx_d9_an_any_in_a_record_and_in_a_list_parameter_is_an_envelope() throws Exception {
    OptionalApi api = opt();
    assertEquals(Map.of("value", envelope("int", 3L), "extra", envelope("text", "e")), Json.parse(api.sendBox(
      new OptionalApi.Box(3L, Optional.of("e")))));
    assertEquals(Map.of("value", envelope("text", "v")), Json.parse(api.sendBox(new OptionalApi.Box("v", Optional
      .empty()))));
    assertEquals(new OptionalApi.Box(3L, Optional.empty()), api.echoBox(new OptionalApi.Box(3L, Optional.empty())));
    assertEquals(new OptionalApi.Box(3L, Optional.of("e")), api.echoBox(new OptionalApi.Box(3L, Optional.of("e"))));
  }

  // ---- point 4: overloads ----

  @Test
  void jx_d9_two_overloads_have_their_own_commands_by_the_schema_name() throws Exception {
    assertEquals("text\u001fhello", opt().render("hello"));
    assertEquals("count\u001f4", opt().render(4L));
    assertEquals("text\u001fhello", nul().render("hello"));
    assertEquals("count\u001f4", nul().render(4L));
  }

  @Test
  void jx_d9_a_method_with_no_binding_under_its_schema_name_is_refused() throws Exception {
    Files.writeString(mTemp.resolve("opt.yaml"), "componentId: opt\ncontractId: com.diamondq.tengri.test.ModeApi\njavaInterface: " + OptionalApi.class
      .getName() + "\nbinding:\n  program: {name: java, config: java}\n  methods:\n" + METHODS.replace("    renderCount:",
        "    renderOther:"), StandardCharsets.UTF_8);
    OptionalApi api = opt();
    assertEquals("text\u001fhello", api.render("hello"));
    Exception ex = assertThrows(TengriException.class, () -> api.render(1L));
    assertTrue(ex.getMessage().contains("renderCount"), ex.getMessage());
  }
}
