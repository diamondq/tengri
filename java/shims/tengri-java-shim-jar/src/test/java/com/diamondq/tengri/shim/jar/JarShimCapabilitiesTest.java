package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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

/** The Tengri JAR shim asks an instance through TengriCapabilityReporter (EO-D23, EO-D33, JH-D43, JT-D8 point 3). */
class JarShimCapabilitiesTest {

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarShim mShim;

  @BeforeEach
  void setUp() throws IOException {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
  }

  @AfterEach
  void tearDown() {
    if (mShim != null) mShim.close();
  }

  private static final String CAP = "com.diamondq.tengri.shim.jar.CapApi.CapApiCapabilities";

  private static final String HEAD = "package p; import com.diamondq.tengri.shim.ComponentConfig; public class ";

  /**
   * A CapApi object that answers with s and l from its config (no answer without l, and a failure with bad=true), and
   * that records the described values it was asked with in the system property named by "rec".
   */
  private static String answering(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.CapApi, com.diamondq.tengri.TengriCapabilityReporter<" + CAP + "> { final ComponentConfig c; public " + cls
      + "(ComponentConfig c) { this.c = c; } public String ping() { return \"pong\"; } public " + CAP
      + " reported(" + CAP + " d) { if (\"true\".equals(c.settings().get(\"bad\"))) throw new "
      + "IllegalStateException(\"no\"); String rec = c.settings().get(\"rec\"); if (rec != null) System.setProperty(rec, "
      + "d.streaming() + \":\" + d.limit()); String l = c.settings().get(\"l\"); if (l == null) return null; return new "
      + CAP + "(\"true\".equals(c.settings().get(\"s\")), Long.parseLong(l)); } }";
  }

  /** A CapApi object that does not implement the reporter interface but has a method named capabilities. */
  private static String optional(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.CapApi { public " + cls
      + "(ComponentConfig c) { } public String ping() { return \"pong\"; } public " + CAP + " capabilities(" + CAP
      + " d) { return new " + CAP + "(true, 99); } }";
  }

  private static String plain(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.Greeter { public " + cls
      + "(ComponentConfig c) { } public String greet() { return \"hi\"; } }";
  }

  private static String classpath() throws Exception {
    Path a = Paths.get(Greeter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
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

  /** Writes a JAR with one component "a" of the contract, with the capabilities header. */
  private void jar(String cls, String source, String iface, String contractId, String caps) throws Exception {
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Components", "a");
    mf.getMainAttributes().putValue("Tengri-Component-a-Interface", iface);
    mf.getMainAttributes().putValue("Tengri-Component-a-ContractId", contractId);
    mf.getMainAttributes().putValue("Tengri-Component-a-Class", "p." + cls);
    mf.getMainAttributes().putValue("Tengri-Component-a-Capabilities", caps);
    try (OutputStream os = Files.newOutputStream(mFolder.resolve(cls + ".jar"));
      JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : compile(cls, source).entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
  }

  private void capJar(String cls) throws Exception {
    jar(cls, answering(cls), CapApi.class.getName(), "com.diamondq.tengri.test.CapApi", "streaming=false,limit=1");
  }

  private JarShim shim() throws Exception {
    mShim = new JarShim();
    mShim.configShim(new ShimConfig(Map.of("folder", mFolder.toString())));
    return mShim;
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new CapApi.CapApiCapabilities(streaming, limit).toValues();
  }

  private static ComponentConfig cfg(boolean streaming, long limit) {
    return new ComponentConfig(Map.of("s", Boolean.toString(streaming), "l", Long.toString(limit)));
  }

  private static ComponentRef ref() {
    return new ComponentRef("a", "com.diamondq.tengri.test.CapApi");
  }

  @Test
  void eo_d23_an_answer_replaces_the_values_before_start_returns() throws Exception {
    capJar("Ans");
    shim();
    ComponentConfig config = new ComponentConfig(Map.of("s", "true", "l", "5", "rec", "tengri.jt.i3.asked"));
    InstanceRef started = mShim.start(ref(), config);
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    // the call carried the described values of the manifest
    assertEquals("false:1", System.getProperty("tengri.jt.i3.asked"));
    // the values of the component stay the described ones
    assertEquals(values(false, 1), mShim.describe(ref()).capabilities());
  }

  @Test
  void jt_d8_a_component_that_does_not_implement_the_reporter_keeps_the_described_values() throws Exception {
    capJar("Ans");
    shim();
    InstanceRef started = mShim.start(ref(), new ComponentConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void jt_d8_a_component_without_the_reporter_gets_no_call() throws Exception {
    jar("Pl", plain("Pl"), Greeter.class.getName(), "com.diamondq.tengri.test.Greeter", "k=true");
    shim();
    InstanceRef started = mShim.start(new ComponentRef("a", "com.diamondq.tengri.test.Greeter"), new ComponentConfig(Map.of()));
    assertEquals(Map.of("k", new CapabilityValue(true, null, null, null)), started.capabilities());
  }

  @Test
  void eo_d33_a_method_named_capabilities_is_not_called() throws Exception {
    jar("Opt", optional("Opt"), CapApi.class.getName(), "com.diamondq.tengri.test.CapApi", "streaming=false,limit=1");
    shim();
    InstanceRef started = mShim.start(ref(), new ComponentConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
  }

  @Test
  void eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again() throws Exception {
    capJar("Ans");
    shim();
    InstanceRef started = mShim.start(ref(), cfg(true, 5));
    mShim.reconfigure(started, cfg(false, 9));
    assertEquals(values(false, 9), mShim.running().get(0).capabilities());
    mShim.restart(started);
    assertEquals(values(false, 9), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d23_a_reconfigure_with_no_answer_goes_back_to_the_described_values() throws Exception {
    capJar("Ans");
    shim();
    InstanceRef started = mShim.start(ref(), cfg(true, 5));
    assertEquals(values(true, 5), started.capabilities());
    mShim.reconfigure(started, new ComponentConfig(Map.of()));
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void jt_d8_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    capJar("Ans");
    shim();
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref(), new ComponentConfig(Map.of("bad", "true"))));
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
  }

  /** A CapApi object whose reported() fails while the system property jt.bad is set. */
  private static String flaky(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.CapApi, com.diamondq.tengri.TengriCapabilityReporter<" + CAP
      + "> { public " + cls + "(ComponentConfig c) { } public String ping() { return \"pong\"; } public " + CAP + " reported("
      + CAP + " d) { if (System.getProperty(\"jt.bad\") != null) throw new IllegalStateException(\"no\"); return new " + CAP
      + "(true, 5); } }";
  }

  @Test
  void jh_d69_a_restart_whose_capabilities_call_fails_removes_the_instance() throws Exception {
    jar("Flaky", flaky("Flaky"), CapApi.class.getName(), "com.diamondq.tengri.test.CapApi", "streaming=false,limit=1");
    shim();
    InstanceRef started = mShim.start(ref(), new ComponentConfig(Map.of()));
    Object object = mShim.resolve(started);
    System.setProperty("jt.bad", "yes");
    try {
      assertThrows(ComponentFailedException.class, () -> mShim.restart(started));
    }
    finally {
      System.clearProperty("jt.bad");
    }
    assertTrue(mShim.running().isEmpty());
    assertThrows(IllegalStateException.class, () -> ((CapApi) object).ping());
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(started));
    assertThrows(InstanceNotFoundException.class, () -> mShim.reconfigure(started, new ComponentConfig(Map.of())));
    mShim.stop(started);
    assertEquals(0, mShim.openLoaders());
    // the way back is a new instance
    assertEquals(values(true, 5), mShim.start(ref(), new ComponentConfig(Map.of())).capabilities());
  }

  @Test
  void jt_d8_a_failing_reconfigure_keeps_the_old_object_config_and_values() throws Exception {
    capJar("Ans");
    shim();
    InstanceRef started = mShim.start(ref(), cfg(true, 5));
    Object before = mShim.resolve(started);
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(started, new ComponentConfig(Map.of("bad",
      "true"))));
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    assertTrue(before == mShim.resolve(started));
    // the old config is kept: a restart answers as before
    mShim.restart(started);
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
  }

  @Test
  void jt_d8_find_sees_the_answer_of_the_instance() throws Exception {
    capJar("Ans");
    Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mFolder.toString())))
      .build();
    ComponentFinder<CapApi> finder = tengri.finder(CapApi.class);
    InstanceEntry<CapApi> started = finder.acquire("(!(zz=true))", StartPolicy.ALWAYS, cfg(true, 7)).orElseThrow();
    assertEquals(values(true, 7), started.ref().capabilities());
    // the filter sees the answer (limit 7), not the described value (limit 1)
    assertEquals(1, finder.find("(limit>=5)").size());
    assertEquals(0, finder.find("(limit<=1)").size());
    List<InstanceEntry<CapApi>> found = new ArrayList<>(finder.find("(streaming=true)"));
    assertEquals(values(true, 7), found.get(0).ref().capabilities());
    finder.stop(started);
  }
}
