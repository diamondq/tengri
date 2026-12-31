package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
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
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The discovery command of a service (EX-D21, EX-D22): it runs after the {@code ready} check and fills
 * {@code {found.<name>}} in {@code exports}. The service is the small web server of {@link ToolHelper}, and the
 * discovery command is another run of the helper.
 */
class ProcessShimDiscoverTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String HELPER = ToolHelper.class.getName();

  private static final String CP = classesDir();

  private static final ComponentRef REF = new ComponentRef("web", "com.diamondq.tengri.service.Service");

  private static final String READY = "ready: {http: {url: \"http://127.0.0.1:{port}/x\"}, timeoutSeconds: 20, "
    + "intervalMillis: 50}";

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

  private static String quoted(List<String> items) {
    List<String> out = new ArrayList<>();
    for (String i : items)
      out.add("\"" + i + "\"");
    return String.join(", ", out);
  }

  private static String launch() {
    return "launch: {args: [" + quoted(List.of("-cp", "{config.cp}", HELPER, "serve", "{port}")) + "]}";
  }

  /** A discover line: the helper in {@code mode} with the arguments, and the values as a YAML flow map. */
  private static String discover(String values, String extra, String mode, String... args) {
    List<String> items = new ArrayList<>(List.of("-cp", "{config.cp}", HELPER, mode));
    items.addAll(List.of(args));
    return "discover: {args: [" + quoted(items) + "], values: " + values + (extra.isEmpty() ? "" : ", " + extra) + "}";
  }

  private void writeWeb(String... serviceLines) throws Exception {
    StringBuilder sb = new StringBuilder("componentId: web\ncontractId: com.diamondq.tengri.service.Service\n");
    sb.append("javaInterface: ").append(ServiceApi.class.getName()).append('\n');
    sb.append("binding:\n  program: {name: java, config: java}\n  service:\n");
    for (String line : serviceLines)
      sb.append("    ").append(line).append('\n');
    Files.writeString(mFolder.resolve("web.yaml"), sb.toString(), StandardCharsets.UTF_8);
  }

  private InstanceRef start() throws Exception {
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", CP);
    return mShim.start(REF, new ComponentConfig(config));
  }

  private ServiceApi api(InstanceRef instance) throws Exception {
    return (ServiceApi) mShim.resolve(instance);
  }

  /** Whether the file is listed and a usable component: a broken file is listed, and its {@code describe} fails (EO-D47). */
  private boolean loads() throws Exception {
    for (ComponentRef p : mShim.discover(null).components()) {
      if (!p.componentId().equals("web")) continue;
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

  // ---- EX-D22 point 1: the values ----

  @Test
  void ex_d21_a_value_from_stdout_by_match_fills_the_export() throws Exception {
    writeWeb(launch(), READY, discover("{p: {match: 'p=(\\d+)'}}", "", "args", "noise p=4242 more"),
      "exports: {url: \"http://h:{found.p}\"}");
    assertEquals(Map.of("url", "http://h:4242"), api(start()).endpoints());
  }

  @Test
  void ex_d21_a_value_from_json_on_stdout_by_path_fills_the_export() throws Exception {
    writeWeb(launch(), READY, discover("{n: {path: a.b}, name: {path: name}, flag: {path: extra}}", "", "json"),
      "exports: {n: \"{found.n}\", name: \"{found.name}\", flag: \"{found.flag}\"}");
    assertEquals(Map.of("n", "5", "name", "x", "flag", "true"), api(start()).endpoints());
  }

  @Test
  void ex_d21_discover_may_use_the_port_of_the_service_and_the_export_both() throws Exception {
    writeWeb(launch(), READY, discover("{p: {match: 'p=(\\d+)'}}", "", "args", "p={port}"),
      "exports: {a: \"{found.p}\", b: \"{port}\"}");
    Map<String, String> exports = api(start()).endpoints();
    assertEquals(exports.get("b"), exports.get("a"));
  }

  @Test
  void ex_d21_discover_runs_after_ready() throws Exception {
    // the server answers only once it listens; discover probes it, so it must run after the ready check passed
    writeWeb("launch: {args: [" + quoted(List.of("-cp", "{config.cp}", HELPER, "serve", "{port}", "delay=600")) + "]}",
      READY, discover("{ok: {match: '(ok)'}}", "", "probe", "http://127.0.0.1:{port}/x"),
      "exports: {ok: \"{found.ok}\"}");
    // probe prints nothing, so the match fails the start: it ran, and it saw the server answer (exit 0)
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, this::start);
    assertTrue(ex.reason().contains("no value for 'ok'"), ex.reason());
  }

  // ---- EX-D22 point 3: a failure fails start ----

  @Test
  void ex_d22_a_non_zero_exit_fails_start_with_the_tail_and_leaves_nothing() throws Exception {
    writeWeb(launch(), READY, discover("{p: {match: '(x)'}}", "", "fail", "7", "broke"), "exports: {p: \"{found.p}\"}");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, this::start);
    assertTrue(ex.reason().contains("exited with 7"), ex.reason());
    assertTrue(ex.reason().contains("broke"), ex.reason());
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d22_a_timeout_fails_start() throws Exception {
    writeWeb(launch(), READY, discover("{p: {match: '(x)'}}", "timeoutSeconds: 1", "sleep"),
      "exports: {p: \"{found.p}\"}");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, this::start);
    assertTrue(ex.reason().contains("did not end in 1 seconds"), ex.reason());
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d22_a_value_that_does_not_match_fails_start() throws Exception {
    writeWeb(launch(), READY, discover("{p: {match: 'q=(\\d+)'}}", "", "args", "p=1"), "exports: {p: \"{found.p}\"}");
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, this::start);
    assertTrue(ex.reason().contains("no value for 'p'"), ex.reason());
    assertEquals(0, mShim.processCount());
  }

  @Test
  void ex_d22_a_path_that_is_missing_or_not_a_value_fails_start() throws Exception {
    writeWeb(launch(), READY, discover("{p: {path: a.zzz}}", "", "json"), "exports: {p: \"{found.p}\"}");
    assertThrows(ComponentFailedException.class, this::start);
    writeWeb(launch(), READY, discover("{p: {path: a}}", "", "json"), "exports: {p: \"{found.p}\"}");
    assertThrows(ComponentFailedException.class, this::start);
    writeWeb(launch(), READY, discover("{p: {path: a}}", "", "args", "not json"), "exports: {p: \"{found.p}\"}");
    assertThrows(ComponentFailedException.class, this::start);
    assertEquals(0, mShim.processCount());
  }

  // ---- EX-D22 point 4: it runs again after each launch ----

  @Test
  void ex_d22_a_restart_runs_discover_again_and_endpoints_gives_the_last_run() throws Exception {
    writeWeb(launch(), READY, discover("{p: {match: 'p=(\\d+)'}}", "", "args", "p={port}"),
      "exports: {p: \"{found.p}\"}");
    InstanceRef instance = start();
    ServiceApi api = api(instance);
    String before = api.endpoints().get("p");
    mShim.restart(instance);
    String after = api.endpoints().get("p");
    assertNotEquals(before, after);
    assertEquals(after, api.endpoints().get("p"));
  }

  // ---- EX-D22 point 2: the load-time checks ----

  private void assertBroken(String... serviceLines) throws Exception {
    writeWeb(serviceLines);
    assertFalse(loads(), "the file should be a failing candidate: " + String.join(" | ", serviceLines));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(REF));
    assertTrue(ex.reason().contains("web.yaml") && ex.reason().contains("'web'"), ex.reason());
    assertThrows(ComponentFailedException.class, this::start);
  }

  @Test
  void ex_d22_load_fails_a_found_placeholder_the_values_lack_or_one_outside_exports() throws Exception {
    assertBroken(launch(), discover("{p: {match: '(x)'}}", "", "args", "x"), "exports: {q: \"{found.q}\"}");
    assertBroken(launch(), "exports: {q: \"{found.q}\"}");
    assertBroken(launch(), discover("{p: {match: '(x)'}}", "", "args", "{found.p}"), "exports: {p: \"{found.p}\"}");
    assertBroken("launch: {args: [\"{found.p}\"]}", discover("{p: {match: '(x)'}}", "", "args", "x"),
      "exports: {p: \"{found.p}\"}");
  }

  @Test
  void ex_d22_load_fails_a_bad_discover() throws Exception {
    assertBroken(launch(), "discover: {args: [\"a\"]}");
    assertBroken(launch(), "discover: {values: {p: {match: '(x)'}}}");
    assertBroken(launch(), discover("{}", "", "args"));
    assertBroken(launch(), discover("{p: {match: '(x)', path: a}}", "", "args"));
    assertBroken(launch(), discover("{p: {}}", "", "args"));
    assertBroken(launch(), discover("{p: {match: '(x'}}", "", "args"));
    assertBroken(launch(), discover("{p: {match: 'x'}}", "", "args"));
    assertBroken(launch(), discover("{p: {match: '(\\1)'}}", "", "args"));
    assertBroken(launch(), discover("{p: {path: 'a..b'}}", "", "args"));
    assertBroken(launch(), discover("{p: {match: '(x)'}}", "timeoutSeconds: 0", "args"));
  }

  @Test
  void ex_d22_a_value_name_that_yaml_reads_as_a_boolean_is_refused_with_a_hint_to_quote_it() {
    Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
    for (String bare : List.of("on", "off", "yes", "no")) {
      Map<?, ?> service = yaml.load("launch: {args: [x]}\ndiscover: {args: [x], values: {" + bare + ": {match: '(x)'}}}");
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> BindingCheck.checkService(service));
      assertTrue(ex.getMessage().contains("boolean") && ex.getMessage().contains("quotes"), ex.getMessage());
    }
    Map<?, ?> quoted = yaml.load("launch: {args: [x]}\ndiscover: {args: [x], values: {\"on\": {match: '(x)'}}}");
    BindingCheck.checkService(quoted);
  }

  @Test
  void ex_d22_a_good_discover_loads() throws Exception {
    writeWeb(launch(), discover("{p: {match: '(x)'}, q: {path: a.b}}", "timeoutSeconds: 5", "args"),
      "exports: {p: \"{found.p}-{found.q}\"}");
    assertTrue(loads());
  }
}
