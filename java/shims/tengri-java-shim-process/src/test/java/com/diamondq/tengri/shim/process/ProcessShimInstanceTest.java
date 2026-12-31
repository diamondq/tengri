package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JX-D2, EX-D2 and EX-D3: the config entries of a component, the instances, and {@code start} with its health check,
 * run against the JDK {@code java} as the program.
 */
class ProcessShimInstanceTest {

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mFolder.toString().replace('\\', '/'))));
  }

  // ---- helpers ----

  /** Writes a component file with the given lines after the descriptor. */
  private ComponentRef instance(String id, String... lines) throws IOException {
    StringBuilder sb = new StringBuilder("componentId: " + id + "\ncontractId: com.diamondq.tengri.test.Tool\ncapabilities: {fast: true}\n");
    for (String line : lines)
      sb.append(line).append('\n');
    Files.writeString(mFolder.resolve(id + ".yaml"), sb.toString(), StandardCharsets.UTF_8);
    return new ComponentRef(id, "com.diamondq.tengri.test.Tool");
  }

  private static final String[] BINDING = {"binding:", "  program: {name: java, config: java}", "  health:",
    "    args: [\"{config.flag}\"]", "    ok: [0]", "  methods: {}"};

  private ComponentRef javaComponent(String id) throws IOException {
    return instance(id, BINDING);
  }

  private static ComponentConfig config(String... pairs) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      m.put(pairs[i], pairs[i + 1]);
    return new ComponentConfig(m);
  }

  private static ConfigEntryDescription entry(ComponentDescription d, String name) {
    return d.entries().stream().filter(e -> e.name().equals(name)).findFirst().orElse(null);
  }

  private static Path dummy(Path folder, String name) throws IOException {
    Path p = folder.resolve(name);
    Files.writeString(p, "x");
    p.toFile().setExecutable(true);
    return p;
  }

  // ---- JX-D2 point 1: the entries ----

  @Test
  void jx_d2_describe_returns_the_entries_with_their_kinds_and_defaults() throws Exception {
    ComponentRef ref = instance("py", "binding:", "  program: {name: python, config: pythonExe}", "  health:",
      "    args: [--version]", "  methods:", "    run:", "      args: [\"{config.script}\"]");
    ComponentDescription d = mShim.describe(ref);
    assertEquals(List.of("pythonExe", "workDir", "programSearchPath", "inheritPath", "script"), d.entries().stream()
      .map(ConfigEntryDescription::name).toList());
    ConfigEntryDescription program = entry(d, "pythonExe");
    assertEquals(ConfigEntryKind.text, program.kind());
    assertTrue(program.required());
    assertFalse(program.secret());
    ConfigEntryDescription workDir = entry(d, "workDir");
    assertEquals(ConfigEntryKind.text, workDir.kind());
    assertFalse(workDir.required());
    ConfigEntryDescription search = entry(d, "programSearchPath");
    assertEquals(ConfigEntryKind.texts, search.kind());
    assertFalse(search.required());
    ConfigEntryDescription inherit = entry(d, "inheritPath");
    assertEquals(ConfigEntryKind.flag, inherit.kind());
    assertFalse(inherit.required());
    assertEquals("false", inherit.defaultValue());
    ConfigEntryDescription script = entry(d, "script");
    assertEquals(ConfigEntryKind.text, script.kind());
    assertTrue(script.required());
    assertNull(script.defaultValue());
    assertEquals(Map.of("fast", new CapabilityValue(true, null, null, null)), d.capabilities());
  }

  @Test
  void jx_d2_an_entry_is_secret_only_when_it_is_used_only_in_an_env_value() throws Exception {
    ComponentRef ref = instance("sec", "binding:", "  program: {name: tool, config: tool}", "  methods:", "    run:",
      "      args: [\"{config.mixed}\"]", "      env: {TOKEN: \"{config.token}\", OTHER: \"{config.mixed}\"}",
      "    other:", "      env: {TOKEN: \"x-{config.token}\", KEY: \"{config.key}\"}");
    ComponentDescription d = mShim.describe(ref);
    assertTrue(entry(d, "token").secret());
    assertTrue(entry(d, "key").secret());
    assertFalse(entry(d, "mixed").secret());
    assertTrue(entry(d, "token").required());
  }

  @Test
  void jx_d2_the_workDir_entry_of_the_binding_is_the_entry_of_the_shim() throws Exception {
    ComponentRef ref = instance("wd", "binding:", "  program: {name: tool, config: tool}", "  methods:", "    run:",
      "      cwd: \"{config.workDir}\"", "      env: {A: \"{config.inheritPath}\"}");
    ComponentDescription d = mShim.describe(ref);
    assertEquals(1, d.entries().stream().filter(e -> e.name().equals("workDir")).count());
    assertEquals(1, d.entries().stream().filter(e -> e.name().equals("inheritPath")).count());
    assertFalse(entry(d, "inheritPath").secret());
  }

  @Test
  void jx_d2_the_defaults_of_the_file_fill_the_entries() throws Exception {
    ComponentRef ref = instance("def", "defaults: {tool: /opt/tool, inheritPath: true, script: a.py, retries: 3, "
      + "nothing: x}", "binding:", "  program: {name: tool, config: tool}", "  methods:", "    run:",
      "      args: [\"{config.script}\", \"{config.retries}\"]");
    ComponentDescription d = mShim.describe(ref);
    assertEquals("/opt/tool", entry(d, "tool").defaultValue());
    assertEquals("true", entry(d, "inheritPath").defaultValue());
    assertEquals("a.py", entry(d, "script").defaultValue());
    assertEquals("3", entry(d, "retries").defaultValue());
    assertNull(entry(d, "nothing"));
  }

  @Test
  void jx_d2_a_file_with_malformed_defaults_is_a_failing_candidate() throws Exception {
    instance("bad", "defaults: [a, b]", "binding:", "  program: {name: tool, config: tool}", "  methods: {}");
    instance("bad2", "defaults: {a: [1]}", "binding:", "  program: {name: tool, config: tool}", "  methods: {}");
    assertEquals(2, mShim.discover(null).components().size());
    for (String id : List.of("bad", "bad2")) {
      ComponentRef ref = new ComponentRef(id, mShim.discover(null).components().stream().filter(c -> c.componentId().equals(id))
        .findFirst().orElseThrow().contractId());
      ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref));
      assertTrue(ex.reason().contains("default"), ex.reason());
    }
  }

  @Test
  void jx_d2_a_default_gives_the_program_and_the_flag_when_the_config_is_empty() throws Exception {
    ComponentRef ref = instance("dflt", "defaults: {java: \"" + JAVA.replace("\\", "/") + "\", flag: -version}", "binding:",
      "  program: {name: java, config: java}", "  health: {args: [\"{config.flag}\"]}", "  methods: {}");
    InstanceRef i = mShim.start(ref, config());
    assertEquals(1, mShim.running().size());
    mShim.stop(i);
  }

  // ---- JX-D2 point 2: start ----

  @Test
  void jx_d2_start_runs_the_health_command_with_the_jdk_java_as_the_program() throws Exception {
    ComponentRef ref = javaComponent("ok");
    InstanceRef i = mShim.start(ref, config("java", JAVA, "flag", "-version"));
    assertEquals(ref, i.component());
    assertFalse(i.instanceId().isBlank());
    assertEquals(Map.of("fast", new CapabilityValue(true, null, null, null)), i.capabilities());
    assertEquals(List.of(i), mShim.running());
  }

  @Test
  void jx_d2_a_wrong_program_path_fails_the_start_with_config_invalid() throws Exception {
    ComponentRef ref = javaComponent("wrong");
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java", mTemp
      .resolve("no-such-java").toString(), "flag", "-version")));
    assertEquals("java", ex.entry());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jx_d2_a_required_entry_without_a_value_is_config_invalid_for_it() throws Exception {
    ComponentRef ref = javaComponent("req");
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java",
      JAVA)));
    assertEquals("flag", ex.entry());
    ConfigInvalidException ex2 = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, null));
    assertEquals("java", ex2.entry());
  }

  @Test
  void jx_d2_bad_values_are_config_invalid_for_their_entry() throws Exception {
    ComponentRef ref = javaComponent("badvals");
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java", JAVA,
      "flag", "-version", "inheritPath", "maybe")));
    assertEquals("inheritPath", ex.entry());
    ConfigInvalidException ex2 = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java", JAVA,
      "flag", "-version", "workDir", mTemp.resolve("nope").toString())));
    assertEquals("workDir", ex2.entry());
  }

  @Test
  void jx_d2_a_failed_health_command_is_component_failed_and_leaves_no_instance() throws Exception {
    ComponentRef ref = javaComponent("sick");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.start(ref, config("java", JAVA,
      "flag", "--no-such-option")));
    assertEquals("sick", ex.componentId());
    assertTrue(ex.reason().contains("exited with"), ex.reason());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jx_d2_a_binding_without_health_only_needs_the_program_to_resolve() throws Exception {
    ComponentRef ref = instance("nohealth", "binding:", "  program: {name: tool, config: tool}", "  methods: {}");
    Path tool = dummy(mTemp, CommandRunner.isWindows() ? "tool.exe" : "tool");
    InstanceRef i = mShim.start(ref, config("tool", tool.toString()));
    assertEquals(1, mShim.running().size());
    mShim.stop(i);
    assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("tool", tool + ".missing")));
  }

  @Test
  void jx_d2_the_health_ok_list_and_exit_code_decide() throws Exception {
    ComponentRef ref = instance("okcodes", "binding:", "  program: {name: java, config: java}", "  health:",
      "    args: [\"--no-such-option\"]", "    ok: [0, 1]", "  methods: {}");
    InstanceRef i = mShim.start(ref, config("java", JAVA));
    assertEquals(1, mShim.running().size());
    mShim.stop(i);
  }

  @Test
  void jx_d2_the_health_timeout_is_a_component_failure() throws Exception {
    Files.writeString(mTemp.resolve("Sleep.java"), "public class Sleep { public static void main(String[] a) throws "
      + "Exception { Thread.sleep(60000); } }");
    ComponentRef ref = instance("slow", "binding:", "  program: {name: java, config: java}", "  health:",
      "    args: [Sleep.java]", "    timeoutSeconds: 1", "  methods: {}");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.start(ref, config("java", JAVA,
      "workDir", mTemp.toString())));
    assertTrue(ex.reason().contains("did not end"), ex.reason());
  }

  @Test
  void jx_d2_a_malformed_health_is_a_component_failure() throws Exception {
    ComponentRef ref = instance("badhealth", "binding:", "  program: {name: java, config: java}", "  health: {ok: [0]}",
      "  methods: {}");
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref, config("java", JAVA)));
    ComponentRef ref2 = instance("badhealth2", "binding:", "  program: {name: java, config: java}",
      "  health: {args: [-version], ok: [zero]}", "  methods: {}");
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref2, config("java", JAVA)));
  }

  @Test
  void jx_d2_start_of_an_unknown_component_or_before_the_config_fails() throws Exception {
    assertThrows(ComponentNotFoundException.class, () -> mShim.start(new ComponentRef("none", "com.diamondq.tengri.test.Tool"), config()));
    ProcessShim fresh = new ProcessShim();
    assertThrows(ShimNotConfiguredException.class, () -> fresh.start(new ComponentRef("x", "com.diamondq.tengri.test.Tool"), config()));
    assertThrows(ShimNotConfiguredException.class, fresh::running);
  }

  // ---- EX-D3 at start ----

  @Test
  void ex_d3_start_finds_a_bare_program_name_in_programSearchPath() throws Exception {
    ComponentRef ref = javaComponent("search");
    Path bin = Path.of(JAVA).getParent();
    InstanceRef i = mShim.start(ref, config("java", "java", "flag", "-version", "programSearchPath", fwd(mTemp) + "\n"
      + fwd(bin) + "\n"));
    assertEquals(1, mShim.running().size());
    mShim.stop(i);
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java",
      "java", "flag", "-version", "programSearchPath", fwd(mTemp))));
    assertEquals("java", ex.entry());
  }

  private static String fwd(Path p) {
    return p.toString().replace('\\', '/');
  }

  @Test
  void jx_d12_programSearchPath_reads_a_doubled_backslash_and_refuses_a_bad_one() throws Exception {
    ComponentRef ref = javaComponent("search12");
    Path bin = Path.of(JAVA).getParent();
    InstanceRef i = mShim.start(ref, config("java", "java", "flag", "-version", "programSearchPath",
      fwd(bin).replace("/", "\\\\")));
    mShim.stop(i);
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java",
      "java", "flag", "-version", "programSearchPath", "C:\\data")));
    assertEquals("programSearchPath", ex.entry());
  }

  @Test
  void ex_d3_start_with_inheritPath_uses_the_host_path_and_without_it_does_not() throws Exception {
    ComponentRef ref = javaComponent("inherit");
    String hostPath = System.getenv(CommandRunner.isWindows() ? "Path" : "PATH");
    Assumptions.assumeTrue(hostPath != null);
    boolean onPath = false;
    for (String part : hostPath.split(java.io.File.pathSeparator))
      if (!part.isBlank() && Files.isRegularFile(Path.of(part).resolve(Path.of(JAVA).getFileName()))) onPath = true;
    Assumptions.assumeTrue(onPath);
    assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("java", "java", "flag", "-version")));
    InstanceRef i = mShim.start(ref, config("java", "java", "flag", "-version", "inheritPath", "true"));
    mShim.stop(i);
  }

  @Test
  void ex_d3_a_cmd_is_refused_at_start_on_windows() throws Exception {
    Assumptions.assumeTrue(CommandRunner.isWindows());
    ComponentRef ref = instance("cmd", "binding:", "  program: {name: tool, config: tool}", "  methods: {}");
    Path cmd = dummy(mTemp, "tool.cmd");
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("tool", cmd
      .toString())));
    assertEquals("tool", ex.entry());
    dummy(mTemp, "tool2.bat");
    assertThrows(ConfigInvalidException.class, () -> mShim.start(ref, config("tool", mTemp.resolve("tool2")
      .toString())));
  }

  // ---- EX-D2: environment and working directory of the health command ----

  @Test
  void ex_d2_the_child_gets_a_minimal_environment_without_the_host_path() throws Exception {
    Map<String, String> env = CommandRunner.minimalEnvironment(false);
    for (String key : env.keySet())
      assertTrue(List.of("SystemRoot", "SystemDrive", "TEMP", "TMP").contains(key), key);
    assertFalse(CommandRunner.minimalEnvironment(false).containsKey("PATH"));
    Files.writeString(mTemp.resolve("Env.java"), "public class Env { public static void main(String[] a) { boolean has "
      + "= System.getenv(\"PATH\") != null; System.exit(has == Boolean.parseBoolean(a[0]) ? 0 : 3); } }");
    ComponentRef ref = instance("env", "binding:", "  program: {name: java, config: java}", "  health:",
      "    args: [Env.java, \"{config.expectPath}\"]", "  methods: {}");
    String hostPath = System.getenv(CommandRunner.isWindows() ? "Path" : "PATH");
    Assumptions.assumeTrue(hostPath != null);
    mShim.stop(mShim.start(ref, config("java", JAVA, "workDir", mTemp.toString(), "expectPath", "false")));
    mShim.stop(mShim.start(ref, config("java", JAVA, "workDir", mTemp.toString(), "expectPath", "true", "inheritPath",
      "true")));
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref, config("java", JAVA, "workDir", mTemp.toString(),
      "expectPath", "true")));
  }

  @Test
  void ex_d2_the_health_command_runs_in_the_workDir_and_otherwise_in_a_fresh_temporary_directory() throws Exception {
    Files.writeString(mTemp.resolve("Cwd.java"), "public class Cwd { public static void main(String[] a) throws "
      + "Exception { java.io.File here = new java.io.File(\".\").getCanonicalFile(); java.io.File want = new "
      + "java.io.File(a[0]).getCanonicalFile(); System.exit(here.equals(want) ? 0 : 3); } }");
    ComponentRef ref = instance("cwd", "binding:", "  program: {name: java, config: java}", "  health:",
      "    args: [\"{config.source}\", \"{config.expected}\"]", "  methods: {}");
    mShim.stop(mShim.start(ref, config("java", JAVA, "workDir", mTemp.toString(), "source", "Cwd.java", "expected",
      mTemp.toString())));
    // no workDir: the host's working directory is not inherited, and {tempDir} is a folder that is then deleted
    Files.writeString(mTemp.resolve("Temp.java"), "public class Temp { public static void main(String[] a) throws "
      + "Exception { java.io.File here = new java.io.File(\".\").getCanonicalFile(); java.io.File want = new "
      + "java.io.File(a[0]).getCanonicalFile(); if (!here.equals(want)) System.exit(3); java.nio.file.Files"
      + ".writeString(java.nio.file.Path.of(a[1]), here.getPath()); } }");
    Path record = mTemp.resolve("temp-dir.txt");
    ComponentRef ref2 = instance("temp", "binding:", "  program: {name: java, config: java}", "  health:",
      "    args: [\"" + mTemp.resolve("Temp.java").toString().replace("\\", "/") + "\", \"{tempDir}\", \"{config"
        + ".record}\"]", "  methods: {}");
    mShim.stop(mShim.start(ref2, config("java", JAVA, "record", record.toString().replace("\\", "/"))));
    Path used = Path.of(Files.readString(record));
    assertNotEquals(mTemp.toAbsolutePath(), used.toAbsolutePath());
    assertNotEquals(Path.of("").toAbsolutePath(), used.toAbsolutePath());
    assertFalse(Files.exists(used));
  }

  // ---- EO-D14, EO-D17, EO-D20: the instance table ----

  @Test
  void jx_d2_two_instances_of_one_component_are_separate() throws Exception {
    ComponentRef ref = javaComponent("two");
    InstanceRef a = mShim.start(ref, config("java", JAVA, "flag", "-version"));
    InstanceRef b = mShim.start(ref, config("java", JAVA, "flag", "-version"));
    assertNotEquals(a.instanceId(), b.instanceId());
    assertEquals(List.of(a, b), mShim.running());
    mShim.stop(a);
    assertEquals(List.of(b), mShim.running());
  }

  @Test
  void jx_d2_stop_of_an_instance_that_is_gone_raises_no_error() throws Exception {
    ComponentRef ref = javaComponent("gone");
    InstanceRef a = mShim.start(ref, config("java", JAVA, "flag", "-version"));
    mShim.stop(a);
    mShim.stop(a);
    mShim.stop(new InstanceRef("unknown", ref, Map.of()));
    mShim.stop(null);
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jx_d2_restart_keeps_the_instance_id_and_the_config_and_checks_again() throws Exception {
    ComponentRef ref = instance("rs", "binding:", "  program: {name: tool, config: tool}", "  methods: {}");
    Path tool = dummy(mTemp, CommandRunner.isWindows() ? "tool.exe" : "tool");
    InstanceRef a = mShim.start(ref, config("tool", tool.toString()));
    mShim.restart(a);
    assertEquals(List.of(a), mShim.running());
    // EO-D20: the stored config is no longer valid
    Files.delete(tool);
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.restart(a));
    assertEquals("tool", ex.entry());
    assertEquals(List.of(a), mShim.running());
    dummy(mTemp, tool.getFileName().toString());
    mShim.restart(a);
  }

  @Test
  void jx_d2_restart_with_a_failed_health_is_component_failed() throws Exception {
    Path flagFile = mTemp.resolve("flag.txt");
    Files.writeString(mTemp.resolve("Flag.java"), "public class Flag { public static void main(String[] a) throws "
      + "Exception { System.exit(java.nio.file.Files.exists(java.nio.file.Path.of(a[0])) ? 0 : 5); } }");
    ComponentRef ref = instance("rsfail", "binding:", "  program: {name: java, config: java}", "  health:",
      "    args: [\"" + mTemp.resolve("Flag.java").toString().replace("\\", "/") + "\", \"{config.flagFile}\"]",
      "  methods: {}");
    Files.writeString(flagFile, "x");
    InstanceRef a = mShim.start(ref, config("java", JAVA, "flagFile", flagFile.toString().replace("\\", "/")));
    mShim.restart(a);
    Files.delete(flagFile);
    assertThrows(ComponentFailedException.class, () -> mShim.restart(a));
    assertEquals(List.of(a), mShim.running());
  }

  @Test
  void jx_d2_a_failed_reconfigure_keeps_the_old_config() throws Exception {
    ComponentRef ref = instance("rc", "binding:", "  program: {name: tool, config: tool}", "  methods: {}");
    Path first = dummy(mTemp, CommandRunner.isWindows() ? "first.exe" : "first");
    Path second = dummy(mTemp, CommandRunner.isWindows() ? "second.exe" : "second");
    InstanceRef a = mShim.start(ref, config("tool", first.toString()));
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(a, config("tool", mTemp
      .resolve("missing").toString())));
    assertEquals("tool", ex.entry());
    // the old config is still the first program: removing it makes restart fail
    Files.delete(first);
    assertThrows(ConfigInvalidException.class, () -> mShim.restart(a));
    dummy(mTemp, first.getFileName().toString());
    mShim.restart(a);
    // a good reconfigure replaces the config: now the second program is the one that counts
    mShim.reconfigure(a, config("tool", second.toString()));
    Files.delete(first);
    mShim.restart(a);
    assertEquals(List.of(a), mShim.running());
  }

  @Test
  void jx_d2_a_reconfigure_that_fails_its_health_check_is_component_failed_and_keeps_the_old_config() throws Exception {
    ComponentRef ref = javaComponent("rcfail");
    InstanceRef a = mShim.start(ref, config("java", JAVA, "flag", "-version"));
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(a, config("java", JAVA, "flag", "--no-such")));
    mShim.restart(a);
    mShim.reconfigure(a, config("java", JAVA, "flag", "-version"));
    assertEquals(List.of(a), mShim.running());
  }

  @Test
  void jx_d2_an_unknown_instance_raises_instance_not_found() throws Exception {
    ComponentRef ref = javaComponent("nf");
    InstanceRef ghost = new InstanceRef("ghost", ref, Map.of());
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(ghost));
    assertThrows(InstanceNotFoundException.class, () -> mShim.reconfigure(ghost, config()));
    assertThrows(InstanceNotFoundException.class, () -> mShim.resolve(ghost));
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(null));
  }

  @Test
  void jx_d2_an_instance_has_the_capability_values_of_the_descriptor_and_keeps_them_across_restart() throws Exception {
    ComponentRef ref = javaComponent("caps");
    InstanceRef a = mShim.start(ref, config("java", JAVA, "flag", "-version"));
    assertEquals(Map.of("fast", new CapabilityValue(true, null, null, null)), a.capabilities());
    mShim.restart(a);
    assertEquals(a.capabilities(), mShim.running().get(0).capabilities());
    // a caller's own values in an InstanceRef are ignored: the instance id alone names it
    InstanceRef other = new InstanceRef(a.instanceId(), ref, Map.of());
    mShim.reconfigure(other, config("java", JAVA, "flag", "-version"));
    assertEquals(a.capabilities(), mShim.running().get(0).capabilities());
  }
}
