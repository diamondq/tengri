package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentNotFoundException;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A method that returns an instance as a handle gives a child instance (EX-D11, EO-D35, JX-D11). */
class ProcessShimHandleTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String T = "-cp, \"{config.cp}\", " + ToolHelper.class.getName();

  private static final String HEAD = """
    capabilities: {streaming: false, limit: 1}
    binding:
      program: {name: java, config: java}
      report:
        args: [@T, capture, "{config.seen}", "{config.reply}"]
        stdin: {encoding: json, param: described}
        result: {encoding: json}
      methods:
        name:
          args: [@T, args, parent]
          result: {encoding: text}
    """.replace("@T", T);

  private static final String HANDLES = HEAD + """
        withModel:
          args: [@T, args, "h-{model}"]
          result:
            encoding: handle
            release:
              args: [@T, capture, "{config.rel}", "{config.relreply}"]
              stdin: {encoding: text, param: handle}
            report:
              args: [@T, capture, "{config.cseen}", "{config.creply}"]
              stdin: {encoding: json, param: described}
              result: {encoding: json}
            methods:
              name:
                args: [@T, args, "name-{handle}"]
                result: {encoding: text}
              withModel:
                args: [@T, args, "i-{model}"]
                result:
                  encoding: handle
                  release:
                    args: [@T, capture, "{config.rel}", "{config.relreply}"]
                    stdin: {encoding: text, param: handle}
                  methods:
                    name:
                      args: [@T, args, "name-{handle}"]
                      result: {encoding: text}
        maybeModel:
          args: [@T, cat]
          result: {encoding: handle}
    """.replace("@T", T);

  private static final String SAME = HEAD + """
        withModel:
          args: [@T, args, same]
          result:
            encoding: handle
            release:
              args: [@T, capture, "{config.rel}", "{config.relreply}"]
              stdin: {encoding: text, param: handle}
            methods:
              name:
                args: [@T, args, "name-{handle}"]
                result: {encoding: text}
    """.replace("@T", T);

  private static final String JSON = HEAD + """
        withModel:
          args: [@T, json]
          result:
            encoding: handle
            path: a.b
            methods:
              name:
                args: [@T, args, "name-{handle}"]
                result: {encoding: text}
    """.replace("@T", T);

  private static final String BARE = HEAD + """
        withModel:
          args: [@T, args, "h-{model}"]
          result: {encoding: handle}
    """.replace("@T", T);

  private static final String VIA_ENV = HEAD + """
        withModel:
          args: [@T, args, e1]
          result:
            encoding: handle
            methods:
              name:
                args: [@T, env]
                env: {TENGRI_HANDLE: "{handle}"}
                result: {encoding: text}
    """.replace("@T", T);

  private static final String VIA_STDIN = HEAD + """
        withModel:
          args: [@T, args, s1]
          result:
            encoding: handle
            methods:
              name:
                args: [@T, cat]
                stdin: {encoding: text, param: handle}
                result: {encoding: text}
    """.replace("@T", T);

  private static final String SECRET = HEAD + """
        withModel:
          args: [@T, args, "h-{model}"]
          result:
            encoding: handle
            methods:
              name:
                args: [@T, args, "{config.region}"]
                env: {TOKEN: "{config.token}"}
                result: {encoding: text}
    """.replace("@T", T);

  private static final String BAD_NESTED = HEAD + """
        withModel:
          args: [@T, args, "h-{model}"]
          result:
            encoding: handle
            methods:
              name:
                args: [@T, args, "{nope}"]
                result: {encoding: text}
    """.replace("@T", T);

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mFolder.toString())));
    write("handles", HANDLES);
    write("same", SAME);
    write("json", JSON);
    write("bare", BARE);
    write("viaenv", VIA_ENV);
    write("viastdin", VIA_STDIN);
    write("secret", SECRET);
    write("badnested", BAD_NESTED);
  }

  @AfterEach
  void tearDown() {
    mShim.close();
  }

  private void write(String id, String content) throws Exception {
    Files.writeString(mFolder.resolve(id + ".yaml"), "componentId: " + id + "\ncontractId: com.diamondq.tengri.test.HandleApi\njavaInterface: "
      + HandleApi.class.getName() + "\n" + content, StandardCharsets.UTF_8);
  }

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private ComponentConfig config() {
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", classesDir());
    config.put("seen", mTemp.resolve("seen.txt").toString());
    config.put("reply", mTemp.resolve("reply.json").toString());
    config.put("cseen", mTemp.resolve("cseen.txt").toString());
    config.put("creply", mTemp.resolve("creply.json").toString());
    config.put("rel", mTemp.resolve("rel.txt").toString());
    config.put("relreply", mTemp.resolve("relreply.txt").toString());
    config.put("token", "t0");
    config.put("region", "eu");
    return new ComponentConfig(config);
  }

  private InstanceRef start(String id) throws Exception {
    return mShim.start(new ComponentRef(id, "com.diamondq.tengri.test.HandleApi"), config());
  }

  private HandleApi object(InstanceRef instance) throws Exception {
    return (HandleApi) mShim.resolve(instance);
  }

  private List<InstanceRef> children() {
    return mShim.running().stream().filter(i -> i.parentInstanceId() != null).toList();
  }

  private void reply(String file, String json) throws Exception {
    Files.writeString(mTemp.resolve(file), json, StandardCharsets.UTF_8);
  }

  /** The number of times that the release command saw a handle. */
  private long released(String handle) throws Exception {
    Path rel = mTemp.resolve("rel.txt");
    return Files.exists(rel) ? Files.readAllLines(rel).stream().filter(handle::equals).count() : 0;
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new HandleApi.HandleApiCapabilities(streaming, limit).toValues();
  }

  @Test
  void ex_d11_a_handle_is_read_from_stdout_and_the_commands_of_the_child_carry_it() throws Exception {
    HandleApi parent = object(start("handles"));
    HandleApi child = parent.withModel("big");
    assertEquals("name-h-big", child.name());
    // the parent keeps its own methods, and the child does not reuse them
    assertEquals("parent", parent.name());
    assertThrows(TengriException.class, () -> child.maybeModel("x"));
  }

  @Test
  void ex_d11_a_handle_is_read_from_a_path_into_json() throws Exception {
    HandleApi child = object(start("json")).withModel("x");
    assertEquals("name-5", child.name());
  }

  @Test
  void ex_d11_the_handle_is_a_placeholder_in_env_and_stdin() throws Exception {
    String env = object(start("viaenv")).withModel("x").name();
    assertTrue(env.contains("TENGRI_HANDLE=e1\n"), env);
    assertEquals("s1", object(start("viastdin")).withModel("x").name());
  }

  @Test
  void ex_d11_a_missing_handle_is_an_empty_optional() throws Exception {
    HandleApi parent = object(start("handles"));
    assertEquals(Optional.empty(), parent.maybeModel("x"));
    assertTrue(children().isEmpty());
  }

  @Test
  void eo_d35_the_child_is_an_instance_with_the_parent_id_and_the_component_id_of_the_method() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("big");
    List<InstanceRef> children = children();
    assertEquals(1, children.size());
    InstanceRef instance = children.get(0);
    assertEquals(started.instanceId(), instance.parentInstanceId());
    assertEquals(new ComponentRef("handles/withModel", "com.diamondq.tengri.test.HandleApi"), instance.component());
    assertNotEquals(started.instanceId(), instance.instanceId());
    assertEquals(values(false, 1), instance.capabilities());
    assertEquals(2, mShim.running().size());
    assertEquals(child.name(), ((HandleApi) mShim.resolve(instance)).name());
  }

  @Test
  void jx_d11_the_stop_of_a_child_runs_the_release_command_once() throws Exception {
    InstanceRef started = start("handles");
    HandleApi parent = object(started);
    HandleApi child = parent.withModel("big");
    InstanceRef instance = children().get(0);
    assertEquals(0, released("h-big"));
    mShim.stop(instance);
    mShim.stop(instance);
    assertEquals(1, released("h-big"));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    // the parent goes on
    assertEquals("parent", parent.name());
    assertEquals(1, mShim.running().size());
  }

  @Test
  void jx_d11_the_stop_of_a_parent_releases_its_children_first() throws Exception {
    InstanceRef started = start("handles");
    HandleApi parent = object(started);
    HandleApi first = parent.withModel("a");
    HandleApi second = parent.withModel("b");
    mShim.stop(started);
    assertEquals(1, released("h-a"));
    assertEquals(1, released("h-b"));
    assertTrue(mShim.running().isEmpty());
    assertThrows(IllegalStateException.class, first::name);
    assertThrows(IllegalStateException.class, second::name);
  }

  @Test
  void jx_d11_the_close_of_the_shim_releases_the_children() throws Exception {
    object(start("handles")).withModel("a");
    mShim.close();
    assertEquals(1, released("h-a"));
  }

  @Test
  void ex_d11_a_second_run_that_gives_the_same_handle_makes_a_second_child() throws Exception {
    HandleApi parent = object(start("same"));
    HandleApi first = parent.withModel("a");
    HandleApi second = parent.withModel("b");
    List<InstanceRef> children = children();
    assertEquals(2, children.size());
    assertNotEquals(children.get(0).instanceId(), children.get(1).instanceId());
    mShim.stop(children.get(0));
    assertEquals(1, released("same"));
    assertThrows(IllegalStateException.class, first::name);
    assertEquals("name-same", second.name());
    mShim.stop(children.get(1));
    assertEquals(2, released("same"));
  }

  @Test
  void ex_d11_a_child_may_return_a_child_that_ends_with_it() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    HandleApi inner = child.withModel("b");
    assertEquals("name-i-b", inner.name());
    List<InstanceRef> children = children();
    assertEquals(2, children.size());
    assertEquals(children.get(0).instanceId(), children.get(1).parentInstanceId());
    mShim.stop(children.get(0));
    assertEquals(1, released("i-b"));
    assertEquals(1, released("h-a"));
    assertTrue(children().isEmpty());
  }

  @Test
  void ex_d11_a_binding_with_no_nested_methods_gives_a_child_whose_methods_are_unavailable() throws Exception {
    HandleApi child = object(start("bare")).withModel("a");
    assertEquals(1, children().size());
    assertThrows(TengriException.class, child::name);
    mShim.stop(children().get(0));
    assertFalse(Files.exists(mTemp.resolve("rel.txt")));
  }

  @Test
  void eo_d35_restart_and_reconfigure_of_a_child_raise_not_restartable() throws Exception {
    InstanceRef started = start("handles");
    object(started).withModel("a");
    InstanceRef instance = children().get(0);
    assertThrows(NotRestartableException.class, () -> mShim.restart(instance));
    assertThrows(NotRestartableException.class, () -> mShim.reconfigure(instance, config()));
    // the parent can still be restarted, which stops its child (EO-D35 point 3)
    mShim.restart(started);
    assertTrue(children().isEmpty());
  }

  @Test
  void eo_d35_a_restart_stops_and_releases_the_children_deepest_first() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    HandleApi inner = child.withModel("b");
    assertEquals(2, children().size());
    mShim.restart(started);
    assertEquals(List.of("i-b", "h-a"), Files.readAllLines(mTemp.resolve("rel.txt")));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, inner::name);
    // the parent can make a new child afterwards
    assertEquals("name-h-c", object(started).withModel("c").name());
    assertEquals(1, children().size());
  }

  @Test
  void eo_d35_a_reconfigure_stops_and_releases_the_children() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    mShim.reconfigure(started, config());
    assertEquals(1, released("h-a"));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("name-h-d", object(started).withModel("d").name());
  }

  @Test
  void eo_d35_a_restart_whose_capabilities_call_fails_leaves_the_children_running() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    reply("reply.json", "this is not json");
    assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    // EO-D30 point 2: the old capability values and the old config are kept
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), mShim.running().stream().filter(i -> i.instanceId().equals(started.instanceId()))
      .findFirst().orElseThrow().capabilities());
    assertEquals(1, children().size());
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", child.name());
  }

  @Test
  void eo_d35_a_failed_reconfigure_leaves_the_children_running() throws Exception {
    InstanceRef started = start("handles");
    HandleApi child = object(started).withModel("a");
    Map<String, String> bad = new LinkedHashMap<>(config().settings());
    bad.put("java", mTemp.resolve("no-such-program").toString());
    assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(started, new ComponentConfig(bad)));
    assertEquals(1, children().size());
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", child.name());
  }

  @Test
  void ex_d17_a_child_is_asked_for_its_capabilities_with_the_values_of_its_parent() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    reply("creply.json", "{\"streaming\":false,\"limit\":9}");
    InstanceRef started = start("handles");
    assertEquals(values(true, 5), started.capabilities());
    object(started).withModel("a");
    assertEquals(Map.of("streaming", true, "limit", 5L), Json.parse(Files.readString(mTemp.resolve("cseen.txt")).trim()));
    assertEquals(values(false, 9), children().get(0).capabilities());
    // the parent keeps its own
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
  }

  @Test
  void ex_d15_a_child_with_no_answer_keeps_the_values_of_its_parent() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    object(start("handles")).withModel("a");
    assertEquals(values(true, 5), children().get(0).capabilities());
  }

  @Test
  void ex_d15_a_nested_binding_with_no_report_gives_no_answer_and_keeps_the_values_of_its_parent() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    reply("creply.json", "{\"streaming\":false,\"limit\":9}");
    HandleApi child = object(start("handles")).withModel("a");
    child.withModel("b");
    assertEquals(2, children().size());
    // the grandchild has no report: it has the values of the child that made it
    assertEquals(values(false, 9), children().get(1).capabilities());
  }

  @Test
  void ex_d15_a_failing_report_of_a_child_releases_the_handle_and_makes_no_child() throws Exception {
    reply("creply.json", "this is not json");
    HandleApi parent = object(start("handles"));
    assertThrows(TengriException.class, () -> parent.withModel("a"));
    assertTrue(children().isEmpty());
    assertEquals(1, released("h-a"));
  }

  @Test
  void ex_d11_the_binding_check_finds_the_config_entries_of_the_nested_methods() throws Exception {
    Map<String, ConfigEntryDescription> entries = new LinkedHashMap<>();
    for (ConfigEntryDescription e : mShim.describe(new ComponentRef("secret", "com.diamondq.tengri.test.HandleApi")).entries())
      entries.put(e.name(), e);
    assertTrue(entries.get("token").required());
    // used only in an env of a nested method, so it is secret
    assertTrue(entries.get("token").secret());
    assertFalse(entries.get("region").secret());
    assertEquals("eu", object(start("secret")).withModel("a").name());
  }

  @Test
  void ex_d11_a_nested_method_with_a_placeholder_that_is_no_parameter_skips_the_file() {
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("badnested", "com.diamondq.tengri.test.HandleApi")));
  }
}
