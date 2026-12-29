package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Tengri JAR shim checks the rules of the capabilities (ES-D25 point 3, ES-D26, EO-D30). */
class JarPluginShimRulesTest {

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarPluginShim mShim;

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("plugins"));
  }

  @AfterEach
  void tearDown() {
    if (mShim != null) mShim.close();
  }

  private static final String REC = "com.diamondq.tengri.shim.jar.RuleApi.RuleApiCapabilities";

  /** A RuleApi object that answers with lo, hi and label from its config. */
  private static String answering(String cls) {
    return "package p; import com.diamondq.tengri.shim.PluginConfig; public class " + cls
      + " implements com.diamondq.tengri.shim.jar.RuleApi { final PluginConfig c; public " + cls
      + "(PluginConfig c) { this.c = c; } public String ping() { return \"pong\"; } public " + REC + " capabilities("
      + REC + " d) { if (\"true\".equals(System.getProperty(\"tengri.es_d25.break\"))) return new " + REC
      + "(9, 2, null); return new " + REC + "(Long.parseLong(c.settings().get(\"lo\")), Long.parseLong(c.settings()"
      + ".get(\"hi\")), c.settings().get(\"label\")); } }";
  }

  private static String classpath() throws Exception {
    Path a = Paths.get(RuleApi.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path b = Paths.get(PluginConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    return a + File.pathSeparator + b;
  }

  private Map<String, byte[]> compile(String cls, String source) throws Exception {
    Path src = Files.createTempDirectory(mTemp, "src");
    Path out = Files.createTempDirectory(mTemp, "out");
    Path f = src.resolve("p/" + cls + ".java");
    Files.createDirectories(f.getParent());
    Files.writeString(f, source);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler);
    assertEquals(0, compiler.run(null, null, null, "-d", out.toString(), "-cp", classpath(), f.toString()));
    Map<String, byte[]> result = new LinkedHashMap<>();
    try (var walk = Files.walk(out)) {
      for (Path p : walk.filter(Files::isRegularFile).collect(Collectors.toList()))
        result.put(out.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
    }
    return result;
  }

  /** Writes a JAR with the plugin "id" of RuleApi and the capabilities header. */
  private void jar(String id, String caps) throws Exception {
    String cls = "Pl" + id;
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Plugins", id);
    mf.getMainAttributes().putValue("Tengri-Plugin-" + id + "-Interface", RuleApi.class.getName());
    mf.getMainAttributes().putValue("Tengri-Plugin-" + id + "-InterfaceId", "RuleApi");
    mf.getMainAttributes().putValue("Tengri-Plugin-" + id + "-Class", "p." + cls);
    mf.getMainAttributes().putValue("Tengri-Plugin-" + id + "-Capabilities", caps);
    try (OutputStream os = Files.newOutputStream(mFolder.resolve(cls + ".jar"));
      JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : compile(cls, answering(cls)).entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
  }

  private JarPluginShim shim() throws Exception {
    mShim = new JarPluginShim();
    mShim.configShim(new PluginShimConfig(Map.of("folder", mFolder.toString())));
    return mShim;
  }

  private static Map<String, CapabilityValue> values(long lo, long hi, String label) {
    return new RuleApi.RuleApiCapabilities(lo, hi, label).toValues();
  }

  private static PluginConfig cfg(long lo, long hi, String label) {
    return label == null ? new PluginConfig(Map.of("lo", Long.toString(lo), "hi", Long.toString(hi))) : new PluginConfig(
      Map.of("lo", Long.toString(lo), "hi", Long.toString(hi), "label", label));
  }

  private static PluginRef ref(String id) {
    return new PluginRef(id, "RuleApi");
  }

  @Test
  void es_d25_a_descriptor_that_breaks_a_rule_is_not_offered() throws Exception {
    jar("bad", "low=5,high=1");
    jar("good", "low=1,high=5");
    shim();
    assertEquals(1, mShim.discover(null).plugins().size());
    assertEquals("good", mShim.discover(null).plugins().get(0).pluginId());
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(ref("bad")));
    assertEquals(values(1, 5, null), mShim.describe(ref("good")).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_start() throws Exception {
    jar("good", "low=1,high=5");
    shim();
    assertThrows(PluginFailedException.class, () -> mShim.start(ref("good"), cfg(9, 2, null)));
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_reconfigure_and_keeps_the_old_values() throws Exception {
    jar("good", "low=1,high=5");
    shim();
    PluginInstance started = mShim.start(ref("good"), cfg(2, 3, "x"));
    assertEquals(values(2, 3, "x"), started.capabilities());
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(started, cfg(9, 2, "y")));
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
    // the old config is kept: a restart answers as before
    mShim.restart(started);
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_restart() throws Exception {
    jar("good", "low=1,high=5");
    shim();
    PluginInstance started = mShim.start(ref("good"), cfg(2, 3, "x"));
    // the plugin breaks the rule from now on
    System.setProperty("tengri.es_d25.break", "true");
    try {
      assertThrows(PluginFailedException.class, () -> mShim.restart(started));
    }
    finally {
      System.clearProperty("tengri.es_d25.break");
    }
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
  }

  @Test
  void es_d26_an_absent_optional_value_in_an_answer_is_left_out() throws Exception {
    jar("good", "low=1,high=5,label=d");
    shim();
    PluginInstance started = mShim.start(ref("good"), cfg(2, 3, null));
    assertFalse(started.capabilities().containsKey("label"));
    assertEquals(values(2, 3, null), started.capabilities());
    assertEquals(values(1, 5, "d"), mShim.describe(ref("good")).capabilities());
  }
}
