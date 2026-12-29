package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginNotFoundException;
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

/** The process shim checks the rules of the capabilities (ES-D25 point 3, ES-D26, EO-D30). */
class ProcessPluginShimRulesTest {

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
    String methods = "    ping:\n      args: [-cp, \"{config.cp}\", " + HELPER + ", args, pong]\n      result: {encoding: text}\n"
      + "    capabilities:\n      args: [-cp, \"{config.cp}\", " + HELPER + ", capture, \"{config.seen}\", "
      + "\"{config.reply}\"]\n      stdin: {encoding: json, param: described}\n      result: {encoding: json}\n";
    write(folder, "good", "{low: 1, high: 5}", methods);
    write(folder, "bad", "{low: 5, high: 1}", methods);
  }

  private static void write(Path folder, String id, String capabilities, String methods)
    throws Exception {
    Files.writeString(folder.resolve(id + ".yaml"), "pluginId: " + id + "\ninterfaceId: RuleApi\njavaInterface: "
      + RuleApi.class.getName() + "\ncapabilities: " + capabilities + "\nbinding:\n  program: {name: java, "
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

  private PluginInstance start(String id)
    throws Exception {
    return mShim.start(new PluginRef(id, "RuleApi"), config());
  }

  private void reply(String json)
    throws Exception {
    Files.writeString(mReply, json, StandardCharsets.UTF_8);
  }

  private static Map<String, CapabilityValue> values(long lo, long hi, String label) {
    return new RuleApi.RuleApiCapabilities(lo, hi, label).toValues();
  }

  @Test
  void es_d25_a_descriptor_that_breaks_a_rule_is_not_offered() throws Exception {
    assertEquals(1, mShim.discover(null).plugins().size());
    assertEquals("good", mShim.discover(null).plugins().get(0).pluginId());
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(new PluginRef("bad", "RuleApi")));
    assertEquals(values(1, 5, null), mShim.describe(new PluginRef("good", "RuleApi")).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_start() throws Exception {
    reply("{\"low\":9,\"high\":2}");
    assertThrows(PluginFailedException.class, () -> start("good"));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_restart_and_reconfigure_and_keeps_the_old_values() throws Exception {
    reply("{\"low\":2,\"high\":3,\"label\":\"x\"}");
    PluginInstance started = start("good");
    assertEquals(values(2, 3, "x"), started.capabilities());
    reply("{\"low\":9,\"high\":2}");
    assertThrows(PluginFailedException.class, () -> mShim.restart(started));
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(started, config()));
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
  }

  @Test
  void es_d26_an_absent_optional_value_in_an_answer_is_left_out() throws Exception {
    reply("{\"low\":2,\"high\":3}");
    PluginInstance started = start("good");
    assertFalse(started.capabilities().containsKey("label"));
    assertEquals(values(2, 3, null), started.capabilities());
  }
}
