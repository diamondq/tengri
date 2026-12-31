package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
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
class JarShimRulesTest {

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarShim mShim;

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
  }

  @AfterEach
  void tearDown() {
    if (mShim != null) mShim.close();
  }

  private static final String REC = "com.diamondq.tengri.shim.jar.RuleApi.RuleApiCapabilities";

  /** A RuleApi object that answers with lo, hi and label from its config. */
  private static String answering(String cls) {
    return "package p; import com.diamondq.tengri.shim.ComponentConfig; public class " + cls
      + " implements com.diamondq.tengri.shim.jar.RuleApi, com.diamondq.tengri.TengriCapabilityReporter<" + REC + "> { final ComponentConfig c; public " + cls
      + "(ComponentConfig c) { this.c = c; } public String ping() { return \"pong\"; } public " + REC + " reported("
      + REC + " d) { if (\"true\".equals(System.getProperty(\"tengri.es_d25.break\"))) return new " + REC
      + "(9, 2, null); return new " + REC + "(Long.parseLong(c.settings().get(\"lo\")), Long.parseLong(c.settings()"
      + ".get(\"hi\")), c.settings().get(\"label\")); } }";
  }

  private static String classpath() throws Exception {
    Path a = Paths.get(RuleApi.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path b = Paths.get(ComponentConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI());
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

  /** Writes a JAR with the component "id" of RuleApi and the capabilities header. */
  private void jar(String id, String caps) throws Exception {
    String cls = "Pl" + id;
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Components", id);
    mf.getMainAttributes().putValue("Tengri-Component-" + id + "-Interface", RuleApi.class.getName());
    mf.getMainAttributes().putValue("Tengri-Component-" + id + "-ContractId", "com.diamondq.tengri.test.RuleApi");
    mf.getMainAttributes().putValue("Tengri-Component-" + id + "-Class", "p." + cls);
    mf.getMainAttributes().putValue("Tengri-Component-" + id + "-Capabilities", caps);
    try (OutputStream os = Files.newOutputStream(mFolder.resolve(cls + ".jar"));
      JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : compile(cls, answering(cls)).entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
  }

  private JarShim shim() throws Exception {
    mShim = new JarShim();
    mShim.configShim(new ShimConfig(Map.of("folder", mFolder.toString())));
    return mShim;
  }

  private static Map<String, CapabilityValue> values(long lo, long hi, String label) {
    return new RuleApi.RuleApiCapabilities(lo, hi, label).toValues();
  }

  private static ComponentConfig cfg(long lo, long hi, String label) {
    return label == null ? new ComponentConfig(Map.of("lo", Long.toString(lo), "hi", Long.toString(hi))) : new ComponentConfig(
      Map.of("lo", Long.toString(lo), "hi", Long.toString(hi), "label", label));
  }

  private static ComponentRef ref(String id) {
    return new ComponentRef(id, "com.diamondq.tengri.test.RuleApi");
  }

  @Test
  void es_d39_a_descriptor_that_breaks_a_rule_is_a_failing_candidate() throws Exception {
    jar("bad", "low=5,high=1");
    jar("good", "low=1,high=5");
    shim();
    // JT-D10 point 1: the component that breaks a rule is listed, and its describe and start fail
    assertEquals(2, mShim.discover(null).components().size());
    assertEquals("bad", mShim.discover(null).components().get(0).componentId());
    assertEquals("good", mShim.discover(null).components().get(1).componentId());
    // ES-D39 point 1: the reason names the JAR, the component and the rule
    ComponentFailedException described = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref("bad")));
    assertTrue(described.reason().contains("Plbad.jar") && described.reason().contains("'bad'")
      && described.reason().contains("ordered"), described.reason());
    ComponentFailedException started = assertThrows(ComponentFailedException.class,
      () -> mShim.start(ref("bad"), cfg(1, 5, null)));
    assertTrue(started.reason().contains("Plbad.jar") && started.reason().contains("'bad'")
      && started.reason().contains("ordered"), started.reason());
    assertEquals(values(1, 5, null), mShim.describe(ref("good")).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_start() throws Exception {
    jar("good", "low=1,high=5");
    shim();
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref("good"), cfg(9, 2, null)));
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_reconfigure_and_keeps_the_old_values() throws Exception {
    jar("good", "low=1,high=5");
    shim();
    InstanceRef started = mShim.start(ref("good"), cfg(2, 3, "x"));
    assertEquals(values(2, 3, "x"), started.capabilities());
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(started, cfg(9, 2, "y")));
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
    // the old config is kept: a restart answers as before
    mShim.restart(started);
    assertEquals(values(2, 3, "x"), mShim.running().get(0).capabilities());
  }

  @Test
  void es_d25_an_answer_that_breaks_a_rule_fails_restart_and_removes_the_instance() throws Exception {
    jar("good", "low=1,high=5");
    shim();
    InstanceRef started = mShim.start(ref("good"), cfg(2, 3, "x"));
    // the component breaks the rule from now on
    System.setProperty("tengri.es_d25.break", "true");
    try {
      assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    }
    finally {
      System.clearProperty("tengri.es_d25.break");
    }
    // JH-D69 point 1: the old object was closed, so the failed restart removed the instance
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void es_d26_an_absent_optional_value_in_an_answer_is_left_out() throws Exception {
    jar("good", "low=1,high=5,label=d");
    shim();
    InstanceRef started = mShim.start(ref("good"), cfg(2, 3, null));
    assertFalse(started.capabilities().containsKey("label"));
    assertEquals(values(2, 3, null), started.capabilities());
    assertEquals(values(1, 5, "d"), mShim.describe(ref("good")).capabilities());
  }
}
