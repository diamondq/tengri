package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentNotFoundException;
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
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * EX-D2, EX-D5, EX-D6 and JX-D3: the calls of a method through the proxy of {@code resolve}, against a small helper
 * program that the JDK {@code java} launcher runs ({@link ToolHelper}).
 */
class ProcessShimCallTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String HELPER = ToolHelper.class.getName();

  private static final String CP = classesDir();

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  private InstanceRef mInstance;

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

  /** The args line of a method that runs the helper in a mode, then the raw YAML items. */
  private static String args(String mode, String... rest) {
    List<String> items = new ArrayList<>(List.of("-cp", "\"{config.cp}\"", HELPER, mode));
    items.addAll(Arrays.asList(rest));
    return "args: [" + String.join(", ", items) + "]";
  }

  /** A method of the binding with its properties. */
  private static String method(String name, String... props) {
    StringBuilder sb = new StringBuilder("    ").append(name).append(":\n");
    for (String prop : props)
      sb.append("      ").append(prop).append('\n');
    return sb.toString();
  }

  private void write(String id, String contractName, String methods) throws Exception {
    Files.writeString(mFolder.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.Tool\n" + contractName
      + "binding:\n  program: {name: java, config: java}\n  methods:\n" + methods, StandardCharsets.UTF_8);
  }

  private static String javaInterface() {
    return "javaInterface: " + ToolApi.class.getName() + "\n";
  }

  private ToolApi start(String methods, String... configPairs) throws Exception {
    write("tool", javaInterface(), methods);
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", CP);
    for (int i = 0; i < configPairs.length; i += 2)
      config.put(configPairs[i], configPairs[i + 1]);
    mInstance = mShim.start(new ComponentRef("tool", "com.diamondq.tengri.test.Tool"), new ComponentConfig(config));
    return (ToolApi) mShim.resolve(mInstance);
  }

  private static List<String> split(String printed) {
    return printed.isEmpty() ? List.of() : List.of(printed.split("\u001f", -1));
  }

  /** Whether the file is listed and a usable component: a broken file is listed, and its {@code describe} fails (EO-D47). */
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

  private static Map<String, String> envOf(String printed) {
    Map<String, String> env = new LinkedHashMap<>();
    for (String line : printed.split("\n")) {
      int eq = line.indexOf('=');
      if (eq > 0) env.put(line.substring(0, eq), line.substring(eq + 1));
    }
    return env;
  }

  // ---- EX-D5: arguments, groups and placeholders ----

  private static final String TEXT = "result: {encoding: text}";

  private static final String RUN = method("run", args("args", "\"{first}\"", "\"--second={second}\"",
    "{when: flag, args: [--flag, \"{second}\"]}", "{unless: flag, args: [--noflag]}",
    "{when: number, args: [--number, \"{number}\"]}", "\"{{.Field}}\"", "'{\"a\":1}'"), TEXT);

  @Test
  void ex_d5_each_argument_form_and_group_is_built() throws Exception {
    ToolApi api = start(RUN);
    assertEquals(List.of("one", "--second=two", "--flag", "two", "--number", "5", "{{.Field}}", "{\"a\":1}"), split(api
      .run("one", "two", true, 5L)));
    assertEquals(List.of("one", "--second=two", "--noflag", "{{.Field}}", "{\"a\":1}"), split(api.run("one", "two",
      null, null)));
    assertEquals(List.of("one", "--second=two", "--noflag", "--number", "0", "{{.Field}}", "{\"a\":1}"), split(api.run(
      "one", "two", false, 0L)));
  }

  @Test
  void jx_d3_a_parameter_with_spaces_quotes_and_dashes_stays_one_argument() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{value}\"", "end"), TEXT));
    for (String value : List.of("a b  c", "say \"hi\" and 'bye'", "--", "-- --flag", "--x=y z", "*.txt $HOME %PATH%",
      "line1 & line2 | x > y", "")) {
      assertEquals(List.of(value, "end"), split(api.ids(value)), value);
    }
  }

  @Test
  void ex_d5_placeholders_of_config_the_temp_dir_and_the_allocated_ids() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{config.label}-{value}\"", "\"{tempDir}\"", "\"{callId}\"",
      "\"{instanceId}\""), TEXT), "label", "L");
    List<String> first = split(api.ids("v"));
    List<String> second = split(api.ids("v"));
    assertEquals("L-v", first.get(0));
    assertTrue(first.get(1).contains("tengri-call-"));
    assertFalse(Files.exists(Path.of(first.get(1))), "the temporary directory is deleted");
    assertTrue(Pattern.matches("[a-z0-9-]+", first.get(2)));
    assertNotEquals(first.get(2), second.get(2));
    assertEquals(mInstance.instanceId(), first.get(3));
    assertNotEquals(first.get(1), second.get(1));
  }

  @Test
  void ex_d5_a_placeholder_of_an_optional_parameter_outside_a_group_is_a_failing_candidate() throws Exception {
    // a Boolean and a Long are only made for an optional value
    write("opt1", javaInterface(), method("run", args("args", "\"{flag}\"")));
    write("opt2", javaInterface(), method("run", args("args", "\"--n={number}\"")));
    // a parameter that a group names can be absent, so a plain use of it is the same fault
    write("opt3", javaInterface(), method("ids", args("args", "{when: value, args: [--v]}", "\"{value}\"")));
    // inside a group of another optional parameter
    write("opt4", javaInterface(), method("run", args("args", "{when: flag, args: [\"{number}\"]}")));
    // inside an unless group of its own parameter
    write("opt5", javaInterface(), method("run", args("args", "{unless: flag, args: [\"{flag}\"]}")));
    write("good", javaInterface(), method("run", args("args", "{when: flag, args: [\"{first}\"]}", "{when: number, "
      + "args: [\"{number}\"]}")));
    for (String id : List.of("opt1", "opt2", "opt3", "opt4", "opt5"))
      assertFailing(id, "optional");
    assertTrue(loads("good"));
  }

  @Test
  void ex_d5_other_binding_errors_found_at_load_are_failing_candidates() throws Exception {
    write("unknown", javaInterface(), method("ids", args("args", "\"{nope}\"")));
    write("port", javaInterface(), method("ids", args("args", "\"{port}\"")));
    write("group", javaInterface(), method("ids", args("args", "{when: nope, args: [x]}")));
    write("both", javaInterface(), method("ids", args("args", "{when: value, unless: value, args: [x]}")));
    write("number", javaInterface(), method("ids", args("args", "5")));
    write("envname", javaInterface(), method("ids", args("args"), "env: {\"{value}\": x}"));
    write("badstdin", javaInterface(), method("ids", args("args"), "stdin: {encoding: smoke}"));
    write("badresult", javaInterface(), method("ids", args("args"), "result: {encoding: file, path: x, as: tape}"));
    write("badlimit", javaInterface(), method("ids", args("args"), "timeoutSeconds: 0"));
    write("fine", javaInterface(), method("ids", args("args", "\"{value}\"")));
    for (String id : List.of("unknown", "port", "group", "both", "number", "envname", "badstdin", "badresult",
      "badlimit"))
      assertFailing(id);
    assertTrue(loads("fine"));
  }

  @Test
  void ex_d5_a_file_without_a_java_contract_is_checked_by_its_shape_only() throws Exception {
    write("nointerface", "", method("anything", args("args", "\"{whatever}\"")));
    assertTrue(loads("nointerface"));
  }

  // ---- EX-D5 point 4 and EX-D2 point 2: env ----

  private static final String ENV = method("env", args("env"), "env: {FOO: bar, FROM_PARAM: \"{param}\", SECRET: "
    + "\"x-{config.token}\"}", TEXT);

  @Test
  void ex_d2_the_child_gets_a_minimal_environment_and_the_entries_of_env() throws Exception {
    ToolApi api = start(ENV, "token", "t0k");
    Map<String, String> env = envOf(api.env("pv"));
    assertEquals("bar", env.get("FOO"));
    assertEquals("pv", env.get("FROM_PARAM"));
    assertEquals("x-t0k", env.get("SECRET"));
    for (String name : env.keySet()) {
      String upper = name.toUpperCase();
      assertFalse(upper.equals("PATH") || upper.equals("HOME") || upper.equals("USERPROFILE") || upper.equals(
        "JAVA_HOME") || upper.equals("APPDATA"), "the host environment leaked: " + name);
    }
    assertTrue(env.size() <= 12, "a minimal environment: " + env.keySet());
  }

  @Test
  void ex_d5_an_env_entry_of_an_absent_parameter_is_left_out() throws Exception {
    ToolApi api = start(ENV, "token", "t");
    Map<String, String> env = envOf(api.env(null));
    assertFalse(env.containsKey("FROM_PARAM"));
    assertEquals("bar", env.get("FOO"));
  }

  @Test
  void ex_d2_only_an_explicit_setting_inherits_the_path() throws Exception {
    ToolApi api = start(ENV, "token", "t", "inheritPath", "true");
    boolean hasPath = envOf(api.env("x")).keySet().stream().anyMatch(n -> n.equalsIgnoreCase("PATH"));
    assertEquals(System.getenv("PATH") != null || System.getenv("Path") != null, hasPath);
  }

  // ---- EX-D2 point 3: the working directory ----

  private static final String DIRS = method("dirs", args("cwd"), TEXT);

  @Test
  void ex_d2_with_no_cwd_each_call_has_a_fresh_temporary_directory_that_is_deleted() throws Exception {
    ToolApi api = start(DIRS);
    String first = api.dirs();
    String second = api.dirs();
    assertNotEquals(first, second);
    assertNotEquals(Path.of("").toAbsolutePath().toRealPath().toString(), first, "never the host's directory");
    assertTrue(Path.of(first).getFileName().toString().startsWith("tengri-call-"));
    assertFalse(Files.exists(Path.of(first)));
    assertFalse(Files.exists(Path.of(second)));
  }

  @Test
  void ex_d2_the_work_dir_of_the_instance_is_the_cwd_and_is_kept() throws Exception {
    Path work = Files.createDirectory(mTemp.resolve("work"));
    ToolApi api = start(DIRS, "workDir", work.toString());
    assertEquals(work.toRealPath().toString(), api.dirs());
    assertTrue(Files.isDirectory(work));
  }

  @Test
  void ex_d2_the_cwd_of_the_binding_wins_over_the_work_dir() throws Exception {
    Path work = Files.createDirectory(mTemp.resolve("work"));
    Path other = Files.createDirectory(mTemp.resolve("other"));
    ToolApi api = start(method("dirs", args("cwd"), "cwd: \"{config.dir}\"", TEXT), "workDir", work.toString(), "dir",
      other.toString());
    assertEquals(other.toRealPath().toString(), api.dirs());
    assertTrue(Files.isDirectory(other));
  }

  @Test
  void ex_d2_a_cwd_that_is_not_a_folder_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("dirs", args("cwd"), "cwd: \"{config.dir}\"", TEXT), "dir", mTemp.resolve("missing")
      .toString());
    assertThrows(ProcessShimFailureException.class, api::dirs);
  }

  @Test
  void ex_d2_a_cwd_from_a_parameter_is_a_failing_candidate() throws Exception {
    write("paramcwd", javaInterface(), method("ids", args("args"), "cwd: \"{value}\""));
    assertFalse(loads("paramcwd"));
    assertFailing("paramcwd", "cwdFromParameter");
  }

  // ---- JX-D6: cwdFromParameter ----

  @Test
  void jx_d6_with_the_opt_in_the_cwd_comes_from_a_parameter() throws Exception {
    Path work = Files.createDirectory(mTemp.resolve("fromparam"));
    ToolApi api = start(method("ids", args("cwd"), "cwd: \"{value}\"", "cwdFromParameter: true", TEXT));
    assertEquals(work.toRealPath().toString(), api.ids(work.toString()));
    assertTrue(Files.isDirectory(work));
  }

  @Test
  void jx_d6_without_the_opt_in_the_file_is_a_failing_candidate() throws Exception {
    write("noopt", javaInterface(), method("ids", args("cwd"), "cwd: \"{value}\""));
    assertFailing("noopt", "cwdFromParameter");
    write("nooptfalse", javaInterface(), method("ids", args("cwd"), "cwd: \"{value}\"", "cwdFromParameter: false"));
    assertFailing("nooptfalse", "cwdFromParameter");
  }

  @Test
  void jx_d6_the_key_must_be_a_boolean() throws Exception {
    write("text", javaInterface(), method("ids", args("cwd"), "cwd: \"{value}\"", "cwdFromParameter: \"true\""));
    assertFalse(loads("text"));
    write("nocwd", javaInterface(), method("ids", args("cwd"), "cwdFromParameter: 1"));
    assertFalse(loads("nocwd"));
  }

  @Test
  void jx_d6_a_relative_or_missing_directory_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("ids", args("cwd"), "cwd: \"{value}\"", "cwdFromParameter: true", TEXT));
    assertThrows(ProcessShimFailureException.class, () -> api.ids("relative/dir"));
    assertThrows(ProcessShimFailureException.class, () -> api.ids(mTemp.resolve("missing").toString()));
  }

  @Test
  void jx_d6_an_absent_parameter_is_a_call_error() throws Exception {
    ToolApi api = start(method("ids", args("cwd"), "cwd: \"{value}\"", "cwdFromParameter: true", TEXT));
    assertThrows(TengriInvalidCallException.class, () -> api.ids(null));
  }

  // ---- EX-D6 point 1: stdin ----

  @Test
  void ex_d6_stdin_bytes_are_sent_as_they_are() throws Exception {
    ToolApi api = start(method("bytes", args("cat"), "stdin: {encoding: bytes, param: data}", "result: {encoding: "
      + "bytes}"));
    byte[] all = new byte[256];
    for (int i = 0; i < all.length; i++)
      all[i] = (byte) i;
    assertArrayEquals(all, api.bytes(all));
    assertArrayEquals(new byte[0], api.bytes(new byte[0]));
  }

  @Test
  void ex_d6_stdin_text_is_sent_in_utf8() throws Exception {
    ToolApi api = start(method("text", args("cat"), "stdin: {encoding: text, param: text}", "result: {encoding: text}"));
    assertEquals("héllo wörld €", api.text("héllo wörld €"));
  }

  @Test
  void ex_d6_stdin_json_of_a_param_is_written_whole() throws Exception {
    ToolApi api = start(method("doc", args("cat"), "stdin: {encoding: json, param: doc}", "result: {encoding: json}"));
    assertEquals(new ToolApi.Doc("n \"q\"", 7), api.doc(new ToolApi.Doc("n \"q\"", 7)));
  }

  @Test
  void ex_d6_stdin_json_fields_keep_the_type_of_a_whole_placeholder() throws Exception {
    ToolApi api = start(method("fields", args("cat"), "stdin: {encoding: json, fields: {name: \"{name}\", count: "
      + "\"{count}\", note: \"{note}\", label: \"L-{name}\", fixed: 5, nested: {n: \"{name}\"}}}", "result: "
        + "{encoding: text}"));
    assertEquals("{\"name\":\"a\",\"count\":4,\"note\":\"hi\",\"label\":\"L-a\",\"fixed\":5,\"nested\":{\"n\":\"a\"}}",
      api.fields("a", 4, "hi"));
    assertEquals("{\"name\":\"a\",\"count\":4,\"label\":\"L-a\",\"fixed\":5,\"nested\":{\"n\":\"a\"}}", api.fields("a",
      4, null));
  }

  @Test
  void ex_d6_the_default_stdin_is_none_and_the_stream_is_closed() throws Exception {
    ToolApi api = start(method("text", args("cat"), "result: {encoding: text}"));
    assertEquals("", api.text("ignored"));
  }

  @Test
  void ex_d6_stdin_is_written_in_a_thread_so_that_a_full_stdout_does_not_deadlock() throws Exception {
    ToolApi api = start(method("text", args("bigecho"), "stdin: {encoding: text, param: text}", "timeoutSeconds: 60",
      "result: {encoding: text}"));
    String big = "y".repeat(1_000_000);
    String result = api.text(big);
    assertEquals(1_000_000 + "|1000000".length(), result.length());
    assertTrue(result.endsWith("|1000000"));
  }

  // ---- EX-D6 points 2 to 4: the result ----

  @Test
  void ex_d6_the_result_encodings_text_json_bytes_and_none() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{value}\""), "result: {encoding: text}") + method("whole", args(
      "json"), "result: {encoding: json}") + method("count", args("json"), "result: {encoding: json, path: a.b}")
      + method("bytes", args("cat"), "stdin: {encoding: bytes, param: data}", "result: {encoding: bytes}") + method(
        "nothing", args("json"), "result: {encoding: none}"));
    assertEquals("a b", api.ids("a b"));
    assertEquals(new ToolApi.Doc("x", 3), api.whole());
    assertEquals(5L, api.count());
    assertArrayEquals(new byte[] {1, 2, 3}, api.bytes(new byte[] {1, 2, 3}));
    api.nothing();
  }

  @Test
  void ex_d6_a_json_output_that_does_not_fit_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("whole", args("args", "plain"), "result: {encoding: json}"));
    assertThrows(ProcessShimFailureException.class, api::whole);
  }

  @Test
  void ex_d6_a_file_result_is_read_as_text_bytes_or_json_before_the_temp_dir_is_deleted() throws Exception {
    ToolApi api = start(method("fileText", args("write", "\"{tempDir}/out.txt\"", "hello"), "result: {encoding: "
      + "file, path: \"{tempDir}/out.txt\", as: text}") + method("fileBytes", args("writeBytes",
        "\"{tempDir}/out.bin\""), "result: {encoding: file, path: \"{tempDir}/out.bin\", as: bytes}") + method(
          "fileDoc", args("write", "\"{tempDir}/out.json\"", "'{\"name\":\"f\",\"count\":9}'"), "result: {encoding: "
            + "file, path: \"{tempDir}/out.json\", as: json}"));
    assertEquals("hello", api.fileText());
    byte[] all = new byte[256];
    for (int i = 0; i < all.length; i++)
      all[i] = (byte) i;
    assertArrayEquals(all, api.fileBytes());
    assertEquals(new ToolApi.Doc("f", 9), api.fileDoc());
  }

  @Test
  void ex_d6_a_relative_file_path_resolves_against_the_cwd_and_the_cwd_is_allowed() throws Exception {
    Path work = Files.createDirectory(mTemp.resolve("work"));
    ToolApi api = start(method("fileText", args("write", "rel.txt", "inside"), "result: {encoding: file, path: "
      + "rel.txt, as: text}"), "workDir", work.toString());
    assertEquals("inside", api.fileText());
    assertEquals("inside", Files.readString(work.resolve("rel.txt")));
  }

  @Test
  void ex_d6_a_file_path_that_leaves_the_temp_dir_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("fileText", args("args", "x"), "result: {encoding: file, path: "
      + "\"{tempDir}/../outside.txt\", as: text}"));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::fileText);
    assertTrue(ex.getMessage().contains("outside"), ex.getMessage());
    api = start(method("fileText", args("args", "x"), "result: {encoding: file, path: \"{config.elsewhere}\", as: "
      + "text}"), "elsewhere", Files.writeString(mTemp.resolve("elsewhere.txt"), "e").toString());
    ProcessShimFailureException other = assertThrows(ProcessShimFailureException.class, api::fileText);
    assertTrue(other.getMessage().contains("outside"), other.getMessage());
  }

  @Test
  void ex_d6_a_link_that_leaves_the_temp_dir_is_a_shim_failure() throws Exception {
    Path target = Files.writeString(mTemp.resolve("secret.txt"), "secret");
    try {
      Files.createSymbolicLink(mTemp.resolve("probe"), target);
    }
    catch (Exception ex) {
      Assumptions.abort("symbolic links are not allowed here: " + ex);
    }
    ToolApi api = start(method("fileText", args("link", "\"{tempDir}/l.txt\"", "\"{config.target}\""), "result: "
      + "{encoding: file, path: \"{tempDir}/l.txt\", as: text}"), "target", target.toString());
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::fileText);
    assertTrue(ex.getMessage().contains("link"), ex.getMessage());
  }

  @Test
  void ex_d6_a_missing_file_is_a_shim_failure_with_the_path_and_the_stderr_tail() throws Exception {
    ToolApi api = start(method("fileText", args("stderr", "oops-tail"), "result: {encoding: file, path: "
      + "\"{tempDir}/nothing.txt\", as: text}"));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::fileText);
    assertTrue(ex.getMessage().contains("nothing.txt"), ex.getMessage());
    assertTrue(ex.getMessage().contains("oops-tail"), ex.getMessage());
    assertEquals("oops-tail", ex.stderrTail());
  }

  @Test
  void ex_d6_a_file_reference_passes_through_as_a_path_and_a_relative_one_resolves_against_the_cwd() throws Exception {
    Path work = Files.createDirectory(mTemp.resolve("work"));
    ToolApi api = start(method("withFile", args("args", "\"{file}\""), "result: {encoding: text}"), "workDir", work
      .toString());
    assertEquals(work.resolve("rel.txt").toString(), api.withFile(Path.of("rel.txt")));
    Path absolute = mTemp.resolve("abs.txt").toAbsolutePath();
    assertEquals(absolute.toString(), api.withFile(absolute));
  }

  // ---- EX-D5 point 5: the limits ----

  private static boolean waitDead(long pid) throws InterruptedException {
    for (int i = 0; i < 100; i++) {
      Optional<ProcessHandle> h = ProcessHandle.of(pid);
      if (h.isEmpty() || !h.get().isAlive()) return true;
      Thread.sleep(100);
    }
    return false;
  }

  @Test
  void ex_d5_a_timeout_kills_the_process_tree_and_is_a_shim_failure() throws Exception {
    Path pidFile = mTemp.resolve("child.pid");
    ToolApi api = start(method("hang", args("spawn", "\"{config.pidfile}\""), "timeoutSeconds: 3"), "pidfile", pidFile
      .toString());
    long begin = System.nanoTime();
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::hang);
    assertTrue(System.nanoTime() - begin < 60_000_000_000L);
    assertNull(ex.exitCode());
    assertTrue(ex.getMessage().contains("3 seconds"), ex.getMessage());
    long child = Long.parseLong(Files.readString(pidFile).trim());
    assertTrue(waitDead(child), "the child process of the program is dead too");
  }

  @Test
  void ex_d5_the_timeout_stop_command_runs_before_the_kill() throws Exception {
    Path marker = mTemp.resolve("marker.txt");
    ToolApi api = start(method("hang", args("sleep"), "timeoutSeconds: 2", "timeoutStop: [-cp, \"{config.cp}\", "
      + HELPER + ", write, \"{config.marker}\", \"stopped-{callId}\"]"), "marker", marker.toString());
    assertThrows(ProcessShimFailureException.class, api::hang);
    assertTrue(Files.readString(marker).startsWith("stopped-"));
  }

  @Test
  void ex_d5_an_output_over_the_limit_kills_the_process_and_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("flood", args("flood", "\"100000\""), "maxOutputBytes: 5000", "result: {encoding: text}"));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::flood);
    assertTrue(ex.getMessage().contains("maxOutputBytes"), ex.getMessage());
  }

  @Test
  void ex_d5_an_output_within_the_limit_is_returned() throws Exception {
    ToolApi api = start(method("flood", args("flood", "\"2\""), "maxOutputBytes: 5000", "timeoutSeconds: 60", "result: "
      + "{encoding: text}"));
    assertEquals(2000, api.flood().length());
  }

  // ---- JX-D3: the proxy ----

  @Test
  void jx_d3_a_call_reads_its_output_only_when_the_exit_code_is_ok() throws Exception {
    ToolApi api = start(method("exit", args("exit", "\"3\""), "result: {encoding: text}") + method("ghost", args("exit",
      "\"3\""), "exitCodes: {ok: [0, 3]}", "result: {encoding: text}"));
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::exit);
    assertEquals(3, ex.exitCode());
    assertEquals("err", ex.stderrTail());
    assertTrue(ex.getMessage().contains("err"));
    assertEquals("out", api.ghost());
  }

  @Test
  void jx_d3_the_proxy_implements_the_contract_and_is_kept_per_instance() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{value}\"")));
    assertSame(api, mShim.resolve(mInstance));
    assertTrue(api.toString().contains("Tool"));
    assertEquals(api.hashCode(), api.hashCode());
    assertEquals(api, api);
    assertNotEquals(api, new Object());
  }

  @Test
  void jx_d3_a_method_with_no_binding_is_an_error_of_the_shim() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{value}\"")));
    assertThrows(TengriException.class, api::ghost);
  }

  @Test
  void jx_d3_an_absent_parameter_outside_a_group_is_an_invalid_call() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{value}\"")));
    assertThrows(TengriInvalidCallException.class, () -> api.ids(null));
  }

  @Test
  void jx_d3_a_call_after_stop_is_a_shim_failure() throws Exception {
    ToolApi api = start(method("ids", args("args", "\"{value}\""), "result: {encoding: text}"));
    assertEquals("a", api.ids("a"));
    mShim.stop(mInstance);
    assertThrows(ProcessShimFailureException.class, () -> api.ids("a"));
  }

  @Test
  void jx_d3_a_binding_may_name_an_adapter_class() throws Exception {
    write("adapted", "adapter: " + SmallAdapter.class.getName() + "\n", method("ids", args("args", "x")));
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", CP);
    InstanceRef instance = mShim.start(new ComponentRef("adapted", "com.diamondq.tengri.test.Tool"), new ComponentConfig(config));
    Object object = mShim.resolve(instance);
    assertTrue(object instanceof SmallAdapter);
    assertEquals("v/" + null, ((SmallAdapter) object).ids("v"));
  }

  @Test
  void jx_d3_a_file_with_neither_an_contract_nor_an_adapter_has_no_object() throws Exception {
    write("plain", "", method("ids", args("args", "x")));
    InstanceRef instance = mShim.start(new ComponentRef("plain", "com.diamondq.tengri.test.Tool"), new ComponentConfig(Map.of("java", JAVA, "cp",
      CP)));
    assertThrows(TengriException.class, () -> mShim.resolve(instance));
  }

  @Test
  void jx_d3_an_contract_with_another_contract_id_is_refused() throws Exception {
    Files.writeString(mFolder.resolve("wrong.yaml"), "componentId: wrong\ncontractId: com.diamondq.tengri.test.Other\n" + javaInterface()
      + "binding:\n  program: {name: java, config: java}\n  methods: {}\n", StandardCharsets.UTF_8);
    InstanceRef instance = mShim.start(new ComponentRef("wrong", "com.diamondq.tengri.test.Other"), new ComponentConfig(Map.of("java", JAVA)));
    assertThrows(TengriException.class, () -> mShim.resolve(instance));
  }
}
