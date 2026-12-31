package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The service binding of the process shim (EX-D4, EX-D8, JX-D4, JX-D8): a small HTTP server that the JDK {@code java}
 * launcher runs as a child process ({@link ToolHelper}, mode {@code serve}).
 */
class ProcessShimServiceTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String HELPER = ToolHelper.class.getName();

  private static final String CP = classesDir();

  private static final ComponentRef REF = new ComponentRef("web", "com.diamondq.tengri.service.Service");

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mFolder.toString().replace('\\', '/'))));
  }

  @AfterEach
  void tearDown() {
    mShim.stopAllProcesses();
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

  /** The launch line: the helper with the mode {@code serve}, the {@code {port}} and the extra options. */
  private static String launch(String... extra) {
    return launchOf("serve", "{port}", extra);
  }

  private static String launchOf(String mode, String first, String... extra) {
    List<String> items = new ArrayList<>(List.of("-cp", "{config.cp}", HELPER, mode, first));
    items.addAll(List.of(extra));
    return "launch: {args: [" + quoted(items) + "]}";
  }

  private static String quoted(List<String> items) {
    List<String> out = new ArrayList<>();
    for (String i : items)
      out.add("\"" + i + "\"");
    return String.join(", ", out);
  }

  private static final String EXPORTS = "exports: {baseUrl: \"http://127.0.0.1:{port}\"}";

  private static final String READY_HTTP = "ready: {http: {url: \"http://127.0.0.1:{port}/x\"}, timeoutSeconds: 20, "
    + "intervalMillis: 50}";

  private static String file(String id, String javaInterface, String... serviceLines) {
    StringBuilder sb = new StringBuilder("componentId: ").append(id).append("\ncontractId: com.diamondq.tengri.service.Service\n");
    if (javaInterface != null) sb.append("javaInterface: ").append(javaInterface).append('\n');
    sb.append("binding:\n  program: {name: java, config: java}\n  service:\n");
    for (String line : serviceLines)
      sb.append("    ").append(line).append('\n');
    return sb.toString();
  }

  private void write(String id, String text) throws Exception {
    Files.writeString(mFolder.resolve(id + ".yaml"), text, StandardCharsets.UTF_8);
  }

  private void writeWeb(String... serviceLines) throws Exception {
    write("web", file("web", ServiceApi.class.getName(), serviceLines));
  }

  private ComponentConfig config(String... pairs) {
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", CP);
    for (int i = 0; i < pairs.length; i += 2)
      config.put(pairs[i], pairs[i + 1]);
    return new ComponentConfig(config);
  }

  private InstanceRef start(String... pairs) throws Exception {
    return mShim.start(REF, config(pairs));
  }

  private ServiceApi api(InstanceRef instance) throws Exception {
    return (ServiceApi) mShim.resolve(instance);
  }

  private static int get(String url) {
    try {
      HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
      c.setConnectTimeout(1000);
      c.setReadTimeout(1000);
      return c.getResponseCode();
    }
    catch (Exception ex) {
      return -1;
    }
  }

  private static void awaitDown(String url) throws Exception {
    for (int i = 0; i < 100; i++) {
      if (get(url) == -1) return;
      Thread.sleep(50);
    }
    assertEquals(-1, get(url), "the server still answers");
  }

  private static void awaitDead(long pid) throws Exception {
    for (int i = 0; i < 100; i++) {
      if (!ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) return;
      Thread.sleep(50);
    }
    assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "the process " + pid + " is alive");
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

  // ---- EX-D8 point 1 and the done-when: a child web server ----

  @Test
  void ex_d8_a_service_starts_a_child_web_server_and_stop_ends_it() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef instance = start();
    String base = api(instance).endpoints().get("baseUrl");
    assertTrue(base.startsWith("http://127.0.0.1:"), base);
    assertEquals(200, get(base + "/x"));
    mShim.stop(instance);
    awaitDown(base + "/x");
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d8_launch_fills_port_instance_id_and_config_in_args_and_env() throws Exception {
    writeWeb(launch("print={config.word}-{instanceId}"), "ready: {stdout: {pattern: \"^hi-\"}, timeoutSeconds: 20, "
      + "intervalMillis: 50}", "exports: {id: \"{instanceId}\", word: \"{config.word}\", port: \"{port}\"}");
    InstanceRef instance = start("word", "hi");
    Map<String, String> exports = api(instance).endpoints();
    assertEquals(instance.instanceId(), exports.get("id"));
    assertEquals("hi", exports.get("word"));
    assertEquals(200, get("http://127.0.0.1:" + exports.get("port") + "/"));
  }

  // ---- EX-D8 point 2: the four ready checks ----

  @Test
  void ex_d8_ready_http_with_the_default_ok_of_200() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    assertNotNull(api(start()).endpoints().get("baseUrl"));
  }

  @Test
  void ex_d8_ready_http_with_an_ok_list_that_excludes_the_status_times_out() throws Exception {
    writeWeb(launch(), "ready: {http: {url: \"http://127.0.0.1:{port}/x\", ok: [204]}, timeoutSeconds: 1, "
      + "intervalMillis: 50}", EXPORTS);
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> start());
    assertTrue(ex.reason().contains("not ready in 1 seconds"), ex.reason());
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d8_ready_tcp() throws Exception {
    writeWeb(launchOf("listen", "{port}"), "ready: {tcp: {port: \"{port}\"}, timeoutSeconds: 20, intervalMillis: 50}",
      EXPORTS);
    assertNotNull(api(start()).endpoints().get("baseUrl"));
  }

  @Test
  void ex_d8_ready_tcp_waits_for_a_late_listener() throws Exception {
    writeWeb(launch("delay=700"), "ready: {tcp: {port: \"{port}\"}, timeoutSeconds: 20, intervalMillis: 50}", EXPORTS);
    String base = api(start()).endpoints().get("baseUrl");
    assertEquals(200, get(base + "/"));
  }

  @Test
  void ex_d8_ready_stdout_matches_a_line_of_stdout() throws Exception {
    writeWeb(launchOf("stdoutSleep", "all systems go"), "ready: {stdout: {pattern: \"systems\\\\s+go$\"}, "
      + "timeoutSeconds: 20, intervalMillis: 50}", "exports: {a: b}");
    assertEquals(Map.of("a", "b"), api(start()).endpoints());
  }

  @Test
  void ex_d8_ready_stdout_matches_a_line_of_stderr() throws Exception {
    writeWeb("launch: {args: [\"-cp\", \"{config.cp}\", \"" + HELPER + "\", \"stderrLine\", \"warm now\"]}",
      "ready: {stdout: {pattern: \"warm now\"}, timeoutSeconds: 20, intervalMillis: 50}", "exports: {a: b}");
    assertEquals(Map.of("a", "b"), api(start()).endpoints());
  }

  @Test
  void ex_d8_ready_health_runs_a_command_with_the_resolved_program() throws Exception {
    writeWeb(launch(), "ready: {health: {args: [\"-cp\", \"{config.cp}\", \"" + HELPER + "\", \"probe\", "
      + "\"http://127.0.0.1:{port}/\"], ok: [0]}, timeoutSeconds: 30, intervalMillis: 50}", EXPORTS);
    assertNotNull(api(start()).endpoints().get("baseUrl"));
  }

  @Test
  void ex_d8_a_ready_that_times_out_fails_start_with_the_tail_of_the_output_and_leaves_no_process() throws Exception {
    writeWeb(launchOf("stdoutSleep", "still booting"), "ready: {tcp: {port: \"{port}\"}, timeoutSeconds: 1, "
      + "intervalMillis: 50}", EXPORTS);
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> start());
    assertTrue(ex.reason().contains("not ready in 1 seconds"), ex.reason());
    assertTrue(ex.reason().contains("still booting"), ex.reason());
    assertEquals(0, mShim.processCount());
    assertNull(mShim.shutdownHook());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void ex_d8_a_process_that_exits_first_fails_start_with_the_tail_of_stdout_and_stderr() throws Exception {
    writeWeb("launch: {args: [\"-cp\", \"{config.cp}\", \"" + HELPER + "\", \"exit\", \"3\"]}",
      "ready: {tcp: {port: \"{port}\"}, timeoutSeconds: 20, intervalMillis: 50}", EXPORTS);
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> start());
    assertTrue(ex.reason().contains("exited with 3 before it was ready"), ex.reason());
    assertTrue(ex.reason().contains("out"), ex.reason());
    assertTrue(ex.reason().contains("err"), ex.reason());
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d8_a_program_that_cannot_be_launched_fails_start() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    assertThrows(Exception.class, () -> mShim.start(REF, new ComponentConfig(Map.of("java", mTemp.resolve("nope")
      .toString(), "cp", CP))));
    assertEquals(0, mShim.processCount());
  }

  // ---- EX-D8 point 4: exports and ports ----

  @Test
  void ex_d8_endpoints_returns_the_exports_with_the_named_ports() throws Exception {
    writeWeb(launchOf("serve", "{port.http}", "print={port.admin}"), "ports: [http, admin]", "ready: {tcp: {port: "
      + "\"{port.http}\"}, timeoutSeconds: 20, intervalMillis: 50}", "exports: {api: \"http://127.0.0.1:{port.http}\", "
      + "admin: \"{port.admin}\", first: \"{port}\"}");
    Map<String, String> exports = api(start()).endpoints();
    assertEquals(exports.get("api"), "http://127.0.0.1:" + exports.get("first"));
    assertNotEquals(exports.get("first"), exports.get("admin"));
    assertEquals(200, get(exports.get("api") + "/"));
  }

  // ---- EX-D8 point 3: stop ----

  @Test
  void ex_d8_stop_runs_the_command_with_the_resolved_program_and_waits_for_the_grace_period() throws Exception {
    Path signal = mTemp.resolve("signal.txt");
    writeWeb(launch("until={config.signal}"), "ready: {http: {url: \"http://127.0.0.1:{port}/x\"}, timeoutSeconds: 20, "
      + "intervalMillis: 50}", "stop: {args: [\"-cp\", \"{config.cp}\", \"" + HELPER + "\", \"write\", "
      + "\"{config.signal}\", \"go\"], graceSeconds: 20}", EXPORTS);
    InstanceRef instance = start("signal", signal.toString());
    String base = api(instance).endpoints().get("baseUrl");
    mShim.stop(instance);
    assertTrue(Files.exists(signal), "the stop command did not run");
    awaitDown(base + "/x");
  }

  @Test
  void ex_d8_stop_ends_the_whole_process_tree() throws Exception {
    Path pidFile = mTemp.resolve("child.pid");
    writeWeb(launch("spawn={config.pidFile}"), READY_HTTP, EXPORTS);
    InstanceRef instance = start("pidFile", pidFile.toString());
    String base = api(instance).endpoints().get("baseUrl");
    long child = Long.parseLong(Files.readString(pidFile).trim());
    assertTrue(ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false));
    mShim.stop(instance);
    awaitDown(base + "/x");
    awaitDead(child);
  }

  @Test
  void ex_d15_a_service_binding_with_no_report_gives_no_answer() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef started = start();
    assertEquals(Map.of(), started.capabilities());
    assertEquals(Map.of(), mShim.running().get(0).capabilities());
    assertFalse(mShim.resolve(started) instanceof com.diamondq.tengri.TengriCapabilityReporter<?>);
    mShim.restart(started);
    assertEquals(Map.of(), mShim.running().get(0).capabilities());
  }

  @Test
  void ex_d16_a_service_binding_with_a_report_is_a_failing_candidate_that_names_the_key() throws Exception {
    Path seen = mTemp.resolve("report-seen.txt");
    String report = "  report:\n    args: [-cp, \"{config.cp}\", " + HELPER + ", capture, \"" + seen.toString().replace("\\", "/")
      + "\", \"x\"]\n    stdin: {encoding: json, param: described}\n    result: {encoding: text}\n";
    write("web", file("web", ServiceApi.class.getName(), launch(), READY_HTTP, EXPORTS) + report);
    ComponentRef ref = new ComponentRef("web", "com.diamondq.tengri.service.Service");
    assertTrue(mShim.discover(null).components().contains(ref));
    ComponentFailedException described = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref));
    assertTrue(described.reason().contains("'report'") && described.reason().contains("web.yaml"), described.reason());
    ComponentFailedException started = assertThrows(ComponentFailedException.class, () -> mShim.start(ref, config()));
    assertTrue(started.reason().contains("'report'"), started.reason());
    assertFalse(Files.exists(seen), "the report beside the service ran");
    assertEquals(0, mShim.processCount());
  }

  // ---- EX-D8 point 5 and JX-D4: a process that dies, and the restart policy ----

  @Test
  void ex_d8_a_process_that_dies_fails_the_next_call_with_the_tail_of_its_output() throws Exception {
    writeWeb(launch("dieAfter=300:5"), READY_HTTP, EXPORTS);
    ServiceApi api = api(start());
    assertNotNull(api.endpoints().get("baseUrl"));
    Thread.sleep(1500);
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::endpoints);
    assertEquals(5, ex.exitCode());
    assertTrue(ex.getMessage().contains("died"), ex.getMessage());
  }

  @Test
  void ex_d8_restart_policy_on_failure_launches_the_process_again_on_the_next_call() throws Exception {
    writeWeb(launch("dieAfter=900:5"), READY_HTTP, EXPORTS, "restartPolicy: on-failure");
    ServiceApi api = api(start());
    String first = api.endpoints().get("baseUrl");
    Thread.sleep(3000);
    String second = api.endpoints().get("baseUrl");
    assertNotEquals(first, second);
    assertEquals(200, get(second + "/x"));
  }

  @Test
  void ex_d8_restart_policy_on_failure_does_not_restart_after_a_clean_exit() throws Exception {
    writeWeb(launch("dieAfter=300:0"), READY_HTTP, EXPORTS, "restartPolicy: on-failure");
    ServiceApi api = api(start());
    Thread.sleep(1500);
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::endpoints);
    assertEquals(0, ex.exitCode());
  }

  @Test
  void ex_d8_a_call_after_stop_fails() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef instance = start();
    ServiceApi api = api(instance);
    mShim.stop(instance);
    assertThrows(ProcessShimFailureException.class, api::endpoints);
  }

  // ---- EX-D4 point 3 and JX-D8 point 1: the shared process ----

  @Test
  void ex_d4_two_users_of_one_process_and_the_last_release_ends_it() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef first = start();
    InstanceRef second = start();
    String base = api(first).endpoints().get("baseUrl");
    assertEquals(base, api(second).endpoints().get("baseUrl"));
    assertEquals(1, mShim.processCount());
    mShim.stop(first);
    assertEquals(200, get(base + "/x"));
    assertEquals(base, api(second).endpoints().get("baseUrl"));
    mShim.stop(second);
    awaitDown(base + "/x");
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d4_shared_false_gives_the_instance_its_own_process() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef shared = start();
    InstanceRef own = start("shared", "false");
    InstanceRef otherOwn = start("shared", "false");
    assertEquals(3, mShim.processCount());
    String a = api(shared).endpoints().get("baseUrl");
    String b = api(own).endpoints().get("baseUrl");
    String c = api(otherOwn).endpoints().get("baseUrl");
    assertNotEquals(a, b);
    assertNotEquals(b, c);
    mShim.stop(own);
    assertEquals(200, get(a + "/x"));
    assertEquals(200, get(c + "/x"));
    awaitDown(b + "/x");
  }

  @Test
  void jx_d8_instances_with_another_config_use_another_process() throws Exception {
    writeWeb(launch("print={config.word}"), READY_HTTP, EXPORTS);
    InstanceRef a = start("word", "one");
    InstanceRef b = start("word", "two");
    assertNotEquals(api(a).endpoints().get("baseUrl"), api(b).endpoints().get("baseUrl"));
    assertEquals(2, mShim.processCount());
  }

  @Test
  void jx_d8_describe_lists_the_shared_entry_of_a_service_and_a_method_component_has_none() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    ConfigEntryDescription shared = mShim.describe(REF).entries().stream().filter(e -> e.name().equals("shared"))
      .findFirst().orElseThrow();
    assertEquals(ConfigEntryKind.flag, shared.kind());
    assertFalse(shared.required());
    assertEquals("true", shared.defaultValue());
    write("tool", "componentId: tool\ncontractId: com.diamondq.tengri.test.Tool\nbinding:\n  program: {name: java, config: java}\n  methods: {}\n");
    assertTrue(mShim.describe(new ComponentRef("tool", "com.diamondq.tengri.test.Tool")).entries().stream().noneMatch(e -> e.name().equals(
      "shared")));
  }

  @Test
  void jx_d8_a_shared_value_that_is_not_a_flag_is_invalid_config() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    assertThrows(ConfigInvalidException.class, () -> start("shared", "maybe"));
    assertEquals(0, mShim.processCount());
  }

  @Test
  void jx_d8_restart_of_the_only_user_restarts_the_process() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef instance = start();
    ServiceApi api = api(instance);
    String before = api.endpoints().get("baseUrl");
    mShim.restart(instance);
    String after = api.endpoints().get("baseUrl");
    assertNotEquals(before, after);
    assertEquals(200, get(after + "/x"));
    awaitDown(before + "/x");
    assertEquals(1, mShim.processCount());
  }

  @Test
  void jx_d8_restart_of_one_of_several_users_leaves_the_process() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef first = start();
    InstanceRef second = start();
    String before = api(first).endpoints().get("baseUrl");
    mShim.restart(first);
    assertEquals(before, api(first).endpoints().get("baseUrl"));
    assertEquals(before, api(second).endpoints().get("baseUrl"));
    assertEquals(1, mShim.processCount());
  }

  @Test
  void jx_d8_reconfigure_with_a_changed_config_moves_the_instance_to_the_process_of_the_new_config() throws Exception {
    writeWeb(launch("print={config.word}"), READY_HTTP, EXPORTS);
    InstanceRef first = start("word", "one");
    InstanceRef second = start("word", "one");
    ServiceApi api = api(first);
    String shared = api.endpoints().get("baseUrl");
    mShim.reconfigure(first, config("word", "two"));
    String moved = api.endpoints().get("baseUrl");
    assertNotEquals(shared, moved);
    assertEquals(shared, api(second).endpoints().get("baseUrl"));
    assertEquals(2, mShim.processCount());
    mShim.stop(second);
    awaitDown(shared + "/x");
    assertEquals(1, mShim.processCount());
  }

  @Test
  void jx_d8_a_reconfigure_whose_process_fails_to_start_leaves_the_instance_as_it_was() throws Exception {
    writeWeb(launch("{config.word}"), READY_HTTP, EXPORTS);
    InstanceRef instance = start("word", "print=ok");
    ServiceApi api = api(instance);
    String before = api.endpoints().get("baseUrl");
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(instance, config("word", "bogus=1")));
    assertEquals(before, api.endpoints().get("baseUrl"));
    assertEquals(1, mShim.processCount());
  }

  @Test
  void jx_d8_resolve_gives_a_service_proxy_of_the_java_contract_and_needs_the_contract() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef instance = start();
    assertTrue(mShim.resolve(instance) instanceof ServiceApi);
    write("bare", file("bare", null, launch(), READY_HTTP, EXPORTS));
    InstanceRef bare = mShim.start(new ComponentRef("bare", "com.diamondq.tengri.service.Service"), config());
    assertThrows(TengriException.class, () -> mShim.resolve(bare));
  }

  // ---- JX-D4: the ring buffer, the shutdown hook, no process left ----

  @Test
  void jx_d4_the_ring_buffer_keeps_the_last_200_lines() throws Exception {
    writeWeb("launch: {args: [\"-cp\", \"{config.cp}\", \"" + HELPER + "\", \"lines\", \"300\", \"3\"]}",
      "ready: {tcp: {port: \"{port}\"}, timeoutSeconds: 20, intervalMillis: 50}", EXPORTS);
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> start());
    String message = ex.reason();
    assertTrue(message.contains("line 300"), message);
    assertTrue(message.contains("line 101"), message);
    assertFalse(message.contains("line 100"), message);
    assertEquals(200, ServiceProcess.RING_LINES);
  }

  @Test
  void jx_d4_the_shutdown_hook_ends_the_processes_that_the_shim_started() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    assertNull(mShim.shutdownHook());
    InstanceRef a = start();
    InstanceRef b = start("shared", "false");
    String urlA = api(a).endpoints().get("baseUrl");
    String urlB = api(b).endpoints().get("baseUrl");
    Thread hook = mShim.shutdownHook();
    assertNotNull(hook);
    hook.run();
    awaitDown(urlA + "/x");
    awaitDown(urlB + "/x");
  }

  @Test
  void jx_d4_the_shutdown_hook_is_removed_when_the_last_process_ends() throws Exception {
    writeWeb(launch(), READY_HTTP, EXPORTS);
    InstanceRef a = start();
    assertNotNull(mShim.shutdownHook());
    mShim.stop(a);
    assertNull(mShim.shutdownHook());
  }

  // ---- the load-time checks of the service map (EX-D8, BindingCheck) ----

  private void assertBroken(String... serviceLines) throws Exception {
    write("bad", file("bad", null, serviceLines));
    assertFailing("bad");
    assertFalse(loads("bad"), "the file should be a failing candidate: " + String.join(" | ", serviceLines));
  }

  @Test
  void ex_d8_load_accepts_a_complete_service() throws Exception {
    write("good", file("good", null, launch(), READY_HTTP, EXPORTS, "ports: [http]", "restartPolicy: on-failure",
      "stop: {args: [stop, \"x-{instanceId}\"], graceSeconds: 5}"));
    assertTrue(loads("good"));
  }

  @Test
  void ex_d8_load_fails_a_service_without_a_launch_with_args() throws Exception {
    assertBroken(EXPORTS);
    assertBroken("launch: {}");
    assertBroken("launch: {args: text}");
  }

  @Test
  void ex_d8_load_fails_a_ready_with_none_or_more_than_one_check() throws Exception {
    assertBroken(launch(), "ready: {timeoutSeconds: 5}");
    assertBroken(launch(), "ready: {tcp: {port: \"{port}\"}, stdout: {pattern: x}}");
    assertBroken(launch(), "ready: {tcp: {port: \"{port}\"}, http: {url: \"http://h\"}}");
  }

  @Test
  void ex_d8_load_fails_a_bad_ready_check() throws Exception {
    assertBroken(launch(), "ready: {tcp: {}}");
    assertBroken(launch(), "ready: {http: {}}");
    assertBroken(launch(), "ready: {http: {url: \"https://h/x\"}}");
    assertBroken(launch(), "ready: {http: {url: \"http://h/x\", ok: [900]}}");
    assertBroken(launch(), "ready: {http: {url: \"http://h/x\", ok: 200}}");
    assertBroken(launch(), "ready: {stdout: {}}");
    assertBroken(launch(), "ready: {stdout: {pattern: \"(?<=a)b\"}}");
    assertBroken(launch(), "ready: {health: {}}");
    assertBroken(launch(), "ready: {health: {args: [x], ok: [a]}}");
    assertBroken(launch(), "ready: {tcp: {port: \"{port}\"}, timeoutSeconds: 0}");
    assertBroken(launch(), "ready: {tcp: {port: \"{port}\"}, intervalMillis: -5}");
    assertBroken(launch(), "ready: text");
  }

  @Test
  void ex_d8_load_fails_a_bad_stop() throws Exception {
    assertBroken(launch(), "stop: text");
    assertBroken(launch(), "stop: {graceSeconds: 5}");
    assertBroken(launch(), "stop: {args: [x], graceSeconds: 0}");
  }

  @Test
  void ex_d8_load_fails_bad_exports_ports_and_restart_policy() throws Exception {
    assertBroken(launch(), "exports: text");
    assertBroken(launch(), "exports: {a: 5}");
    assertBroken(launch(), "ports: []");
    assertBroken(launch(), "ports: [a, a]");
    assertBroken(launch(), "ports: [\"1x\"]");
    assertBroken(launch(), "restartPolicy: always");
  }

  @Test
  void ex_d8_load_fails_a_placeholder_that_a_service_cannot_fill() throws Exception {
    assertBroken(launch(), "exports: {a: \"{callId}x\"}");
    assertBroken(launch(), "exports: {a: \"{name}\"}");
    assertBroken(launch(), "exports: {a: \"{port.http}\"}");
    assertBroken(launch(), "ports: [other]", "exports: {a: \"{port.http}\"}");
    assertBroken("launch: {args: [\"{value}\"]}");
    assertBroken("launch: {args: [x], env: {A: \"{value}\"}}");
    assertBroken("launch: {args: [x], env: {\"{n}\": v}}");
    assertBroken("launch: {args: [x], cwd: 5}");
  }
}
