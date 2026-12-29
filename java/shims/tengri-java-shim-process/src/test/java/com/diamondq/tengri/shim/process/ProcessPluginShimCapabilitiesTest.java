package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The process shim asks an instance for its capabilities (EO-D23, JX-D11 point 3). */
class ProcessPluginShimCapabilitiesTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final String HELPER = ToolHelper.class.getName();

  @TempDir
  Path mTemp;

  private Path mSeen;

  private Path mReply;

  private final ProcessPluginShim mShim = new ProcessPluginShim();

  @BeforeEach
  void setUp() throws Exception {
    Path folder = Files.createDirectory(mTemp.resolve("plugins"));
    mSeen = mTemp.resolve("seen.txt");
    mReply = mTemp.resolve("reply.json");
    mShim.configShim(new PluginShimConfig(Map.of(ProcessPluginShim.ENTRY_FOLDERS, folder.toString())));
    String ping = "    ping:\n      args: [-cp, \"{config.cp}\", " + HELPER + ", args, pong]\n      result: {encoding: text}\n";
    String caps = "    capabilities:\n      args: [-cp, \"{config.cp}\", " + HELPER + ", capture, \"{config.seen}\", "
      + "\"{config.reply}\"]\n      stdin: {encoding: json, param: described}\n      result: {encoding: json}\n";
    write(folder, "mapped", ping + caps);
    write(folder, "unmapped", ping);
  }

  private static void write(Path folder, String id, String methods) throws Exception {
    Files.writeString(folder.resolve(id + ".yaml"), "pluginId: " + id + "\ninterfaceId: CapApi\njavaInterface: "
      + CapApi.class.getName() + "\ncapabilities: {streaming: false, limit: 1}\nbinding:\n  program: {name: java, "
      + "config: java}\n  methods:\n" + methods, StandardCharsets.UTF_8);
  }

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private PluginConfig config() {
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", classesDir());
    config.put("seen", mSeen.toString());
    config.put("reply", mReply.toString());
    return new PluginConfig(config);
  }

  private PluginInstance start(String id) throws Exception {
    return mShim.start(new PluginRef(id, "CapApi"), config());
  }

  private void reply(String json) throws Exception {
    Files.writeString(mReply, json, StandardCharsets.UTF_8);
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new CapApi.CapApiCapabilities(streaming, limit).toValues();
  }

  private int seen() throws Exception {
    return Files.exists(mSeen) ? Files.readAllLines(mSeen).size() : 0;
  }

  @Test
  void eo_d23_an_answer_replaces_the_values_before_start_returns() throws Exception {
    reply("{\"streaming\":true,\"limit\":5}");
    PluginInstance started = start("mapped");
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    // the call carried the described values of the descriptor
    assertEquals(1, seen());
    assertEquals(Map.of("streaming", false, "limit", 1L), Json.parse(Files.readAllLines(mSeen).get(0)));
  }

  @Test
  void jx_d11_an_unmapped_capabilities_method_gives_no_answer_and_runs_no_process() throws Exception {
    PluginInstance started = start("unmapped");
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
    assertFalse(Files.exists(mSeen));
  }

  @Test
  void eo_d23_an_absent_answer_leaves_the_described_values() throws Exception {
    PluginInstance started = start("mapped");
    assertEquals(1, seen());
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again() throws Exception {
    reply("{\"streaming\":true,\"limit\":5}");
    PluginInstance started = start("mapped");
    reply("{\"streaming\":false,\"limit\":9}");
    mShim.reconfigure(started, config());
    assertEquals(values(false, 9), mShim.running().get(0).capabilities());
    reply("{\"streaming\":true,\"limit\":2}");
    mShim.restart(started);
    assertEquals(values(true, 2), mShim.running().get(0).capabilities());
    assertEquals(3, seen());
  }

  @Test
  void jx_d11_a_restart_with_no_answer_goes_back_to_the_described_values() throws Exception {
    reply("{\"streaming\":true,\"limit\":5}");
    PluginInstance started = start("mapped");
    reply("null");
    mShim.restart(started);
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  private PluginConfig configWithReply(Path reply) {
    Map<String, String> config = new LinkedHashMap<>(config().settings());
    config.put("reply", reply.toString());
    return new PluginConfig(config);
  }

  @Test
  void eo_d30_a_failing_restart_keeps_the_old_values_and_the_instance_still_answers() throws Exception {
    reply("{\"streaming\":true,\"limit\":5}");
    PluginInstance started = start("mapped");
    reply("this is not json");
    assertThrows(PluginFailedException.class, () -> mShim.restart(started));
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    assertEquals("pong", ((CapApi) mShim.resolve(started)).ping());
    // the instance is not dropped: a later restart with a good answer works
    reply("{\"streaming\":false,\"limit\":7}");
    mShim.restart(started);
    assertEquals(values(false, 7), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d30_a_failing_reconfigure_keeps_the_old_config_and_values() throws Exception {
    reply("{\"streaming\":true,\"limit\":5}");
    PluginInstance started = start("mapped");
    Path other = mTemp.resolve("other-reply.json");
    Files.writeString(other, "this is not json", StandardCharsets.UTF_8);
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(started, configWithReply(other)));
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    assertEquals("pong", ((CapApi) mShim.resolve(started)).ping());
    // a restart uses the stored config: it is the old one, whose reply file is good
    reply("{\"streaming\":false,\"limit\":8}");
    mShim.restart(started);
    assertEquals(values(false, 8), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d30_an_answer_that_does_not_fit_the_typed_record_fails_a_reconfigure_the_same_way() throws Exception {
    reply("{\"streaming\":true,\"limit\":5}");
    PluginInstance started = start("mapped");
    Path other = mTemp.resolve("other-reply.json");
    Files.writeString(other, "{\"streaming\":\"yes\"}", StandardCharsets.UTF_8);
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(started, configWithReply(other)));
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    assertEquals("pong", ((CapApi) mShim.resolve(started)).ping());
  }

  @Test
  void eo_d30_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    reply("{\"streaming\":\"yes\"}");
    assertThrows(PluginFailedException.class, () -> start("mapped"));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jx_d11_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    reply("this is not json");
    assertThrows(PluginFailedException.class, () -> start("mapped"));
    assertTrue(mShim.running().isEmpty());
  }
}
