package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriInstance;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginInstanceNotFoundException;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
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

/**
 * JT-D1 and JT-D3 to JT-D7: the Tengri JAR shim as a plugin shim. The plugin JARs are built in each test, with the
 * JDK compiler.
 */
class JarPluginShimTest {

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

  // ---- helpers ----

  private static String classpath() throws Exception {
    Path a = Paths.get(Greeter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path b = Paths.get(PluginConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    return a + java.io.File.pathSeparator + b;
  }

  /** Compiles classes (fully qualified name to source) and returns the class files by entry name. */
  private Map<String, byte[]> compile(Map<String, String> sources) throws Exception {
    Path src = Files.createTempDirectory(mTemp, "src");
    Path out = Files.createTempDirectory(mTemp, "out");
    List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-cp", classpath()));
    for (Map.Entry<String, String> e : sources.entrySet()) {
      Path f = src.resolve(e.getKey().replace('.', '/') + ".java");
      Files.createDirectories(f.getParent());
      Files.writeString(f, e.getValue());
      args.add(f.toString());
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler);
    assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])));
    Map<String, byte[]> result = new LinkedHashMap<>();
    try (var walk = Files.walk(out)) {
      for (Path p : walk.filter(Files::isRegularFile).collect(Collectors.toList()))
        result.put(out.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
    }
    return result;
  }

  private static final String PRE = "package p; import com.diamondq.tengri.shim.PluginConfig; public class ";

  /** A greeter whose constructor fails when the config has fail=true, and whose greeting shows the "who" setting. */
  private static String greeter(String cls, String text) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter { final PluginConfig c; public " + cls
      + "(PluginConfig c) { if (\"true\".equals(c.settings().get(\"fail\"))) throw new IllegalStateException(\"boom\");"
      + " this.c = c; } public String greet() { String w = c.settings().get(\"who\"); return \"" + text
      + "\" + (w == null ? \"\" : \":\" + w); } }";
  }

  /** A greeter that greets with the number of settings it got. */
  private static String counter(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter { final PluginConfig c; public " + cls
      + "(PluginConfig c) { this.c = c; } public String greet() { return \"n\" + c.settings().size(); } }";
  }

  /** A greeter whose constructor always fails. */
  private static String failing(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter { public " + cls
      + "(PluginConfig c) { throw new IllegalStateException(\"never\"); } public String greet() { return \"\"; } }";
  }

  private static String namer(String cls, String text) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Namer { public " + cls
      + "(PluginConfig c) { } public String name() { return \"" + text + "\"; } }";
  }

  private static Map<String, String> sources(String... pairs) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      m.put("p." + pairs[i], pairs[i + 1]);
    return m;
  }

  private static String[] cat(String[]... parts) {
    List<String> all = new ArrayList<>();
    for (String[] p : parts)
      all.addAll(List.of(p));
    return all.toArray(new String[0]);
  }

  /** The headers of one Greeter plugin, with the extra headers (name/value pairs, names without the prefix). */
  private static String[] greeterHeaders(String id, String cls, String... extra) {
    return pluginHeaders(id, Greeter.class.getName(), "Greeter", cls, extra);
  }

  private static String[] pluginHeaders(String id, String iface, String interfaceId, String cls, String... extra) {
    String p = "Tengri-Plugin-" + id + "-";
    String[] base = {p + "Interface", iface, p + "InterfaceId", interfaceId, p + "Class", "p." + cls};
    String[] more = new String[extra.length];
    for (int i = 0; i < extra.length; i += 2) {
      more[i] = p + extra[i];
      more[i + 1] = extra[i + 1];
    }
    return cat(base, more);
  }

  private static String[] plugins(String list) {
    return new String[] {"Tengri-Plugins", list};
  }

  /** Writes a JAR with the main headers given as name/value pairs. */
  private void jar(String fileName, Map<String, byte[]> classes, String... headers) throws IOException {
    jar(mFolder, fileName, classes, headers);
  }

  private static void jar(Path folder, String fileName, Map<String, byte[]> classes, String... headers)
    throws IOException {
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    for (int i = 0; i < headers.length; i += 2)
      mf.getMainAttributes().putValue(headers[i], headers[i + 1]);
    try (OutputStream os = Files.newOutputStream(folder.resolve(fileName));
      JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : classes.entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
  }

  private static PluginShimConfig config(Path folder) {
    return new PluginShimConfig(Map.of("folder", folder.toString()));
  }

  private static PluginConfig settings(String... pairs) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      m.put(pairs[i], pairs[i + 1]);
    return new PluginConfig(m);
  }

  /** Makes the shim of the folder, configured. */
  private JarPluginShim shim() throws Exception {
    if (mShim != null) mShim.close();
    mShim = new JarPluginShim();
    mShim.configShim(config(mFolder));
    return mShim;
  }

  private static PluginRef greeterRef(String id) {
    return new PluginRef(id, "Greeter");
  }

  private static List<String> ids(DiscoverResult r) {
    return r.plugins().stream().map(PluginRef::pluginId).sorted().collect(Collectors.toList());
  }

  private static List<String> removedIds(DiscoverResult r) {
    return r.removed().stream().map(PluginRef::pluginId).sorted().collect(Collectors.toList());
  }

  private String greet(PluginInstance instance) throws Exception {
    return ((Greeter) mShim.resolve(instance)).greet();
  }

  private String startAndGreet(String id) throws Exception {
    return greet(mShim.start(greeterRef(id), settings()));
  }

  // ---- JT-D1 ----

  @Test
  void jt_d1_one_implementation() throws Exception {
    jar("one.jar", compile(sources("A", greeter("A", "hello"))), cat(plugins("a"),
      greeterHeaders("a", "A", "Capabilities", "gpu=true,version=2")));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("a"), ids(found));
    assertEquals("Greeter", found.plugins().get(0).interfaceId());
    Map<String, CapabilityValue> caps = mShim.describe(greeterRef("a")).capabilities();
    assertEquals(Boolean.TRUE, caps.get("gpu").flag());
    assertEquals(2L, caps.get("version").number());
    assertEquals("hello", startAndGreet("a"));
  }

  @Test
  void jt_d1_several_implementations_of_one_interface() throws Exception {
    jar("two.jar", compile(sources("A", greeter("A", "one"), "B", greeter("B", "two"))), cat(plugins("a, b"),
      greeterHeaders("a", "A", "Capabilities", "level=1"), greeterHeaders("b", "B", "Capabilities", "level=2")));
    shim();
    assertEquals(List.of("a", "b"), ids(mShim.discover(null)));
    assertEquals("one", startAndGreet("a"));
    assertEquals("two", startAndGreet("b"));
    assertEquals(2L, mShim.describe(greeterRef("b")).capabilities().get("level").number());
  }

  @Test
  void jt_d1_implementations_of_different_interfaces() throws Exception {
    jar("mix.jar", compile(sources("A", greeter("A", "hi"), "B", namer("B", "bob"))), cat(plugins("g,n"),
      greeterHeaders("g", "A"), pluginHeaders("n", Namer.class.getName(), "Namer", "B")));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("g", "n"), ids(found));
    PluginInstance n = mShim.start(new PluginRef("n", "Namer"), settings());
    assertEquals("bob", ((Namer) mShim.resolve(n)).name());
    assertEquals("hi", startAndGreet("g"));
  }

  @Test
  void jt_d1_several_jars_through_the_host() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"),
      greeterHeaders("a", "A", "Capabilities", "gpu=true")));
    jar("b.jar", compile(sources("B", greeter("B", "b"))), cat(plugins("b"),
      greeterHeaders("b", "B", "Capabilities", "gpu=false")));
    Tengri tengri = Tengri.builder().jarShimConfig(config(mFolder)).build();
    var provider = tengri.provider(Greeter.class);
    assertTrue(provider.find("(gpu=true)").isEmpty());
    TengriInstance<Greeter> a = provider.get("(gpu=true)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals("a", a.plugin().greet());
    assertEquals("a", provider.find("(gpu=true)").get(0).plugin().greet());
    TengriInstance<Greeter> b = provider.get("(gpu=false)", StartPolicy.ALWAYS).orElseThrow();
    assertEquals("b", b.plugin().greet());
    assertEquals(2, provider.find("(|(gpu=true)(gpu=false))").size());
    provider.stop(a.instance());
    provider.stop(b.instance());
    assertTrue(provider.find("(|(gpu=true)(gpu=false))").isEmpty());
  }

  @Test
  void jt_d1_missing_header_means_no_plugin() throws Exception {
    jar("none.jar", compile(sources("A", greeter("A", "x"))));
    Files.writeString(mFolder.resolve("notajar.jar"), "garbage");
    Files.writeString(mFolder.resolve("readme.txt"), "ignored");
    shim();
    assertTrue(mShim.discover(null).plugins().isEmpty());
  }

  // ---- JT-D3 ----

  @Test
  void jt_d3_malformed_plugins_are_skipped_and_others_load() throws Exception {
    Map<String, byte[]> classes = compile(sources("Good", greeter("Good", "good"), "Bad",
      "package p; public class Bad { }", "Caps", greeter("Caps", "c")));
    jar("m.jar", classes, cat(plugins("good,noiface,noclass,unknown,notimpl,badcaps,bad id,good"),
      greeterHeaders("good", "Good"),
      new String[] {"Tengri-Plugin-noiface-Class", "p.Good", "Tengri-Plugin-noiface-InterfaceId", "Greeter"},
      new String[] {"Tengri-Plugin-noclass-Interface", Greeter.class.getName(), "Tengri-Plugin-noclass-InterfaceId",
        "Greeter"},
      greeterHeaders("unknown", "Missing"), greeterHeaders("notimpl", "Bad"),
      greeterHeaders("badcaps", "Caps", "Capabilities", "gpu")));
    jar("zz.jar", compile(sources("B", greeter("B", "later"))), cat(plugins("b"), greeterHeaders("b", "B")));
    shim();
    assertEquals(List.of("b", "good"), ids(mShim.discover(null)));
    assertEquals("good", startAndGreet("good"));
    assertEquals("later", startAndGreet("b"));
  }

  @Test
  void jt_d3_capability_types() {
    Map<String, CapabilityValue> caps = JarPluginShim.parseCapabilities("gpu=true, off=false,n=-3,name=alpha beta,e=");
    assertEquals(Boolean.TRUE, caps.get("gpu").flag());
    assertEquals(Boolean.FALSE, caps.get("off").flag());
    assertEquals(-3L, caps.get("n").number());
    assertEquals("alpha beta", caps.get("name").text());
    assertEquals("", caps.get("e").text());
    assertTrue(JarPluginShim.parseCapabilities(null).isEmpty());
    for (String bad : new String[] {"gpu", "=1", "a=1,,b=2", "a=1,"})
      assertThrows(IllegalArgumentException.class, () -> JarPluginShim.parseCapabilities(bad), bad);
  }

  @Test
  void jt_d3_long_headers_wrap_and_still_read() throws Exception {
    StringBuilder caps = new StringBuilder("c0=0");
    for (int i = 1; i < 40; i++)
      caps.append(",capability").append(i).append('=').append(i);
    jar("long.jar", compile(sources("A", greeter("A", "long"))), cat(plugins("a"),
      greeterHeaders("a", "A", "Capabilities", caps.toString())));
    shim();
    assertEquals(39L, mShim.describe(greeterRef("a")).capabilities().get("capability39").number());
  }

  @Test
  void jt_d3_one_class_loader_per_jar_with_the_shim_loader_as_parent() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    jar("b.jar", compile(sources("B", greeter("B", "b"))), cat(plugins("b"), greeterHeaders("b", "B")));
    shim();
    Object a = mShim.resolve(mShim.start(greeterRef("a"), settings()));
    Object b = mShim.resolve(mShim.start(greeterRef("b"), settings()));
    ClassLoader first = TengriProxy.unwrap(a).getClass().getClassLoader();
    ClassLoader second = TengriProxy.unwrap(b).getClass().getClassLoader();
    assertNotSame(first, second);
    assertSame(JarPluginShim.class.getClassLoader(), first.getParent());
    assertSame(JarPluginShim.class.getClassLoader(), second.getParent());
    assertSame(Greeter.class, TengriProxy.unwrap(a).getClass().getInterfaces()[0]);
  }

  // ---- JT-D4 ----

  @Test
  void jt_d4_the_first_jar_by_file_name_wins_for_one_plugin_id() throws Exception {
    jar("b.jar", compile(sources("B", greeter("B", "second"))), cat(plugins("x"), greeterHeaders("x", "B")));
    jar("a.jar", compile(sources("A", greeter("A", "first"))), cat(plugins("x"), greeterHeaders("x", "A")));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("x"), ids(found));
    assertEquals("first", startAndGreet("x"));
  }

  @Test
  void jt_d4_the_interface_id_is_required_and_is_the_interface_of_the_plugin_ref() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"), "B", greeter("B", "b"))), cat(plugins("withid,noid"),
      pluginHeaders("withid", Greeter.class.getName(), "my.Greeter.v2", "A"),
      new String[] {"Tengri-Plugin-noid-Interface", Greeter.class.getName(), "Tengri-Plugin-noid-Class", "p.B"}));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("withid"), ids(found));
    assertEquals(new PluginRef("withid", "my.Greeter.v2"), found.plugins().get(0));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(new PluginRef("withid", "Greeter")));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(greeterRef("noid")));
  }

  @Test
  void jt_d4_config_entries() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"), "B", greeter("B", "b"))), cat(plugins("a,b"),
      greeterHeaders("a", "A", "Config", "host, port,debug,tags", "Config-host-Kind", "text",
        "Config-host-Description", "The host", "Config-host-Required", "true", "Config-host-Default", "localhost",
        "Config-port-Kind", "number", "Config-port-Description", "The port", "Config-debug-Kind", "flag",
        "Config-debug-Description", "Debug", "Config-debug-Secret", "true", "Config-debug-Required", "false",
        "Config-tags-Kind", "texts", "Config-tags-Description", "Tags"),
      greeterHeaders("b", "B")));
    shim();
    assertEquals(List.of(), mShim.describe(greeterRef("b")).entries());
    List<ConfigEntryDescription> e = mShim.describe(greeterRef("a")).entries();
    assertEquals(List.of(new ConfigEntryDescription("host", "The host", ConfigEntryKind.text, true, false, "localhost"),
      new ConfigEntryDescription("port", "The port", ConfigEntryKind.number, false, false, null),
      new ConfigEntryDescription("debug", "Debug", ConfigEntryKind.flag, false, true, null),
      new ConfigEntryDescription("tags", "Tags", ConfigEntryKind.texts, false, false, null)), e);
  }

  @Test
  void jt_d4_a_malformed_config_entry_skips_the_plugin() throws Exception {
    Map<String, byte[]> classes = compile(sources("A", greeter("A", "a")));
    jar("m.jar", classes, cat(plugins("ok,nokind,badkind,nodesc,badreq,badsecret,missing,twice"),
      greeterHeaders("ok", "A", "Config", "x", "Config-x-Kind", "text", "Config-x-Description", "d"),
      greeterHeaders("nokind", "A", "Config", "x", "Config-x-Description", "d"),
      greeterHeaders("badkind", "A", "Config", "x", "Config-x-Kind", "float", "Config-x-Description", "d"),
      greeterHeaders("nodesc", "A", "Config", "x", "Config-x-Kind", "text"),
      greeterHeaders("badreq", "A", "Config", "x", "Config-x-Kind", "text", "Config-x-Description", "d",
        "Config-x-Required", "yes"),
      greeterHeaders("badsecret", "A", "Config", "x", "Config-x-Kind", "text", "Config-x-Description", "d",
        "Config-x-Secret", "1"),
      greeterHeaders("missing", "A", "Config", "x,y", "Config-x-Kind", "text", "Config-x-Description", "d"),
      greeterHeaders("twice", "A", "Config", "x,x", "Config-x-Kind", "text", "Config-x-Description", "d")));
    shim();
    assertEquals(List.of("ok"), ids(mShim.discover(null)));
  }

  // ---- JT-D5 ----

  @Test
  void jt_d5_auto_start_runs_after_config_shim_with_an_empty_config() throws Exception {
    jar("a.jar", compile(sources("A", counter("A"), "B", counter("B"), "C", counter("C"))), cat(plugins("auto,no,yes"),
      greeterHeaders("auto", "A", "AutoStart", "true"), greeterHeaders("no", "B"),
      greeterHeaders("yes", "C", "AutoStart", "yes")));
    shim();
    List<PluginInstance> running = mShim.running();
    assertEquals(1, running.size());
    assertEquals(greeterRef("auto"), running.get(0).plugin());
    assertEquals("n0", greet(running.get(0)));
    assertEquals(List.of("auto", "no", "yes"), ids(mShim.discover(null)));
  }

  @Test
  void jt_d5_an_auto_start_that_fails_leaves_the_plugin_discoverable_and_config_shim_succeeds() throws Exception {
    jar("a.jar", compile(sources("A", failing("A"))), cat(plugins("bad"), greeterHeaders("bad", "A", "AutoStart",
      "true")));
    shim();
    assertTrue(mShim.running().isEmpty());
    assertEquals(List.of("bad"), ids(mShim.discover(null)));
    assertEquals(0, mShim.openLoaders());
  }

  @Test
  void jt_d5_auto_start_happens_only_at_the_first_config_shim() throws Exception {
    jar("a.jar", compile(sources("A", counter("A"))), cat(plugins("a"), greeterHeaders("a", "A", "AutoStart",
      "true")));
    shim();
    assertEquals(1, mShim.running().size());
    PluginInstance first = mShim.running().get(0);
    mShim.configShim(config(mFolder));
    assertEquals(List.of(first), mShim.running());
    Path other = Files.createDirectory(mTemp.resolve("other"));
    jar(other, "b.jar", compile(sources("B", counter("B"))), cat(plugins("b"), greeterHeaders("b", "B",
      "AutoStart", "true")));
    mShim.configShim(config(other));
    assertEquals(List.of(first), mShim.running());
    assertEquals(List.of("b"), ids(mShim.discover(null)));
  }

  @Test
  void jt_d5_a_jar_found_by_a_later_discover_is_not_auto_started() throws Exception {
    shim();
    jar("late.jar", compile(sources("A", counter("A"))), cat(plugins("a"), greeterHeaders("a", "A", "AutoStart",
      "true")));
    assertEquals(List.of("a"), ids(mShim.discover(null)));
    assertTrue(mShim.running().isEmpty());
  }

  // ---- JT-D6 ----

  @Test
  void jt_d6_the_folder_entry_and_config_invalid() throws Exception {
    mShim = new JarPluginShim();
    List<ConfigEntryDescription> entries = mShim.describeShim().entries();
    assertEquals(List.of(new ConfigEntryDescription("folder", entries.get(0).description(), ConfigEntryKind.text,
      true, false, null)), entries);
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.running());
    ConfigInvalidException missing = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new PluginShimConfig(Map.of())));
    assertEquals("folder", missing.entry());
    Path file = Files.writeString(mTemp.resolve("afile"), "x");
    ConfigInvalidException notFolder = assertThrows(ConfigInvalidException.class, () -> mShim.configShim(config(file)));
    assertEquals("folder", notFolder.entry());
    assertThrows(ConfigInvalidException.class, () -> mShim.configShim(config(mTemp.resolve("nowhere"))));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    mShim.configShim(config(mFolder));
    assertTrue(mShim.discover(null).plugins().isEmpty());
  }

  @Test
  void jt_d6_only_the_folder_itself_is_scanned_and_a_later_config_shim_replaces_the_folder() throws Exception {
    Path sub = Files.createDirectory(mFolder.resolve("sub"));
    jar(sub, "s.jar", compile(sources("S", greeter("S", "s"))), cat(plugins("s"), greeterHeaders("s", "S")));
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    assertEquals(List.of("a"), ids(mShim.discover(null)));
    PluginInstance running = mShim.start(greeterRef("a"), settings());
    mShim.configShim(config(sub));
    assertEquals(List.of("s"), ids(mShim.discover(null)));
    assertEquals(List.of(running), mShim.running());
    assertEquals("a", greet(running));
    assertEquals("s", startAndGreet("s"));
    assertThrows(PluginNotFoundException.class, () -> mShim.start(greeterRef("a"), settings()));
  }

  @Test
  void jt_d6_discover_with_a_seed_returns_changes() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    jar("b.jar", compile(sources("B", greeter("B", "b"))), cat(plugins("b"), greeterHeaders("b", "B")));
    shim();
    DiscoverResult full = mShim.discover(null);
    assertTrue(full.full());
    assertEquals(List.of("a", "b"), ids(full));
    assertTrue(full.removed().isEmpty());
    // nothing changed
    DiscoverResult same = mShim.discover(full.seed());
    assertFalse(same.full());
    assertTrue(same.plugins().isEmpty());
    assertTrue(same.removed().isEmpty());
    // a new JAR
    jar("c.jar", compile(sources("C", greeter("C", "c"))), cat(plugins("c"), greeterHeaders("c", "C")));
    DiscoverResult added = mShim.discover(same.seed());
    assertFalse(added.full());
    assertEquals(List.of("c"), ids(added));
    // a changed JAR (new content, later modification time) is returned again, with its new plugin
    Path a = mFolder.resolve("a.jar");
    jar("a.jar", compile(sources("A", greeter("A", "a2"), "A2", greeter("A2", "x"))), cat(plugins("a,a2"),
      greeterHeaders("a", "A"), greeterHeaders("a2", "A2")));
    Files.setLastModifiedTime(a, FileTime.fromMillis(System.currentTimeMillis() + 10_000));
    DiscoverResult changed = mShim.discover(added.seed());
    assertFalse(changed.full());
    assertEquals(List.of("a", "a2"), ids(changed));
    assertTrue(changed.removed().isEmpty());
    // a removed JAR
    Files.delete(mFolder.resolve("b.jar"));
    DiscoverResult gone = mShim.discover(changed.seed());
    assertFalse(gone.full());
    assertTrue(gone.plugins().isEmpty());
    assertEquals(List.of("b"), removedIds(gone));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(greeterRef("b")));
  }

  @Test
  void jt_d6_a_stale_or_unknown_seed_gives_a_full_result() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    for (String seed : new String[] {"", "garbage", "tengri-jar-seed-1\nF\tnot-this-folder\n", "tengri-jar-seed-1"}) {
      DiscoverResult r = mShim.discover(seed);
      assertTrue(r.full(), seed);
      assertEquals(List.of("a"), ids(r));
    }
    Path other = Files.createDirectory(mTemp.resolve("other"));
    DiscoverResult otherSeed = mShim.discover(null);
    JarPluginShim second = new JarPluginShim();
    second.configShim(config(other));
    assertTrue(second.discover(otherSeed.seed()).full());
    second.close();
  }

  @Test
  void jt_d6_two_instances_of_one_plugin_and_the_class_loader_closes_with_the_last() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"),
      greeterHeaders("a", "A", "Capabilities", "gpu=true")));
    shim();
    assertEquals(0, mShim.openLoaders());
    PluginInstance one = mShim.start(greeterRef("a"), settings("who", "x"));
    PluginInstance two = mShim.start(greeterRef("a"), settings("who", "y"));
    assertNotSame(one.instanceId(), two.instanceId());
    assertFalse(one.instanceId().equals(two.instanceId()));
    assertEquals(1, mShim.openLoaders());
    assertNotSame(mShim.resolve(one), mShim.resolve(two));
    assertEquals("a:x", greet(one));
    assertEquals("a:y", greet(two));
    assertEquals(Boolean.TRUE, one.capabilities().get("gpu").flag());
    assertEquals(List.of(one, two), mShim.running());
    mShim.stop(one);
    assertEquals(1, mShim.openLoaders());
    assertEquals(List.of(two), mShim.running());
    assertThrows(PluginInstanceNotFoundException.class, () -> mShim.resolve(one));
    mShim.stop(one);
    mShim.stop(new PluginInstance("nothing", greeterRef("a"), Map.of(), null));
    mShim.stop(two);
    assertEquals(0, mShim.openLoaders());
    assertTrue(mShim.running().isEmpty());
    // the JAR file can be removed once its loader is closed
    Files.delete(mFolder.resolve("a.jar"));
    assertThrows(PluginNotFoundException.class, () -> mShim.start(greeterRef("a"), settings()));
  }

  @Test
  void jt_d6_an_unknown_plugin_and_an_unknown_instance() throws Exception {
    shim();
    assertThrows(PluginNotFoundException.class, () -> mShim.start(greeterRef("zz"), settings()));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(greeterRef("zz")));
    PluginInstance ghost = new PluginInstance("ghost", greeterRef("zz"), Map.of(), null);
    assertThrows(PluginInstanceNotFoundException.class, () -> mShim.restart(ghost));
    assertThrows(PluginInstanceNotFoundException.class, () -> mShim.reconfigure(ghost, settings()));
    assertThrows(PluginInstanceNotFoundException.class, () -> mShim.resolve(ghost));
  }

  // ---- JT-D7 ----

  @Test
  void jt_d7_a_class_without_the_config_constructor_is_skipped() throws Exception {
    String old = "package p; public class Old implements com.diamondq.tengri.shim.jar.Greeter { public Old() { } "
      + "public String greet() { return \"old\"; } }";
    jar("a.jar", compile(sources("Old", old, "New", greeter("New", "new"))), cat(plugins("old,new"),
      greeterHeaders("old", "Old"), greeterHeaders("new", "New")));
    shim();
    assertEquals(List.of("new"), ids(mShim.discover(null)));
  }

  @Test
  void jt_d7_start_passes_the_config_to_the_constructor() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    assertEquals("a:bob", greet(mShim.start(greeterRef("a"), settings("who", "bob"))));
    assertEquals("a", greet(mShim.start(greeterRef("a"), null)));
  }

  @Test
  void jt_d7_a_start_that_fails_raises_plugin_failed_and_closes_the_loader() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    PluginFailedException ex = assertThrows(PluginFailedException.class,
      () -> mShim.start(greeterRef("a"), settings("fail", "true")));
    assertEquals("a", ex.pluginId());
    assertTrue(ex.reason().contains("boom"));
    assertEquals(0, mShim.openLoaders());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jt_d7_restart_makes_a_new_object_with_the_same_id_and_config() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    PluginInstance inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Object before = mShim.resolve(inst);
    mShim.restart(inst);
    Object after = mShim.resolve(inst);
    // JH-D41 point 2: the object that the host holds is the same, with a new real object behind it
    assertSame(before, after);
    assertEquals("a:bob", ((Greeter) after).greet());
    assertEquals(List.of(inst), mShim.running());
  }

  @Test
  void jt_d7_reconfigure_makes_a_new_object_and_a_failed_one_keeps_the_old() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A", "Config",
      "who", "Config-who-Kind", "text", "Config-who-Description", "Who", "Config-n-Kind", "number")));
    shim();
    PluginInstance inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Object before = mShim.resolve(inst);
    mShim.reconfigure(inst, settings("who", "eve"));
    Object after = mShim.resolve(inst);
    assertSame(before, after);
    assertEquals("a:eve", ((Greeter) after).greet());
    assertEquals(1, mShim.running().size());
    assertEquals(inst.instanceId(), mShim.running().get(0).instanceId());
    // the constructor fails: the old object and config stay
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(inst, settings("who", "zed", "fail", "true")));
    assertSame(after, mShim.resolve(inst));
    mShim.restart(inst);
    assertEquals("a:eve", greet(inst));
    assertEquals(1, mShim.openLoaders());
  }

  // ---- JH-D41 and JH-D42 ----

  /** A greeter that logs its make and close to the list in the system property, and fails on demand. */
  private static String logged(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter, AutoCloseable { final String w; public "
      + cls + "(PluginConfig c) { if (System.getProperty(\"jt.fail\") != null) throw new IllegalStateException(\"no\");"
      + " w = c.settings().get(\"who\"); log(\"make:\" + w); } @SuppressWarnings(\"unchecked\") static void log("
      + "String s) { ((java.util.List<String>) System.getProperties().get(\"jt.events\")).add(s); } public String "
      + "greet() { return \"l:\" + w; } public void close() { log(\"close:\" + w); } }";
  }

  /** A greeter that takes its config in place, and refuses the setting fail=true. */
  private static String inPlace(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter, com.diamondq.tengri.TengriReconfigurable { "
      + "volatile String w; public " + cls + "(PluginConfig c) { w = c.settings().get(\"who\"); } public String greet() "
      + "{ return \"r:\" + w; } public void reconfigure(PluginConfig c) throws Exception { if (\"true\".equals(c"
      + ".settings().get(\"fail\"))) throw new Exception(\"refused\"); w = c.settings().get(\"who\"); } }";
  }

  private List<String> mEvents;

  private void events() {
    mEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
    System.getProperties().put("jt.events", mEvents);
  }

  @AfterEach
  void clearEvents() {
    System.getProperties().remove("jt.events");
    System.clearProperty("jt.fail");
  }

  @Test
  void jh_d41_restart_and_reconfigure_keep_the_object_and_swap_the_real_one_behind_it() throws Exception {
    events();
    jar("a.jar", compile(sources("A", logged("A"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    PluginInstance inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Object object = mShim.resolve(inst);
    Object real = TengriProxy.unwrap(object);
    mShim.restart(inst);
    // JH-D42 point 4: the old object closes first, then the new one is made
    assertEquals(List.of("make:bob", "close:bob", "make:bob"), mEvents);
    assertSame(object, mShim.resolve(inst));
    assertNotSame(real, TengriProxy.unwrap(object));
    mEvents.clear();
    mShim.reconfigure(inst, settings("who", "eve"));
    // JH-D42 point 3: the new object is made, swapped in, and the old one is closed
    assertEquals(List.of("make:eve", "close:bob"), mEvents);
    assertSame(object, mShim.resolve(inst));
    assertEquals("l:eve", ((Greeter) object).greet());
    assertEquals(1, mShim.openLoaders());
  }

  @Test
  void jh_d42_a_failed_restart_leaves_the_instance_with_no_object_until_it_is_stopped() throws Exception {
    events();
    jar("a.jar", compile(sources("A", logged("A"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    PluginInstance inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Greeter object = (Greeter) mShim.resolve(inst);
    System.setProperty("jt.fail", "yes");
    assertThrows(PluginFailedException.class, () -> mShim.restart(inst));
    assertEquals(List.of("make:bob", "close:bob"), mEvents);
    assertEquals(1, mShim.running().size());
    assertSame(object, mShim.resolve(inst));
    assertThrows(IllegalStateException.class, object::greet);
    mShim.stop(inst);
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
    assertThrows(IllegalStateException.class, object::greet);
  }

  @Test
  void jh_d41_a_stopped_instance_makes_its_proxy_raise() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    PluginInstance inst = mShim.start(greeterRef("a"), settings());
    Greeter object = (Greeter) mShim.resolve(inst);
    assertEquals("a", object.greet());
    mShim.stop(inst);
    assertThrows(IllegalStateException.class, object::greet);
  }

  @Test
  void jh_d42_an_object_with_tengri_reconfigurable_takes_the_config_in_place() throws Exception {
    jar("a.jar", compile(sources("A", inPlace("A"))), cat(plugins("a"), greeterHeaders("a", "A")));
    shim();
    PluginInstance inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Greeter object = (Greeter) mShim.resolve(inst);
    Object real = TengriProxy.unwrap(object);
    mShim.reconfigure(inst, settings("who", "eve"));
    assertSame(real, TengriProxy.unwrap(object));
    assertEquals("r:eve", object.greet());
    // JH-D42 point 5: the method throws, so the instance keeps its config, which a restart uses again
    assertThrows(PluginFailedException.class, () -> mShim.reconfigure(inst, settings("who", "zed", "fail", "true")));
    assertSame(real, TengriProxy.unwrap(object));
    mShim.restart(inst);
    assertEquals("r:eve", object.greet());
    assertNotSame(real, TengriProxy.unwrap(object));
  }

  @Test
  void jt_d7_a_value_of_the_wrong_kind_raises_config_invalid() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(plugins("a"), greeterHeaders("a", "A", "Config",
      "n,f,r", "Config-n-Kind", "number", "Config-n-Description", "N", "Config-f-Kind", "flag",
      "Config-f-Description", "F", "Config-r-Kind", "text", "Config-r-Description", "R", "Config-r-Required",
      "true")));
    shim();
    assertEquals("n", assertThrows(ConfigInvalidException.class,
      () -> mShim.start(greeterRef("a"), settings("r", "x", "n", "abc"))).entry());
    assertEquals("f", assertThrows(ConfigInvalidException.class,
      () -> mShim.start(greeterRef("a"), settings("r", "x", "f", "maybe"))).entry());
    assertEquals("r", assertThrows(ConfigInvalidException.class, () -> mShim.start(greeterRef("a"), settings()))
      .entry());
    assertEquals(0, mShim.openLoaders());
    PluginInstance ok = mShim.start(greeterRef("a"), settings("r", "x", "n", "5", "f", "true"));
    assertEquals("n", assertThrows(ConfigInvalidException.class,
      () -> mShim.reconfigure(ok, settings("r", "x", "n", "z"))).entry());
  }
}
