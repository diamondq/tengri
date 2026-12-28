package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriInstance;
import com.diamondq.tengri.TengriProvider;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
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

/** The Tengri JAR shim asks an instance for its capabilities (EO-D23, JT-D8 point 3). */
class JarPluginShimCapabilitiesTest {

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarPluginShim mShim;

  @BeforeEach
  void setUp() throws IOException {
    mFolder = Files.createDirectory(mTemp.resolve("plugins"));
  }

  @AfterEach
  void tearDown() {
    if (mShim != null) mShim.close();
  }

  private static final String CAP = "com.diamondq.tengri.shim.jar.CapApi.CapApiCapabilities";

  private static final String HEAD = "package p; import com.diamondq.tengri.shim.PluginConfig; public class ";

  /**
   * A CapApi object that answers with s and l from its config (no answer without l, and a failure with bad=true), and
   * that records the described values it was asked with in the system property named by "rec".
   */
  private static String answering(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.CapApi { final PluginConfig c; public " + cls
      + "(PluginConfig c) { this.c = c; } public String ping() { return \"pong\"; } public " + CAP
      + " capabilities(" + CAP + " d) { if (\"true\".equals(c.settings().get(\"bad\"))) throw new "
      + "IllegalStateException(\"no\"); String rec = c.settings().get(\"rec\"); if (rec != null) System.setProperty(rec, "
      + "d.streaming() + \":\" + d.limit()); String l = c.settings().get(\"l\"); if (l == null) return null; return new "
      + CAP + "(\"true\".equals(c.settings().get(\"s\")), Long.parseLong(l)); } }";
  }

  /** A Greeter object (an interface with no capabilities method) that has an Optional-returning method of that name. */
  private static String optional(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.Greeter { public " + cls
      + "(PluginConfig c) { } public String greet() { return \"hi\"; } public java.util.Optional<" + CAP
      + "> capabilities(" + CAP + " d) { return java.util.Optional.empty(); } }";
  }

  private static String plain(String cls) {
    return HEAD + cls + " implements com.diamondq.tengri.shim.jar.Greeter { public " + cls
      + "(PluginConfig c) { } public String greet() { return \"hi\"; } }";
  }

  private static String classpath() throws Exception {
    Path a = Paths.get(Greeter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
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

  /** Writes a JAR with one plugin "a" of the interface, with the capabilities header. */
  private void jar(String cls, String source, String iface, String interfaceId, String caps) throws Exception {
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Plugins", "a");
    mf.getMainAttributes().putValue("Tengri-Plugin-a-Interface", iface);
    mf.getMainAttributes().putValue("Tengri-Plugin-a-InterfaceId", interfaceId);
    mf.getMainAttributes().putValue("Tengri-Plugin-a-Class", "p." + cls);
    mf.getMainAttributes().putValue("Tengri-Plugin-a-Capabilities", caps);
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
    jar(cls, answering(cls), CapApi.class.getName(), "CapApi", "streaming=false,limit=1");
  }

  private JarPluginShim shim() throws Exception {
    mShim = new JarPluginShim();
    mShim.configShim(new PluginShimConfig(Map.of("folder", mFolder.toString())));
    return mShim;
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new CapApi.CapApiCapabilities(streaming, limit).toValues();
  }

  private static PluginConfig cfg(boolean streaming, long limit) {
    return new PluginConfig(Map.of("s", Boolean.toString(streaming), "l", Long.toString(limit)));
  }

  private static PluginRef ref() {
    return new PluginRef("a", "CapApi");
  }

  @Test
  void eo_d23_an_answer_replaces_the_values_before_start_returns() throws Exception {
    capJar("Ans");
    shim();
    PluginConfig config = new PluginConfig(Map.of("s", "true", "l", "5", "rec", "tengri.jt.i3.asked"));
    PluginInstance started = mShim.start(ref(), config);
    assertEquals(values(true, 5), started.capabilities());
    assertEquals(values(true, 5), mShim.running().get(0).capabilities());
    // the call carried the described values of the manifest
    assertEquals("false:1", System.getProperty("tengri.jt.i3.asked"));
    // the values of the plugin stay the described ones
    assertEquals(values(false, 1), mShim.describe(ref()).capabilities());
  }

  @Test
  void jt_d8_a_plugin_that_does_not_override_the_method_keeps_the_described_values() throws Exception {
    capJar("Ans");
    shim();
    PluginInstance started = mShim.start(ref(), new PluginConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void jt_d8_an_interface_without_the_method_gets_no_call() throws Exception {
    jar("Pl", plain("Pl"), Greeter.class.getName(), "Greeter", "k=true");
    shim();
    PluginInstance started = mShim.start(new PluginRef("a", "Greeter"), new PluginConfig(Map.of()));
    assertEquals(Map.of("k", new CapabilityValue(true, null, null, null)), started.capabilities());
  }

  @Test
  void eo_d23_an_empty_optional_gives_no_answer() throws Exception {
    jar("Opt", optional("Opt"), Greeter.class.getName(), "Greeter", "streaming=false,limit=1");
    shim();
    PluginInstance started = mShim.start(new PluginRef("a", "Greeter"), new PluginConfig(Map.of()));
    assertEquals(values(false, 1), started.capabilities());
  }

  @Test
  void eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again() throws Exception {
    capJar("Ans");
    shim();
    PluginInstance started = mShim.start(ref(), cfg(true, 5));
    mShim.reconfigure(started, cfg(false, 9));
    assertEquals(values(false, 9), mShim.running().get(0).capabilities());
    mShim.restart(started);
    assertEquals(values(false, 9), mShim.running().get(0).capabilities());
  }

  @Test
  void eo_d23_a_reconfigure_with_no_answer_goes_back_to_the_described_values() throws Exception {
    capJar("Ans");
    shim();
    PluginInstance started = mShim.start(ref(), cfg(true, 5));
    assertEquals(values(true, 5), started.capabilities());
    mShim.reconfigure(started, new PluginConfig(Map.of()));
    assertEquals(values(false, 1), mShim.running().get(0).capabilities());
  }

  @Test
  void jt_d8_a_failing_capabilities_call_fails_start_and_keeps_no_instance() throws Exception {
    capJar("Ans");
    shim();
    assertThrows(PluginFailedException.class, () -> mShim.start(ref(), new PluginConfig(Map.of("bad", "true"))));
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
  }

  @Test
  void jt_d8_a_failing_reconfigure_keeps_the_old_object_config_and_values() throws Exception {
    capJar("Ans");
    shim();
    PluginInstance started = mShim.start(ref(), cfg(true, 5));
    Object before = mShim.resolve(started);
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(started, new PluginConfig(Map.of("bad",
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
    Tengri tengri = Tengri.builder().jarShimConfig(new PluginShimConfig(Map.of("folder", mFolder.toString())))
      .build();
    TengriProvider<CapApi> provider = tengri.provider(CapApi.class);
    TengriInstance<CapApi> started = provider.get("(!(zz=true))", StartPolicy.ALWAYS, cfg(true, 7)).orElseThrow();
    assertEquals(values(true, 7), started.instance().capabilities());
    // the filter sees the answer (limit 7), not the described value (limit 1)
    assertEquals(1, provider.find("(limit>=5)").size());
    assertEquals(0, provider.find("(limit<=1)").size());
    List<TengriInstance<CapApi>> found = new ArrayList<>(provider.find("(streaming=true)"));
    assertEquals(values(true, 7), found.get(0).instance().capabilities());
    provider.stop(started.instance());
  }
}
