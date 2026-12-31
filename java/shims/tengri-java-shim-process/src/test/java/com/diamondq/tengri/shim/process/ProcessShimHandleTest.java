package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TestHost;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigInvalidException;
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

/** A method that returns an instance as a handle gives an ordinary, independent instance (EX-D11, EO-D35, EO-D36, JX-D11, JH-D49). */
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

  /** A component with a health command that records the instance id it ran for, and a nested binding that shows its own. */
  private static final String IDS = HEAD.replace("binding:\n", """
    binding:
      health:
        args: [@T, write, "{config.hseen}", "{instanceId}"]
    """.replace("@T", T)) + """
        withModel:
          args: [@T, args, "h-{model}"]
          result:
            encoding: handle
            release:
              args: [@T, write, "{config.relid}", "{instanceId}"]
              stdin: {encoding: text, param: handle}
            methods:
              name:
                args: [@T, args, "id-{instanceId}"]
                result: {encoding: text}
    """.replace("@T", T);

  /** A component whose health command exits with the code of its config, so that a later check can fail. */
  private static final String CHECKED = HEAD.replace("binding:\n", """
    binding:
      health:
        args: [@T, exit, "{config.hcode}"]
    """.replace("@T", T)) + """
        withModel:
          args: [@T, args, "h-{model}"]
          result:
            encoding: handle
            methods:
              name:
                args: [@T, args, "name-{handle}"]
                result: {encoding: text}
    """.replace("@T", T);

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  private Tengri mTengri;

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    // the host knows the instances of the shim, so that a handle is turned into the proxy of its instance (JH-D49 point 1)
    mTengri = TestHost.host("process", mShim, new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mFolder.toString().replace('\\', '/'))));
    write("handles", HANDLES);
    write("ids", IDS);
    write("checked", CHECKED);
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
    config.put("hseen", mTemp.resolve("hseen.txt").toString());
    config.put("relid", mTemp.resolve("relid.txt").toString());
    config.put("hcode", "0");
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

  /** The instances that were made for a handle: those whose component is named after the method. */
  private List<InstanceRef> handles() {
    return mShim.running().stream().filter(i -> i.component().componentId().contains("/")).toList();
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
  void ex_d11_a_handle_is_read_from_stdout_and_the_commands_of_the_handle_instance_carry_it() throws Exception {
    HandleApi creator = object(start("handles"));
    HandleApi made = creator.withModel("big");
    assertEquals("name-h-big", made.name());
    // the creator keeps its own methods, and the instance for the handle does not reuse them
    assertEquals("parent", creator.name());
    assertThrows(TengriException.class, () -> made.maybeModel("x"));
  }

  @Test
  void ex_d11_a_handle_is_read_from_a_path_into_json() throws Exception {
    HandleApi made = object(start("json")).withModel("x");
    assertEquals("name-5", made.name());
  }

  @Test
  void ex_d11_the_handle_is_a_placeholder_in_env_and_stdin() throws Exception {
    String env = object(start("viaenv")).withModel("x").name();
    assertTrue(env.contains("TENGRI_HANDLE=e1\n"), env);
    assertEquals("s1", object(start("viastdin")).withModel("x").name());
  }

  @Test
  void ex_d11_a_missing_handle_is_an_empty_optional() throws Exception {
    HandleApi creator = object(start("handles"));
    assertEquals(Optional.empty(), creator.maybeModel("x"));
    assertTrue(handles().isEmpty());
  }

  @Test
  void eo_d35_the_instance_for_a_handle_is_an_ordinary_instance_with_its_own_id_and_component_ref() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("big");
    List<InstanceRef> handles = handles();
    assertEquals(1, handles.size());
    InstanceRef instance = handles.get(0);
    assertEquals(new ComponentRef("handles/withModel", "com.diamondq.tengri.test.HandleApi"), instance.component());
    assertNotEquals(started.instanceId(), instance.instanceId());
    // its capability values start from its own described values, and not from those of its creator
    assertEquals(values(false, 1), instance.capabilities());
    assertEquals(2, mShim.running().size());
    assertEquals(made.name(), ((HandleApi) mShim.resolve(instance)).name());
    // the host finds it, by the component id of the instance and as the instance of its object
    assertEquals(1, mTengri.finder(HandleApi.class).find("(componentId=handles/withModel)").size());
    assertEquals(instance.instanceId(), mTengri.instanceOf(made).orElseThrow().instanceId().replaceFirst("^[^:]*:", ""));
  }

  @Test
  void jh_d49_the_result_is_the_proxy_of_the_instance_that_the_host_knows() throws Exception {
    HandleApi made = object(start("handles")).withModel("big");
    assertSame(made, mShim.resolve(handles().get(0)));
    assertTrue(mTengri.knownInstance(made).isPresent());
  }

  @Test
  void jh_d49_the_instance_ref_of_an_instance_for_a_handle_has_no_parent_instance_id() {
    assertTrue(java.util.Arrays.stream(InstanceRef.class.getRecordComponents()).noneMatch(c -> c.getName().equals(
      "parentInstanceId")));
  }

  @Test
  void jx_d11_the_stop_of_an_instance_for_a_handle_runs_the_release_command_once() throws Exception {
    InstanceRef started = start("handles");
    HandleApi creator = object(started);
    HandleApi made = creator.withModel("big");
    InstanceRef instance = handles().get(0);
    assertEquals(0, released("h-big"));
    mShim.stop(instance);
    mShim.stop(instance);
    assertEquals(1, released("h-big"));
    assertTrue(handles().isEmpty());
    assertThrows(IllegalStateException.class, made::name);
    // the creator goes on
    assertEquals("parent", creator.name());
    assertEquals(1, mShim.running().size());
  }

  @Test
  void eo_d36_the_instance_is_stopped_by_whoever_has_its_proxy_through_the_finder() throws Exception {
    HandleApi made = object(start("handles")).withModel("big");
    var finder = mTengri.finder(HandleApi.class);
    finder.stop(finder.instanceOf(made).orElseThrow());
    assertEquals(1, released("h-big"));
    assertTrue(handles().isEmpty());
    assertThrows(IllegalStateException.class, made::name);
  }

  @Test
  void eo_d35_the_stop_of_the_creator_stops_no_instance_that_it_made() throws Exception {
    InstanceRef started = start("handles");
    HandleApi first = object(started).withModel("a");
    HandleApi second = object(started).withModel("b");
    mShim.stop(started);
    assertEquals(0, released("h-a"));
    assertEquals(0, released("h-b"));
    assertEquals(2, mShim.running().size());
    assertEquals("name-h-a", first.name());
    assertEquals("name-h-b", second.name());
    // the instances end with the close of the host, which releases each
    mShim.close();
    assertEquals(1, released("h-a"));
    assertEquals(1, released("h-b"));
    assertThrows(IllegalStateException.class, first::name);
  }

  @Test
  void eo_d36_the_close_of_the_shim_releases_the_instances_for_handles() throws Exception {
    object(start("handles")).withModel("a");
    mShim.close();
    assertEquals(1, released("h-a"));
  }

  @Test
  void eo_d36_a_second_run_that_gives_the_same_handle_makes_a_second_instance() throws Exception {
    HandleApi creator = object(start("same"));
    HandleApi first = creator.withModel("a");
    HandleApi second = creator.withModel("b");
    List<InstanceRef> handles = handles();
    assertEquals(2, handles.size());
    assertNotEquals(handles.get(0).instanceId(), handles.get(1).instanceId());
    mShim.stop(handles.get(0));
    assertEquals(1, released("same"));
    assertThrows(IllegalStateException.class, first::name);
    assertEquals("name-same", second.name());
    mShim.stop(handles.get(1));
    assertEquals(2, released("same"));
  }

  @Test
  void eo_d35_an_instance_for_a_handle_may_make_another_and_each_is_independent() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    HandleApi inner = made.withModel("b");
    assertEquals("name-i-b", inner.name());
    List<InstanceRef> handles = handles();
    assertEquals(2, handles.size());
    mShim.stop(handles.get(0));
    // the stop of the first runs its own release, and the second goes on
    assertEquals(1, released("h-a"));
    assertEquals(0, released("i-b"));
    assertEquals("name-i-b", inner.name());
    assertEquals(1, handles().size());
    mShim.stop(handles.get(1));
    assertEquals(1, released("i-b"));
    assertTrue(handles().isEmpty());
  }

  @Test
  void ex_d11_a_binding_with_no_nested_methods_gives_an_instance_whose_methods_are_unavailable() throws Exception {
    HandleApi made = object(start("bare")).withModel("a");
    assertEquals(1, handles().size());
    assertThrows(TengriException.class, made::name);
    mShim.stop(handles().get(0));
    assertFalse(Files.exists(mTemp.resolve("rel.txt")));
  }

  @Test
  void eo_d35_an_instance_for_a_handle_is_restarted_as_any_other() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    InstanceRef instance = handles().get(0);
    mShim.restart(instance);
    // the handle stays, and nothing is released
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", made.name());
    assertEquals(1, handles().size());
    assertEquals(instance.instanceId(), handles().get(0).instanceId());
  }

  @Test
  void eo_d35_an_instance_for_a_handle_is_reconfigured_as_any_other() throws Exception {
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    mShim.reconfigure(instance, config());
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", made.name());
    assertEquals(1, handles().size());
    mShim.stop(instance);
    assertEquals(1, released("h-a"));
  }

  @Test
  void ex_d20_the_instance_id_in_a_nested_method_is_the_id_of_the_handle_instance() throws Exception {
    InstanceRef creator = start("ids");
    HandleApi made = object(creator).withModel("a");
    InstanceRef instance = handles().get(0);
    assertNotEquals(creator.instanceId(), instance.instanceId());
    assertEquals("id-" + instance.instanceId(), made.name());
  }

  @Test
  void ex_d20_the_instance_id_in_the_release_is_the_id_of_the_handle_instance() throws Exception {
    InstanceRef creator = start("ids");
    object(creator).withModel("a");
    InstanceRef instance = handles().get(0);
    mShim.stop(instance);
    assertEquals(instance.instanceId(), Files.readString(mTemp.resolve("relid.txt"), StandardCharsets.UTF_8));
    assertNotEquals(creator.instanceId(), instance.instanceId());
  }

  @Test
  void eo_d37_a_restart_of_an_instance_for_a_handle_runs_the_health_command_of_its_component() throws Exception {
    InstanceRef creator = start("ids");
    object(creator).withModel("a");
    InstanceRef instance = handles().get(0);
    // the start of the creator ran the health command, and the new handle instance did not
    assertEquals(creator.instanceId(), Files.readString(mTemp.resolve("hseen.txt"), StandardCharsets.UTF_8));
    mShim.restart(instance);
    assertEquals(instance.instanceId(), Files.readString(mTemp.resolve("hseen.txt"), StandardCharsets.UTF_8));
  }

  @Test
  void eo_d37_a_reconfigure_of_an_instance_for_a_handle_runs_the_health_command_of_its_component() throws Exception {
    InstanceRef creator = start("ids");
    object(creator).withModel("a");
    InstanceRef instance = handles().get(0);
    mShim.reconfigure(instance, config());
    assertEquals(instance.instanceId(), Files.readString(mTemp.resolve("hseen.txt"), StandardCharsets.UTF_8));
  }

  @Test
  void eo_d37_a_failing_health_command_fails_the_reconfigure_and_keeps_the_instance_for_a_handle() throws Exception {
    HandleApi made = object(start("checked")).withModel("a");
    InstanceRef instance = handles().get(0);
    Map<String, String> bad = new LinkedHashMap<>(config().settings());
    bad.put("hcode", "1");
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(instance, new ComponentConfig(bad)));
    assertEquals(1, handles().size());
    assertEquals("name-h-a", made.name());
    // the old config stands, so a restart passes the health check again
    mShim.restart(instance);
    assertEquals("name-h-a", made.name());
  }

  @Test
  void eo_d35_a_failed_reconfigure_of_an_instance_for_a_handle_keeps_it_as_it_was() throws Exception {
    HandleApi made = object(start("handles")).withModel("a");
    InstanceRef instance = handles().get(0);
    Map<String, String> bad = new LinkedHashMap<>(config().settings());
    bad.put("java", mTemp.resolve("no-such-program").toString());
    assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(instance, new ComponentConfig(bad)));
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", made.name());
  }

  @Test
  void eo_d35_a_restart_of_the_creator_stops_and_releases_no_instance_that_it_made() throws Exception {
    InstanceRef started = start("handles");
    HandleApi creator = object(started);
    HandleApi made = creator.withModel("a");
    HandleApi inner = made.withModel("b");
    mShim.restart(started);
    assertEquals(0, released("h-a"));
    assertEquals(0, released("i-b"));
    assertEquals(2, handles().size());
    assertEquals("name-h-a", made.name());
    assertEquals("name-i-b", inner.name());
    assertEquals("parent", creator.name());
    // the creator makes a new one, and the others stay
    assertEquals("name-h-c", creator.withModel("c").name());
    assertEquals(3, handles().size());
  }

  @Test
  void eo_d35_a_reconfigure_of_the_creator_stops_and_releases_no_instance_that_it_made() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    mShim.reconfigure(started, config());
    assertEquals(0, released("h-a"));
    assertEquals(1, handles().size());
    assertEquals("name-h-a", made.name());
    assertEquals("name-h-d", object(started).withModel("d").name());
  }

  @Test
  void eo_d30_a_restart_of_the_creator_whose_capabilities_call_fails_leaves_the_instances_running() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    reply("reply.json", "this is not json");
    assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    // EO-D30 point 2: the old capability values and the old config are kept
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), mShim.running().stream().filter(i -> i.instanceId().equals(started.instanceId()))
      .findFirst().orElseThrow().capabilities());
    assertEquals(1, handles().size());
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", made.name());
  }

  @Test
  void eo_d35_a_failed_reconfigure_of_the_creator_leaves_the_instances_running() throws Exception {
    InstanceRef started = start("handles");
    HandleApi made = object(started).withModel("a");
    Map<String, String> bad = new LinkedHashMap<>(config().settings());
    bad.put("java", mTemp.resolve("no-such-program").toString());
    assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(started, new ComponentConfig(bad)));
    assertEquals(1, handles().size());
    assertEquals(0, released("h-a"));
    assertEquals("name-h-a", made.name());
  }

  @Test
  void ex_d17_a_nested_report_asks_the_instance_for_a_handle_with_its_own_described_values() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    reply("creply.json", "{\"streaming\":false,\"limit\":9}");
    InstanceRef started = start("handles");
    assertEquals(values(true, 5), started.capabilities());
    object(started).withModel("a");
    // the described values of the contract, and not the values that its creator reported (EO-D36 point 4)
    assertEquals(Map.of("streaming", false, "limit", 1L), Json.parse(Files.readString(mTemp.resolve("cseen.txt")).trim()));
    assertEquals(values(false, 9), handles().get(0).capabilities());
    // the creator keeps its own
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d36_an_instance_with_no_answer_keeps_its_described_values_and_not_those_of_its_creator() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    object(start("handles")).withModel("a");
    assertEquals(values(false, 1), handles().get(0).capabilities());
  }

  @Test
  void ex_d15_a_nested_binding_with_no_report_gives_no_answer_and_keeps_its_described_values() throws Exception {
    reply("reply.json", "{\"streaming\":true,\"limit\":5}");
    reply("creply.json", "{\"streaming\":false,\"limit\":9}");
    HandleApi made = object(start("handles")).withModel("a");
    made.withModel("b");
    assertEquals(2, handles().size());
    // the inner instance has no report: it has its own described values, and not those of the instance that made it
    assertEquals(values(false, 1), handles().get(1).capabilities());
  }

  @Test
  void ex_d15_a_failing_report_of_a_new_instance_releases_the_handle_and_makes_no_instance() throws Exception {
    reply("creply.json", "this is not json");
    HandleApi creator = object(start("handles"));
    assertThrows(TengriException.class, () -> creator.withModel("a"));
    assertTrue(handles().isEmpty());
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
  void ex_d11_a_nested_method_with_a_placeholder_that_is_no_parameter_is_a_failing_candidate() {
    assertThrows(com.diamondq.tengri.shim.ComponentFailedException.class, () -> mShim.describe(new ComponentRef("badnested", "com.diamondq.tengri.test.HandleApi")));
  }
}
