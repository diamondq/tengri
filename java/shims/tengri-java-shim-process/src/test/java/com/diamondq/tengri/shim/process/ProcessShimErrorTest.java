package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * EX-D7, EX-D9 and JX-D7: the exit codes and the stderr of a call mapped to declared errors, and the failures of the
 * shim itself, against a small helper program that the JDK {@code java} launcher runs ({@link ToolHelper}).
 */
class ProcessShimErrorTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String HELPER = ToolHelper.class.getName();

  private static final String CP = classesDir();

  private static final String TEXT = "result: {encoding: text}";

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mFolder.toString().replace('\\', '/'))));
  }

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  // ---- helpers ----

  private static String args(String mode, String... rest) {
    List<String> items = new ArrayList<>(List.of("-cp", "\"{config.cp}\"", HELPER, mode));
    items.addAll(Arrays.asList(rest));
    return "args: [" + String.join(", ", items) + "]";
  }

  private static String method(String name, String... props) {
    StringBuilder sb = new StringBuilder("    ").append(name).append(":\n");
    for (String prop : props)
      sb.append("      ").append(prop).append('\n');
    return sb.toString();
  }

  private void write(String id, String methods) throws Exception {
    Files.writeString(mFolder.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.Tool\njavaInterface: "
      + ToolApi.class.getName() + "\nbinding:\n  program: {name: java, config: java}\n  methods:\n" + methods,
      StandardCharsets.UTF_8);
  }

  private ToolApi start(String methods, String... configPairs) throws Exception {
    write("tool", methods);
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", CP);
    for (int i = 0; i < configPairs.length; i += 2)
      config.put(configPairs[i], configPairs[i + 1]);
    InstanceRef instance = mShim.start(new ComponentRef("tool", "com.diamondq.tengri.test.Tool"), new ComponentConfig(config));
    return (ToolApi) mShim.resolve(instance);
  }

  /** Asserts that the file is a failing candidate: listed, with a {@code describe} and a {@code start} that fail (JX-D13). */
  private void assertFailing(String id, String... reasonParts) throws Exception {
    ComponentRef ref = null;
    for (ComponentRef p : mShim.discover(null).components())
      if (p.componentId().equals(id)) ref = p;
    assertTrue(ref != null, "listed: " + id);
    final ComponentRef found = ref;
    com.diamondq.tengri.shim.ComponentFailedException described = assertThrows(
      com.diamondq.tengri.shim.ComponentFailedException.class, () -> mShim.describe(found));
    com.diamondq.tengri.shim.ComponentFailedException started = assertThrows(
      com.diamondq.tengri.shim.ComponentFailedException.class, () -> mShim.start(found, new ComponentConfig(Map.of())));
    for (com.diamondq.tengri.shim.ComponentFailedException ex : List.of(described, started)) {
      assertEquals(id, ex.componentId());
      assertTrue(ex.reason().contains(id + ".yaml"), ex.reason());
      for (String part : reasonParts)
        assertTrue(ex.reason().contains(part), ex.reason());
    }
  }

  /** Whether the file is listed and a usable component: a broken file is listed, and its {@code describe} fails (EO-D47). */
  private boolean loads(String id) throws Exception {
    for (ComponentRef p : mShim.discover(null).components()) {
      if (!p.componentId().equals(id)) continue;
      try {
        mShim.describe(p);
        return true;
      }
      catch (com.diamondq.tengri.shim.ComponentFailedException ex) {
        return false;
      }
    }
    return false;
  }

  private static String fail(String code, String stderr) {
    return args("fail", "\"" + code + "\"", "\"" + stderr + "\"");
  }

  // ---- EX-D7 point 1: exitCodes ----

  @Test
  void ex_d7_a_mapped_exit_code_gives_the_declared_error_with_stderr_as_the_message_of_its_cause() throws Exception {
    ToolApi api = start(method("failing", fail("7", "boom text"), "exitCodes: {errors: {7: BadInput}}", TEXT));
    BadInputException ex = assertThrows(BadInputException.class, api::failing);
    assertEquals("boom text", ex.getMessage());
    ProcessShimFailureException cause = assertInstanceOf(ProcessShimFailureException.class, ex.getCause());
    assertEquals(7, cause.exitCode());
    assertEquals("boom text", cause.getMessage());
  }

  @Test
  void ex_d7_the_ok_list_defaults_to_zero_and_a_listed_code_is_a_success() throws Exception {
    ToolApi api = start(method("failing", fail("0", ""), "exitCodes: {errors: {0: BadInput}}", TEXT) + method("slow",
      fail("3", ""), "exitCodes: {ok: [0, 3], errors: {3: BadInput}}", TEXT));
    assertEquals("", api.slow());
    assertEquals("", api.failing());
  }

  @Test
  void ex_d7_an_unmapped_exit_code_is_a_shim_failure_with_the_tail_of_stderr() throws Exception {
    ToolApi api = start(method("failing", fail("9", "unmapped reason"), "exitCodes: {errors: {7: BadInput}}", TEXT));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::failing);
    assertEquals(9, ex.exitCode());
    assertEquals("unmapped reason", ex.stderrTail());
    assertTrue(ex.getMessage().contains("unmapped reason"), ex.getMessage());
  }

  @Test
  void ex_d7_the_fields_of_a_declared_error_are_null_or_zero() throws Exception {
    ToolApi api = start(method("detailed", fail("4", "x"), "exitCodes: {errors: {4: Detailed}}", TEXT));
    DetailedException ex = assertThrows(DetailedException.class, api::detailed);
    assertNull(ex.detail());
    assertEquals(0L, ex.code());
  }

  // ---- EX-D7 points 2 and 3: stderr ----

  @Test
  void ex_d7_error_if_nonempty_raises_the_error_after_a_success_only_when_stderr_has_text() throws Exception {
    ToolApi api = start(method("failing", args("stderr", "\"{config.text}\""), "stderr: {policy: error-if-nonempty, "
      + "error: BadInput}", TEXT) + method("slow", args("args", "fine"), "stderr: {policy: error-if-nonempty, error: "
        + "BadInput}", TEXT), "text", "warning here");
    BadInputException ex = assertThrows(BadInputException.class, api::failing);
    assertEquals("warning here", ex.getCause().getMessage());
    assertEquals("fine", api.slow());
  }

  @Test
  void ex_d7_error_if_nonempty_is_not_checked_after_a_failure() throws Exception {
    ToolApi api = start(method("failing", fail("5", "some text"), "exitCodes: {errors: {5: Detailed}}", "stderr: "
      + "{policy: error-if-nonempty, error: BadInput}", TEXT));
    assertThrows(ProcessShimFailureException.class, () -> api.failing());
  }

  @Test
  void ex_d7_a_pattern_is_a_search_and_the_first_match_wins() throws Exception {
    ToolApi api = start(method("failing", fail("5", "the disk full now"), "stderr: {policy: patterns, patterns: ["
      + "{match: \"disk (full|low)\", error: BadInput}, {match: \"disk\", error: Detailed}]}", TEXT));
    assertThrows(BadInputException.class, api::failing);
  }

  @Test
  void ex_d7_a_pattern_wins_over_an_exit_code() throws Exception {
    ToolApi api = start(method("failing", fail("7", "disk full"), "exitCodes: {errors: {7: Detailed}}", "stderr: "
      + "{policy: patterns, patterns: [{match: \"disk full\", error: BadInput}]}", TEXT));
    BadInputException ex = assertThrows(BadInputException.class, api::failing);
    assertEquals(7, ((ProcessShimFailureException) ex.getCause()).exitCode());
  }

  @Test
  void ex_d7_an_exit_code_applies_when_no_pattern_matches() throws Exception {
    ToolApi api = start(method("detailed", fail("7", "other"), "exitCodes: {errors: {7: Detailed}}", "stderr: "
      + "{policy: patterns, patterns: [{match: \"disk full\", error: BadInput}]}", TEXT));
    assertThrows(DetailedException.class, api::detailed);
  }

  @Test
  void ex_d7_a_failure_that_no_pattern_and_no_code_maps_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("failing", fail("8", "other"), "stderr: {policy: patterns, patterns: [{match: "
      + "\"disk full\", error: BadInput}]}", TEXT));
    assertThrows(ProcessShimFailureException.class, api::failing);
  }

  @Test
  void ex_d7_patterns_are_not_checked_after_a_success() throws Exception {
    ToolApi api = start(method("slow", args("stderr", "\"disk full\""), "stderr: {policy: patterns, patterns: [{match: "
      + "\"disk full\", error: BadInput}]}", TEXT));
    assertEquals("", api.slow());
  }

  @Test
  void ex_d7_a_warning_on_a_success_under_ignore_is_no_error() throws Exception {
    ToolApi api = start(method("slow", args("stderr", "\"a warning\""), TEXT) + method("failing", args("stderr",
      "\"a warning\""), "stderr: {policy: ignore}", TEXT));
    assertEquals("", api.slow());
    assertEquals("", api.failing());
  }

  // ---- EX-D7 point 4 and JX-D3 point 3: the failures of the shim ----

  @Test
  void ex_d7_a_launch_failure_is_a_shim_failure() throws Exception {
    // The program must exist (the shim checks it at start) but must not launch. On Windows a text file named .exe does
    // not. On Linux a plain text file is run through /bin/sh (exit code 127, not a launch failure), but a script whose
    // interpreter does not exist is refused by the kernel.
    Path fake = mTemp.resolve(CommandRunner.isWindows() ? "fake.exe" : "fake");
    Files.writeString(fake, CommandRunner.isWindows() ? "not a program" : "#!/nonexistent/interpreter\n",
      StandardCharsets.UTF_8);
    assertTrue(fake.toFile().setExecutable(true));
    ToolApi api = start(method("failing", args("args", "x"), TEXT), "java", fake.toString());
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::failing);
    assertNull(ex.exitCode());
    assertTrue(ex.getMessage().contains("could not be launched"), ex.getMessage());
  }

  @Test
  void ex_d7_a_timeout_is_a_shim_failure_with_the_tail_of_stderr() throws Exception {
    ToolApi api = start(method("slow", args("stderrSleep", "\"still working\""), "timeoutSeconds: 2",
      "exitCodes: {errors: {0: BadInput}}", TEXT));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::slow);
    assertTrue(ex.getMessage().contains("2 seconds"), ex.getMessage());
    assertTrue(ex.getMessage().contains("still working"), ex.getMessage());
  }

  @Test
  void ex_d7_a_missing_result_file_is_a_shim_failure_with_the_tail_of_stderr() throws Exception {
    ToolApi api = start(method("fileText", args("stderr", "\"no file written\""), "result: {encoding: file, path: "
      + "\"{tempDir}/none.txt\", as: text}"));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::fileText);
    assertTrue(ex.getMessage().contains("did not write"), ex.getMessage());
    assertTrue(ex.getMessage().contains("no file written"), ex.getMessage());
  }

  @Test
  void ex_d7_the_health_timeout_is_ten_seconds_by_default() {
    assertEquals(10, ProcessShim.DEFAULT_HEALTH_TIMEOUT_SECONDS);
  }

  // ---- EX-D9: the file is checked when it is loaded ----

  @Test
  void ex_d9_error_if_nonempty_needs_an_error_and_another_policy_allows_none() throws Exception {
    write("noerror", method("failing", args("args", "x"), "stderr: {policy: error-if-nonempty}"));
    write("extra", method("failing", args("args", "x"), "stderr: {policy: ignore, error: BadInput}"));
    write("extra2", method("failing", args("args", "x"), "stderr: {policy: patterns, patterns: [], error: BadInput}"));
    write("good", method("failing", args("args", "x"), "stderr: {policy: error-if-nonempty, error: BadInput}"));
    for (String id : List.of("noerror", "extra", "extra2"))
      assertFailing(id);
    assertTrue(loads("good"));
  }

  @Test
  void ex_d9_a_match_that_is_not_portable_is_a_failing_candidate() throws Exception {
    List<String> bad = List.of("(unclosed", "(?<=a)b", "(?<!a)b", "(a)\\1", "(?>a+)b", "a++", "a*+", "a?+",
      "a{2,3}+", "(?<n>a)\\k<n>");
    int i = 0;
    for (String regex : bad)
      write("bad" + i++, method("failing", args("args", "x"), "stderr: {policy: patterns, patterns: [{match: '" + regex
        + "', error: BadInput}]}"));
    write("good", method("failing", args("args", "x"), "stderr: {policy: patterns, patterns: [{match: 'a+?b|[+]+\\+|"
      + "(?:x)+|(?i)y{2}|(?<n>z)', error: BadInput}]}"));
    for (int k = 0; k < bad.size(); k++)
      assertFailing("bad" + k);
    assertTrue(loads("good"));
  }

  @Test
  void ex_d9_a_malformed_stderr_or_exit_codes_is_a_failing_candidate() throws Exception {
    write("policy", method("failing", args("args", "x"), "stderr: {policy: shout}"));
    write("nomatch", method("failing", args("args", "x"), "stderr: {policy: patterns, patterns: [{error: BadInput}]}"));
    write("nopatterns", method("failing", args("args", "x"), "stderr: {policy: patterns}"));
    write("badcode", method("failing", args("args", "x"), "exitCodes: {errors: {seven: BadInput}}"));
    write("badname", method("failing", args("args", "x"), "exitCodes: {errors: {7: [BadInput]}}"));
    for (String id : List.of("policy", "nomatch", "nopatterns", "badcode", "badname"))
      assertFailing(id);
  }

  // ---- JX-D7: the error classes ----

  @Test
  void jx_d7_an_error_the_method_does_not_declare_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("undeclared", fail("7", "boom"), "exitCodes: {errors: {7: BadInput}}", TEXT));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::undeclared);
    assertEquals(7, ex.exitCode());
    assertTrue(ex.getMessage().contains("does not declare"), ex.getMessage());
  }

  // ---- EX-D10, JX-D10: the message, the cause and the family ----

  private static final String JSON = "{\"detail\": \"d1\", \"code\": 5, \"text\": \"The clip is silent\", "
    + "\"info\": {\"reason\": \"too quiet\", \"n\": 3}}";

  private ToolApi failWith(String entry, String stderr) throws Exception {
    return start(method("detailed", args("fail", "\"7\"", "\"{config.text}\""), "exitCodes: {errors: {7: " + entry
      + "}}", TEXT), "text", stderr);
  }

  @Test
  void ex_d10_a_bare_name_gives_stderr_as_the_message_and_reads_the_fields_from_json() throws Exception {
    ToolApi api = failWith("Detailed", JSON);
    DetailedException ex = assertThrows(DetailedException.class, api::detailed);
    assertEquals(JSON, ex.getMessage());
    assertEquals("d1", ex.detail());
    assertEquals(5L, ex.code());
    ProcessShimFailureException cause = assertInstanceOf(ProcessShimFailureException.class, ex.getCause());
    assertEquals(7, cause.exitCode());
  }

  @Test
  void ex_d10_an_object_with_a_message_path_gives_the_text_at_the_path() throws Exception {
    DetailedException ex = assertThrows(DetailedException.class, failWith("{error: Detailed, message: text}",
      JSON)::detailed);
    assertEquals("The clip is silent", ex.getMessage());
    assertEquals("d1", ex.detail());
    DetailedException nested = assertThrows(DetailedException.class, failWith("{error: Detailed, message: "
      + "info.reason}", JSON)::detailed);
    assertEquals("too quiet", nested.getMessage());
  }

  @Test
  void ex_d10_a_message_path_that_is_missing_or_not_text_gives_the_declared_message() throws Exception {
    DetailedException missing = assertThrows(DetailedException.class, failWith("{error: Detailed, message: "
      + "nothing.here}", JSON)::detailed);
    assertEquals(DetailedException.MESSAGE, missing.getMessage());
    DetailedException notText = assertThrows(DetailedException.class, failWith("{error: Detailed, message: info.n}",
      JSON)::detailed);
    assertEquals(DetailedException.MESSAGE, notText.getMessage());
    assertEquals("d1", notText.detail());
  }

  @Test
  void ex_d10_stderr_that_is_not_json_gives_the_declared_message_for_a_path_and_null_fields() throws Exception {
    DetailedException ex = assertThrows(DetailedException.class, failWith("{error: Detailed, message: text}",
      "plain words")::detailed);
    assertEquals(DetailedException.MESSAGE, ex.getMessage());
    assertNull(ex.detail());
    assertEquals(0L, ex.code());
    assertEquals("plain words", ex.getCause().getMessage());
  }

  @Test
  void ex_d10_a_pattern_may_have_a_message_path() throws Exception {
    ToolApi api = start(method("detailed", args("fail", "\"7\"", "\"{config.text}\""), "stderr: {policy: patterns, "
      + "patterns: [{match: \"silent\", error: Detailed, message: text}]}", TEXT), "text", JSON);
    DetailedException ex = assertThrows(DetailedException.class, api::detailed);
    assertEquals("The clip is silent", ex.getMessage());
    assertEquals(5L, ex.code());
  }

  private ToolApi succeedWith(String stderrEntry, String stderr) throws Exception {
    return start(method("detailed", args("stderr", "\"{config.text}\""), "stderr: {policy: error-if-nonempty, error: "
      + "Detailed" + stderrEntry + "}", TEXT), "text", stderr);
  }

  @Test
  void ex_d13_error_if_nonempty_with_a_message_path_gives_the_text_at_the_path() throws Exception {
    DetailedException ex = assertThrows(DetailedException.class, succeedWith(", message: text", JSON)::detailed);
    assertEquals("The clip is silent", ex.getMessage());
    assertEquals("d1", ex.detail());
    DetailedException nested = assertThrows(DetailedException.class, succeedWith(", message: info.reason", JSON)::detailed);
    assertEquals("too quiet", nested.getMessage());
  }

  @Test
  void ex_d13_a_stderr_that_is_not_json_or_a_missing_path_gives_the_declared_message() throws Exception {
    DetailedException plain = assertThrows(DetailedException.class, succeedWith(", message: text",
      "plain words")::detailed);
    assertEquals(DetailedException.MESSAGE, plain.getMessage());
    DetailedException missing = assertThrows(DetailedException.class, succeedWith(", message: nothing.here",
      JSON)::detailed);
    assertEquals(DetailedException.MESSAGE, missing.getMessage());
  }

  @Test
  void ex_d13_no_message_gives_stderr_as_before() throws Exception {
    DetailedException ex = assertThrows(DetailedException.class, succeedWith("", JSON)::detailed);
    assertEquals(JSON, ex.getMessage());
  }

  @Test
  void ex_d13_an_invalid_path_or_a_message_with_another_policy_is_a_failing_candidate() throws Exception {
    write("badpath", method("failing", args("args", "x"), "stderr: {policy: error-if-nonempty, error: BadInput, "
      + "message: [a]}"));
    write("ignore", method("failing", args("args", "x"), "stderr: {policy: ignore, message: a}"));
    write("patterns", method("failing", args("args", "x"), "stderr: {policy: patterns, patterns: [], message: a}"));
    write("good", method("failing", args("args", "x"), "stderr: {policy: error-if-nonempty, error: BadInput, "
      + "message: a.b}"));
    for (String id : List.of("badpath", "ignore", "patterns"))
      assertFailing(id);
    assertTrue(loads("good"));
  }

  @Test
  void ex_d10_a_message_that_is_not_a_dotted_path_or_an_unknown_key_is_a_failing_candidate() throws Exception {
    write("badpath", method("failing", args("args", "x"), "exitCodes: {errors: {7: {error: BadInput, message: [a]}}}"));
    write("badkey", method("failing", args("args", "x"), "exitCodes: {errors: {7: {error: BadInput, other: a}}}"));
    write("noname", method("failing", args("args", "x"), "exitCodes: {errors: {7: {message: a}}}"));
    write("badpatternpath", method("failing", args("args", "x"), "stderr: {policy: patterns, patterns: [{match: a, "
      + "error: BadInput, message: 5}]}"));
    write("good", method("failing", args("args", "x"), "exitCodes: {errors: {7: {error: BadInput, message: a.b}}}"));
    for (String id : List.of("badpath", "badkey", "noname", "badpatternpath"))
      assertFailing(id);
    assertTrue(loads("good"));
  }

  @Test
  void jx_d10_a_subclass_of_a_listed_error_is_accepted_and_made_with_its_message_and_cause() throws Exception {
    ToolApi api = start(method("family", args("fail", "\"7\"", "\"{config.text}\""), "exitCodes: {errors: {7: "
      + "{error: SubDetailed, message: text}}}", TEXT), "text", JSON);
    SubDetailedException ex = assertThrows(SubDetailedException.class, api::family);
    assertEquals("The clip is silent", ex.getMessage());
    assertEquals("d1", ex.detail());
    assertEquals(5L, ex.code());
    assertInstanceOf(ProcessShimFailureException.class, ex.getCause());
  }

  @Test
  void jx_d10_an_error_without_a_constructor_with_a_message_and_a_cause_cannot_be_made() throws Exception {
    ToolApi api = start(method("oldStyle", fail("7", "boom"), "exitCodes: {errors: {7: OldStyle}}", TEXT));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::oldStyle);
    assertEquals(7, ex.exitCode());
    assertTrue(ex.getMessage().contains("cannot be made"), ex.getMessage());
  }

  @Test
  void jx_d10_a_program_that_writes_a_detail_to_stderr_raises_the_error_with_that_sentence() throws Exception {
    ToolApi api = failWith("{error: Detailed, message: detail}", "{\"detail\": \"The clip is silent\"}");
    DetailedException ex = assertThrows(DetailedException.class, api::detailed);
    assertEquals("The clip is silent", ex.getMessage());
  }

  @Test
  void jx_d7_an_error_class_that_does_not_exist_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("failing", fail("7", "boom"), "exitCodes: {errors: {7: NoSuchThing}}", TEXT));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::failing);
    assertEquals(7, ex.exitCode());
    assertTrue(ex.getMessage().contains("NoSuchThing"), ex.getMessage());
  }
}
