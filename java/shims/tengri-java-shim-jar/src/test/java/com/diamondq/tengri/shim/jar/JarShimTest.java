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
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.TengriHandleControl;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverFailedException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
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
 * JT-D1 and JT-D3 to JT-D7: the Tengri JAR shim as a shim. The component JARs are built in each test, with the
 * JDK compiler.
 */
class JarShimTest {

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

  // ---- helpers ----

  private static String classpath() throws Exception {
    Path a = Paths.get(Greeter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path b = Paths.get(ComponentConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI());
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

  private static final String PRE = "package p; import com.diamondq.tengri.shim.ComponentConfig; public class ";

  /** A greeter whose constructor fails when the config has fail=true, and whose greeting shows the "who" setting. */
  private static String greeter(String cls, String text) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter { final ComponentConfig c; public " + cls
      + "(ComponentConfig c) { if (\"true\".equals(c.settings().get(\"fail\"))) throw new IllegalStateException(\"boom\");"
      + " this.c = c; } public String greet() { String w = c.settings().get(\"who\"); return \"" + text
      + "\" + (w == null ? \"\" : \":\" + w); } }";
  }

  /** A greeter that greets with the number of settings it got. */
  private static String counter(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter { final ComponentConfig c; public " + cls
      + "(ComponentConfig c) { this.c = c; } public String greet() { return \"n\" + c.settings().size(); } }";
  }

  /** A greeter whose constructor always fails. */
  private static String failing(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter { public " + cls
      + "(ComponentConfig c) { throw new IllegalStateException(\"never\"); } public String greet() { return \"\"; } }";
  }

  private static String namer(String cls, String text) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Namer { public " + cls
      + "(ComponentConfig c) { } public String name() { return \"" + text + "\"; } }";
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

  /** The headers of one Greeter component, with the extra headers (name/value pairs, names without the prefix). */
  private static String[] greeterHeaders(String id, String cls, String... extra) {
    return componentHeaders(id, Greeter.class.getName(), "com.diamondq.tengri.test.Greeter", cls, extra);
  }

  private static String[] componentHeaders(String id, String iface, String contractId, String cls, String... extra) {
    String p = "Tengri-Component-" + id + "-";
    String[] base = {p + "Interface", iface, p + "ContractId", contractId, p + "Class", "p." + cls};
    String[] more = new String[extra.length];
    for (int i = 0; i < extra.length; i += 2) {
      more[i] = p + extra[i];
      more[i + 1] = extra[i + 1];
    }
    return cat(base, more);
  }

  private static String[] components(String list) {
    return new String[] {"Tengri-Components", list};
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

  private static ShimConfig config(Path folder) {
    return new ShimConfig(Map.of("folder", folder.toString()));
  }

  private static ComponentConfig settings(String... pairs) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      m.put(pairs[i], pairs[i + 1]);
    return new ComponentConfig(m);
  }

  /** Makes the shim of the folder, configured. */
  private JarShim shim() throws Exception {
    if (mShim != null) mShim.close();
    mShim = new JarShim();
    mShim.configShim(config(mFolder));
    return mShim;
  }

  private static ComponentRef greeterRef(String id) {
    return new ComponentRef(id, "com.diamondq.tengri.test.Greeter");
  }

  private static List<String> ids(DiscoverResult r) {
    return r.components().stream().map(ComponentRef::componentId).sorted().collect(Collectors.toList());
  }

  private static List<String> removedIds(DiscoverResult r) {
    return r.removed().stream().map(ComponentRef::componentId).sorted().collect(Collectors.toList());
  }

  private String greet(InstanceRef instance) throws Exception {
    return ((Greeter) mShim.resolve(instance)).greet();
  }

  private String startAndGreet(String id) throws Exception {
    return greet(mShim.start(greeterRef(id), settings()));
  }

  // ---- JT-D1 ----

  @Test
  void jt_d1_one_implementation() throws Exception {
    jar("one.jar", compile(sources("A", greeter("A", "hello"))), cat(components("a"),
      greeterHeaders("a", "A", "Capabilities", "gpu=true,version=2")));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("a"), ids(found));
    assertEquals("com.diamondq.tengri.test.Greeter", found.components().get(0).contractId());
    Map<String, CapabilityValue> caps = mShim.describe(greeterRef("a")).capabilities();
    assertEquals(Boolean.TRUE, caps.get("gpu").flag());
    assertEquals(2L, caps.get("version").number());
    assertEquals("hello", startAndGreet("a"));
  }

  @Test
  void jt_d1_several_implementations_of_one_contract() throws Exception {
    jar("two.jar", compile(sources("A", greeter("A", "one"), "B", greeter("B", "two"))), cat(components("a, b"),
      greeterHeaders("a", "A", "Capabilities", "level=1"), greeterHeaders("b", "B", "Capabilities", "level=2")));
    shim();
    assertEquals(List.of("a", "b"), ids(mShim.discover(null)));
    assertEquals("one", startAndGreet("a"));
    assertEquals("two", startAndGreet("b"));
    assertEquals(2L, mShim.describe(greeterRef("b")).capabilities().get("level").number());
  }

  @Test
  void jt_d1_implementations_of_different_contracts() throws Exception {
    jar("mix.jar", compile(sources("A", greeter("A", "hi"), "B", namer("B", "bob"))), cat(components("g,n"),
      greeterHeaders("g", "A"), componentHeaders("n", Namer.class.getName(), "com.diamondq.tengri.test.Namer", "B")));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("g", "n"), ids(found));
    InstanceRef n = mShim.start(new ComponentRef("n", "com.diamondq.tengri.test.Namer"), settings());
    assertEquals("bob", ((Namer) mShim.resolve(n)).name());
    assertEquals("hi", startAndGreet("g"));
  }

  @Test
  void jt_d1_several_jars_through_the_host() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"),
      greeterHeaders("a", "A", "Capabilities", "gpu=true")));
    jar("b.jar", compile(sources("B", greeter("B", "b"))), cat(components("b"),
      greeterHeaders("b", "B", "Capabilities", "gpu=false")));
    Tengri tengri = Tengri.builder().jarShimConfig(config(mFolder)).build();
    var finder = tengri.finder(Greeter.class);
    assertTrue(finder.find("(gpu=true)").isEmpty());
    InstanceEntry<Greeter> a = finder.acquire("(gpu=true)", StartPolicy.IF_NONE).orElseThrow();
    assertEquals("a", a.instance().greet());
    assertEquals("a", finder.find("(gpu=true)").get(0).instance().greet());
    InstanceEntry<Greeter> b = finder.acquire("(gpu=false)", StartPolicy.ALWAYS).orElseThrow();
    assertEquals("b", b.instance().greet());
    assertEquals(2, finder.find("(|(gpu=true)(gpu=false))").size());
    finder.stop(a);
    finder.stop(b);
    assertTrue(finder.find("(|(gpu=true)(gpu=false))").isEmpty());
  }

  @Test
  void jt_d1_missing_header_means_no_component() throws Exception {
    jar("none.jar", compile(sources("A", greeter("A", "x"))));
    Files.writeString(mFolder.resolve("notajar.jar"), "garbage");
    Files.writeString(mFolder.resolve("readme.txt"), "ignored");
    shim();
    assertTrue(mShim.discover(null).components().isEmpty());
  }

  // ---- JT-D3 ----

  @Test
  void jh_d46_a_component_with_a_short_contract_id_makes_discover_fail() throws Exception {
    Map<String, byte[]> classes = compile(sources("Good", greeter("Good", "good"), "Short", greeter("Short", "short")));
    jar("s.jar", classes, cat(components("good,short"), greeterHeaders("good", "Good"),
      componentHeaders("short", Greeter.class.getName(), "Greeter", "Short")));
    shim();
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("s.jar") && ex.reason().contains("short"), ex.reason());
    // the other component of the JAR still works
    assertEquals("good", startAndGreet("good"));
  }

  private ComponentFailedException broken(String id) {
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(greeterRef(id)));
    assertThrows(ComponentFailedException.class, () -> mShim.start(greeterRef(id), settings()));
    assertEquals(id, ex.componentId());
    return ex;
  }

  @Test
  void jt_d10_a_malformed_list_of_ids_makes_discover_fail() throws Exception {
    Map<String, byte[]> classes = compile(sources("Good", greeter("Good", "good")));
    jar("a.jar", classes, cat(components("good,bad id"), greeterHeaders("good", "Good")));
    shim();
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("a.jar") && ex.reason().contains("bad id"), ex.reason());
    // nothing is named, and describe and start do not raise DiscoverFailed
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(greeterRef("good")));
  }

  @Test
  void jt_d10_an_id_listed_twice_makes_discover_fail() throws Exception {
    Map<String, byte[]> classes = compile(sources("Good", greeter("Good", "good")));
    jar("a.jar", classes, cat(components("good,good"), greeterHeaders("good", "Good")));
    shim();
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("a.jar") && ex.reason().contains("twice"), ex.reason());
  }

  @Test
  void jt_d10_a_missing_contract_id_makes_discover_fail() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("noid"),
      new String[] {"Tengri-Component-noid-Interface", Greeter.class.getName(), "Tengri-Component-noid-Class", "p.A"}));
    shim();
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("a.jar") && ex.reason().contains("noid") && ex.reason().contains("ContractId"),
      ex.reason());
  }

  @Test
  void jt_d10_a_broken_component_is_listed_and_describe_and_start_fail_with_the_fault() throws Exception {
    Map<String, byte[]> classes = compile(sources("Good", greeter("Good", "good"), "Bad", "package p; public class Bad { }",
      "Caps", greeter("Caps", "c")));
    jar("m.jar", classes, cat(components("good,noiface,noclass,unknown,notimpl,badcaps"),
      greeterHeaders("good", "Good"),
      new String[] {"Tengri-Component-noiface-Class", "p.Good", "Tengri-Component-noiface-ContractId", "com.diamondq.tengri.test.Greeter"},
      new String[] {"Tengri-Component-noclass-Interface", Greeter.class.getName(), "Tengri-Component-noclass-ContractId",
        "com.diamondq.tengri.test.Greeter"},
      greeterHeaders("unknown", "Missing"), greeterHeaders("notimpl", "Bad"),
      greeterHeaders("badcaps", "Caps", "Capabilities", "gpu")));
    jar("zz.jar", compile(sources("B", greeter("B", "later"))), cat(components("b"), greeterHeaders("b", "B")));
    shim();
    assertEquals(List.of("b", "badcaps", "good", "noclass", "noiface", "notimpl", "unknown"), ids(mShim.discover(null)));
    assertEquals("good", startAndGreet("good"));
    assertEquals("later", startAndGreet("b"));
    for (String id : List.of("noiface", "noclass", "unknown", "notimpl", "badcaps")) {
      String reason = broken(id).reason();
      assertTrue(reason.contains("m.jar") && reason.contains("'" + id + "'"), reason);
    }
    assertTrue(broken("noiface").reason().contains("Interface"));
    assertTrue(broken("noclass").reason().contains("Class"));
    assertTrue(broken("unknown").reason().contains("Missing"));
    assertTrue(broken("notimpl").reason().contains("does not implement"));
    assertTrue(broken("badcaps").reason().contains("capabilit"));
  }

  @Test
  void jt_d10_the_components_are_listed_by_jar_file_name_and_then_by_component_id() throws Exception {
    jar("b.jar", compile(sources("B", greeter("B", "b"), "C", greeter("C", "c"))), cat(components("z,m"),
      greeterHeaders("z", "B"), greeterHeaders("m", "C")));
    jar("a.jar", compile(sources("A", greeter("A", "a"), "D", greeter("D", "d"))), cat(components("y,n"),
      greeterHeaders("y", "A"), greeterHeaders("n", "D")));
    shim();
    List<String> order = mShim.discover(null).components().stream().map(ComponentRef::componentId).toList();
    assertEquals(List.of("n", "y", "m", "z"), order);
  }

  @Test
  void eo_d52_two_jars_with_the_same_ref_list_it_once_and_it_fails_naming_both() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "first"))), cat(components("x"), greeterHeaders("x", "A")));
    jar("b.jar", compile(sources("B", greeter("B", "second"))), cat(components("x"), greeterHeaders("x", "B")));
    shim();
    assertEquals(List.of(greeterRef("x")), mShim.discover(null).components());
    assertFailsNaming(greeterRef("x"), "a.jar", "b.jar");
  }

  @Test
  void eo_d52_a_third_jar_is_named_too() throws Exception {
    for (String n : new String[] {"a", "b", "c"})
      jar(n + ".jar", compile(sources("A", greeter("A", n))), cat(components("x"), greeterHeaders("x", "A")));
    shim();
    assertEquals(List.of(greeterRef("x")), mShim.discover(null).components());
    assertFailsNaming(greeterRef("x"), "a.jar", "b.jar", "c.jar");
  }

  @Test
  void eo_d52_a_broken_first_jar_is_named_and_the_other_does_not_win() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "first"))), cat(components("x"),
      componentHeaders("x", Greeter.class.getName(), "com.diamondq.tengri.test.Greeter", "NoSuchClass")));
    jar("b.jar", compile(sources("B", greeter("B", "second"))), cat(components("x"), greeterHeaders("x", "B")));
    shim();
    assertEquals(List.of(greeterRef("x")), mShim.discover(null).components());
    assertFailsNaming(greeterRef("x"), "a.jar", "b.jar");
  }

  @Test
  void eo_d52_the_same_id_with_another_contract_id_is_a_separate_ref() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "first"))), cat(components("x"), greeterHeaders("x", "A")));
    jar("b.jar", compile(sources("B", namer("B", "second"))), cat(components("x"),
      componentHeaders("x", Namer.class.getName(), "com.diamondq.tengri.test.Namer", "B")));
    shim();
    ComponentRef other = new ComponentRef("x", "com.diamondq.tengri.test.Namer");
    assertEquals(List.of(greeterRef("x"), other), mShim.discover(null).components());
    assertEquals("first", startAndGreet("x"));
    assertEquals(other, mShim.describe(other).component());
    assertEquals("second", ((Namer) mShim.resolve(mShim.start(other, settings()))).name());
  }

  private void assertFailsNaming(ComponentRef ref, String... jars) {
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref));
    for (String j : jars)
      assertTrue(ex.reason().contains("'" + j + "'"), ex.reason());
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref, settings()));
  }

  @Test
  void jt_d10_a_contract_class_defined_by_the_jar_is_a_failing_candidate() throws Exception {
    String api = "package q; @com.diamondq.tengri.Contract(\"my.acme.Own\") public interface Own { String hi(); }";
    String impl = PRE + "Impl implements q.Own { public Impl(ComponentConfig c) { } public String hi() { return \"x\"; } }";
    Map<String, String> src = new LinkedHashMap<>();
    src.put("q.Own", api);
    src.put("p.Impl", impl);
    jar("own.jar", compile(src), cat(components("own"), componentHeaders("own", "q.Own", "my.acme.Own", "Impl")));
    shim();
    ComponentRef ref = new ComponentRef("own", "my.acme.Own");
    assertEquals(List.of(ref), mShim.discover(null).components());
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref));
    assertTrue(ex.reason().contains("own.jar") && ex.reason().contains("q.Own"), ex.reason());
    assertThrows(ComponentFailedException.class, () -> mShim.start(ref, settings()));
  }

  @Test
  void jt_d10_an_unreadable_jar_goes_to_the_listener_and_is_read_again() throws Exception {
    Path good = mFolder.resolve("a.jar");
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    byte[] bytes = Files.readAllBytes(good);
    Files.write(good, java.util.Arrays.copyOf(bytes, bytes.length / 2));
    List<String> sources = new ArrayList<>();
    shim();
    mShim.attach(tengriWith(new com.diamondq.tengri.TengriListener() {

      @Override
      public void unreadable(String source, Throwable error) {
        sources.add(source);
      }
    }));
    // nothing raises, the JAR is not listed, and the report names it
    assertTrue(mShim.discover(null).components().isEmpty());
    assertEquals(1, sources.size());
    assertTrue(sources.get(0).endsWith("a.jar"), sources.toString());
    // the same file is still unreadable at the next scan, and is reported again
    assertTrue(mShim.discover(null).components().isEmpty());
    assertEquals(2, sources.size());
    // once it is complete (even with the same name), the next scan reads it
    Files.write(good, bytes);
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("a"), ids(found));
    assertEquals(2, sources.size());
    assertEquals("a", startAndGreet("a"));
  }

  private static Tengri tengriWith(com.diamondq.tengri.TengriListener listener) {
    return (Tengri) java.lang.reflect.Proxy.newProxyInstance(Tengri.class.getClassLoader(), new Class<?>[] {Tengri.class},
      (proxy, method, args) -> {
        if (method.getName().equals("listener")) return listener;
        throw new UnsupportedOperationException(method.getName());
      });
  }

  @Test
  void jt_d3_capability_types() {
    Map<String, CapabilityValue> caps = JarShim.parseCapabilities("gpu=true, off=false,n=-3,name=alpha beta,e=");
    assertEquals(Boolean.TRUE, caps.get("gpu").flag());
    assertEquals(Boolean.FALSE, caps.get("off").flag());
    assertEquals(-3L, caps.get("n").number());
    assertEquals("alpha beta", caps.get("name").text());
    assertEquals("", caps.get("e").text());
    assertTrue(JarShim.parseCapabilities(null).isEmpty());
    for (String bad : new String[] {"gpu", "=1", "a=1,,b=2", "a=1,"})
      assertThrows(IllegalArgumentException.class, () -> JarShim.parseCapabilities(bad), bad);
  }

  @Test
  void jt_d3_long_headers_wrap_and_still_read() throws Exception {
    StringBuilder caps = new StringBuilder("c0=0");
    for (int i = 1; i < 40; i++)
      caps.append(",capability").append(i).append('=').append(i);
    jar("long.jar", compile(sources("A", greeter("A", "long"))), cat(components("a"),
      greeterHeaders("a", "A", "Capabilities", caps.toString())));
    shim();
    assertEquals(39L, mShim.describe(greeterRef("a")).capabilities().get("capability39").number());
  }

  @Test
  void jt_d3_one_class_loader_per_jar_with_the_shim_loader_as_parent() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    jar("b.jar", compile(sources("B", greeter("B", "b"))), cat(components("b"), greeterHeaders("b", "B")));
    shim();
    Object a = mShim.resolve(mShim.start(greeterRef("a"), settings()));
    Object b = mShim.resolve(mShim.start(greeterRef("b"), settings()));
    ClassLoader first = TengriProxy.unwrap(a).getClass().getClassLoader();
    ClassLoader second = TengriProxy.unwrap(b).getClass().getClassLoader();
    assertNotSame(first, second);
    assertSame(JarShim.class.getClassLoader(), first.getParent());
    assertSame(JarShim.class.getClassLoader(), second.getParent());
    assertSame(Greeter.class, TengriProxy.unwrap(a).getClass().getInterfaces()[0]);
  }

  // ---- JT-D4 ----

  @Test
  void jt_d4_no_jar_wins_for_one_ref_and_it_fails() throws Exception {
    jar("b.jar", compile(sources("B", greeter("B", "second"))), cat(components("x"), greeterHeaders("x", "B")));
    jar("a.jar", compile(sources("A", greeter("A", "first"))), cat(components("x"), greeterHeaders("x", "A")));
    shim();
    DiscoverResult found = mShim.discover(null);
    assertEquals(List.of("x"), ids(found));
    assertThrows(ComponentFailedException.class, () -> mShim.start(greeterRef("x"), settings()));
  }

  @Test
  void jt_d4_the_contract_id_is_required_and_is_the_contract_of_the_component_ref() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"), "B", greeter("B", "b"))), cat(components("withid,noid"),
      componentHeaders("withid", Greeter.class.getName(), "my.acme.GreeterV2", "A"),
      new String[] {"Tengri-Component-noid-Interface", Greeter.class.getName(), "Tengri-Component-noid-Class", "p.B"}));
    shim();
    // JT-D10 point 2: a missing ContractId leaves no name for the component, and discover raises
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("noid"), ex.reason());
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("withid", "com.diamondq.tengri.test.Greeter")));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(greeterRef("noid")));
    assertEquals(new ComponentRef("withid", "my.acme.GreeterV2"),
      mShim.describe(new ComponentRef("withid", "my.acme.GreeterV2")).component());
  }

  @Test
  void jt_d4_config_entries() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"), "B", greeter("B", "b"))), cat(components("a,b"),
      greeterHeaders("a", "A", "Config", "host, port,debug,tags", "Config-host-Kind", "text",
        "Config-host-Description", "The host", "Config-host-Required", "true", "Config-host-Default", "localhost",
        "Config-port-Kind", "number", "Config-port-Description", "The port", "Config-debug-Kind", "flag",
        "Config-debug-Description", "Debug", "Config-debug-Secret", "true", "Config-debug-Required", "false",
        "Config-tags-Kind", "texts", "Config-tags-Description", "Tags"),
      greeterHeaders("b", "B")));
    shim();
    assertEquals(List.of(), mShim.describe(greeterRef("b")).entries());
    List<ConfigEntryDescription> e = mShim.describe(greeterRef("a")).entries();
    assertEquals(List.of(new ConfigEntryDescription("host", "The host", ConfigEntryKind.text, true, false, "localhost", null, null, null),
      new ConfigEntryDescription("port", "The port", ConfigEntryKind.number, false, false, null, null, null, null),
      new ConfigEntryDescription("debug", "Debug", ConfigEntryKind.flag, false, true, null, null, null, null),
      new ConfigEntryDescription("tags", "Tags", ConfigEntryKind.texts, false, false, null, null, null, null)), e);
  }

  @Test
  void jt_d12_a_bad_kind_is_still_refused_next_to_decimal() throws Exception {
    jar("d.jar", compile(sources("A", greeter("A", "a"))), cat(components("bad"),
      greeterHeaders("bad", "A", "Config", "x", "Config-x-Kind", "Decimal", "Config-x-Description", "d")));
    shim();
    assertEquals(List.of("bad"), ids(mShim.discover(null)));
    assertTrue(broken("bad").reason().contains("The name 'Decimal' is not a value of the enum 'ConfigEntryKind'"));
  }

  @Test
  void jt_d12_the_decimal_kind_and_the_texts_default() throws Exception {
    jar("d.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"),
      greeterHeaders("a", "A", "Config", "rate,tags", "Config-rate-Kind", "decimal", "Config-rate-Description",
        "The rate", "Config-rate-Default", "1.25", "Config-tags-Kind", "texts", "Config-tags-Description", "Tags",
        "Config-tags-Default", "a\\\\b")));
    shim();
    assertEquals(List.of(new ConfigEntryDescription("rate", "The rate", ConfigEntryKind.decimal, false, false, "1.25", null,
      null, null), new ConfigEntryDescription("tags", "Tags", ConfigEntryKind.texts, false, false, "a\\\\b", null, null,
      null)), mShim.describe(greeterRef("a")).entries());
  }

  @Test
  void jt_d4_a_malformed_config_entry_makes_the_component_a_failing_candidate() throws Exception {
    Map<String, byte[]> classes = compile(sources("A", greeter("A", "a")));
    jar("m.jar", classes, cat(components("ok,nokind,badkind,nodesc,badreq,badsecret,missing,twice"),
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
    assertEquals(List.of("badkind", "badreq", "badsecret", "missing", "nodesc", "nokind", "ok", "twice"),
      ids(mShim.discover(null)));
    assertEquals(List.of(), mShim.describe(greeterRef("ok")).entries().stream().filter(e -> !e.name().equals("x")).toList());
    for (String id : List.of("badkind", "badreq", "badsecret", "missing", "nodesc", "nokind", "twice"))
      assertTrue(broken(id).reason().contains("m.jar"), id);
  }

  @Test
  void jt_d9_an_instance_entry_has_a_contract_id() throws Exception {
    Map<String, byte[]> classes = compile(sources("A", greeter("A", "a")));
    jar("i.jar", classes, cat(components("with,without,other"),
      greeterHeaders("with", "A", "Config", "x", "Config-x-Kind", "instance", "Config-x-Description", "d",
        "Config-x-ContractId", " com.diamondq.tengri.test.Namer ", "Config-x-Interface", Namer.class.getName()),
      greeterHeaders("without", "A", "Config", "x", "Config-x-Kind", "instance", "Config-x-Description", "d"),
      greeterHeaders("other", "A", "Config", "x", "Config-x-Kind", "text", "Config-x-Description", "d",
        "Config-x-ContractId", "com.acme.Store")));
    shim();
    assertEquals(List.of("other", "with", "without"), ids(mShim.discover(null)));
    assertTrue(broken("without").reason().contains("ContractId"));
    assertEquals(List.of(new ConfigEntryDescription("x", "d", ConfigEntryKind.instance, false, false, null,
      "com.diamondq.tengri.test.Namer", null, null)), mShim.describe(greeterRef("with")).entries());
    assertEquals(List.of(new ConfigEntryDescription("x", "d", ConfigEntryKind.text, false, false, null, null, null, null)),
      mShim.describe(greeterRef("other")).entries());
  }

  @Test
  void jt_d14_an_instance_entry_without_an_interface_fails_only_that_component() throws Exception {
    jar("i.jar", compile(sources("A", greeter("A", "a"))), cat(components("ok,noif"),
      greeterHeaders("ok", "A"),
      greeterHeaders("noif", "A", "Config", "x", "Config-x-Kind", "instance", "Config-x-Description", "d",
        "Config-x-ContractId", "com.diamondq.tengri.test.Namer")));
    shim();
    assertEquals(List.of("noif", "ok"), ids(mShim.discover(null)));
    assertTrue(broken("noif").reason().contains("no Interface"));
    assertEquals("a", startAndGreet("ok"));
  }

  @Test
  void jh_d45_an_unknown_config_entry_kind_is_refused_with_the_invalid_call_error() throws Exception {
    Map<String, byte[]> classes = compile(sources("A", greeter("A", "a")));
    jar("m.jar", classes, cat(components("ok,badkind"),
      greeterHeaders("ok", "A", "Config", "x", "Config-x-Kind", "texts", "Config-x-Description", "d"),
      greeterHeaders("badkind", "A", "Config", "x", "Config-x-Kind", "Text", "Config-x-Description", "d")));
    shim();
    assertEquals(List.of("badkind", "ok"), ids(mShim.discover(null)));
    String reason = broken("badkind").reason();
    assertTrue(reason.contains("'badkind'") && reason.contains("The name 'Text' is not a value of the enum 'ConfigEntryKind'"),
      reason);
  }

  // ---- JT-D5 ----

  @Test
  void jt_d5_auto_start_runs_after_config_shim_with_an_empty_config() throws Exception {
    jar("a.jar", compile(sources("A", counter("A"), "B", counter("B"), "C", counter("C"))), cat(components("auto,no,yes"),
      greeterHeaders("auto", "A", "AutoStart", "true"), greeterHeaders("no", "B"),
      greeterHeaders("yes", "C", "AutoStart", "yes")));
    shim();
    List<InstanceRef> running = mShim.running();
    assertEquals(1, running.size());
    assertEquals(greeterRef("auto"), running.get(0).component());
    assertEquals("n0", greet(running.get(0)));
    assertEquals(List.of("auto", "no", "yes"), ids(mShim.discover(null)));
  }

  @Test
  void jt_d13_an_auto_start_whose_constructor_throws_is_a_failing_candidate() throws Exception {
    jar("a.jar", compile(sources("A", failing("A"))), cat(components("bad"), greeterHeaders("bad", "A", "AutoStart",
      "true")));
    shim();
    assertTrue(mShim.running().isEmpty());
    assertEquals(List.of("bad"), ids(mShim.discover(null)));
    assertEquals(0, mShim.openLoaders());
    ComponentFailedException ex = broken("bad");
    assertTrue(ex.reason().contains("a.jar"), ex.reason());
    assertTrue(ex.reason().contains("never"), ex.reason());
  }

  @Test
  void jt_d13_an_auto_start_with_an_invalid_config_is_a_failing_candidate() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("bad"), greeterHeaders("bad", "A",
      "AutoStart", "true", "Config", "host", "Config-host-Kind", "text", "Config-host-Description", "The host",
      "Config-host-Required", "true")));
    shim();
    assertTrue(mShim.running().isEmpty());
    assertEquals(List.of("bad"), ids(mShim.discover(null)));
    ComponentFailedException ex = broken("bad");
    assertTrue(ex.reason().contains("host"), ex.reason());
  }

  @Test
  void jt_d13_an_io_failure_at_the_auto_start_is_retried_by_the_next_start() throws Exception {
    jar("a.jar", compile(sources("A", counter("A"))), cat(components("a"), greeterHeaders("a", "A", "AutoStart",
      "true")));
    mShim = new JarShim();
    mShim.mOpener = (urls, parent) -> {
      throw new IOException("disk gone");
    };
    mShim.configShim(config(mFolder));
    assertTrue(mShim.running().isEmpty());
    assertEquals(List.of("a"), ids(mShim.discover(null)));
    assertEquals(greeterRef("a"), mShim.describe(greeterRef("a")).component());
    mShim.mOpener = (urls, parent) -> new java.net.URLClassLoader(urls, parent);
    InstanceRef started = mShim.start(greeterRef("a"), settings());
    assertEquals(List.of(started), mShim.running());
  }

  @Test
  void jt_d5_auto_start_happens_only_at_the_first_config_shim() throws Exception {
    jar("a.jar", compile(sources("A", counter("A"))), cat(components("a"), greeterHeaders("a", "A", "AutoStart",
      "true")));
    shim();
    assertEquals(1, mShim.running().size());
    InstanceRef first = mShim.running().get(0);
    mShim.configShim(config(mFolder));
    assertEquals(List.of(first), mShim.running());
    Path other = Files.createDirectory(mTemp.resolve("other"));
    jar(other, "b.jar", compile(sources("B", counter("B"))), cat(components("b"), greeterHeaders("b", "B",
      "AutoStart", "true")));
    mShim.configShim(config(other));
    assertEquals(List.of(first), mShim.running());
    assertEquals(List.of("b"), ids(mShim.discover(null)));
  }

  @Test
  void jt_d5_a_jar_found_by_a_later_discover_is_not_auto_started() throws Exception {
    shim();
    jar("late.jar", compile(sources("A", counter("A"))), cat(components("a"), greeterHeaders("a", "A", "AutoStart",
      "true")));
    assertEquals(List.of("a"), ids(mShim.discover(null)));
    assertTrue(mShim.running().isEmpty());
  }

  // ---- JT-D6 ----

  @Test
  void jt_d6_the_folder_entry_and_config_invalid() throws Exception {
    mShim = new JarShim();
    List<ConfigEntryDescription> entries = mShim.describeShim().entries();
    assertEquals(List.of(new ConfigEntryDescription("folder", entries.get(0).description(), ConfigEntryKind.text,
      true, false, null, null, null, null)), entries);
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.running());
    ConfigInvalidException missing = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of())));
    assertEquals("folder", missing.entry());
    Path file = Files.writeString(mTemp.resolve("afile"), "x");
    ConfigInvalidException notFolder = assertThrows(ConfigInvalidException.class, () -> mShim.configShim(config(file)));
    assertEquals("folder", notFolder.entry());
    assertThrows(ConfigInvalidException.class, () -> mShim.configShim(config(mTemp.resolve("nowhere"))));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    mShim.configShim(config(mFolder));
    assertTrue(mShim.discover(null).components().isEmpty());
  }

  @Test
  void jt_d6_only_the_folder_itself_is_scanned_and_a_later_config_shim_replaces_the_folder() throws Exception {
    Path sub = Files.createDirectory(mFolder.resolve("sub"));
    jar(sub, "s.jar", compile(sources("S", greeter("S", "s"))), cat(components("s"), greeterHeaders("s", "S")));
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    assertEquals(List.of("a"), ids(mShim.discover(null)));
    InstanceRef running = mShim.start(greeterRef("a"), settings());
    mShim.configShim(config(sub));
    assertEquals(List.of("s"), ids(mShim.discover(null)));
    assertEquals(List.of(running), mShim.running());
    assertEquals("a", greet(running));
    assertEquals("s", startAndGreet("s"));
    assertThrows(ComponentNotFoundException.class, () -> mShim.start(greeterRef("a"), settings()));
  }

  @Test
  void jt_d6_discover_with_a_seed_returns_changes() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    jar("b.jar", compile(sources("B", greeter("B", "b"))), cat(components("b"), greeterHeaders("b", "B")));
    shim();
    DiscoverResult full = mShim.discover(null);
    assertTrue(full.full());
    assertEquals(List.of("a", "b"), ids(full));
    assertTrue(full.removed().isEmpty());
    // nothing changed
    DiscoverResult same = mShim.discover(full.seed());
    assertFalse(same.full());
    assertTrue(same.components().isEmpty());
    assertTrue(same.removed().isEmpty());
    // a new JAR
    jar("c.jar", compile(sources("C", greeter("C", "c"))), cat(components("c"), greeterHeaders("c", "C")));
    DiscoverResult added = mShim.discover(same.seed());
    assertFalse(added.full());
    assertEquals(List.of("c"), ids(added));
    // a changed JAR (new content, later modification time) is returned again, with its new component
    Path a = mFolder.resolve("a.jar");
    jar("a.jar", compile(sources("A", greeter("A", "a2"), "A2", greeter("A2", "x"))), cat(components("a,a2"),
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
    assertTrue(gone.components().isEmpty());
    assertEquals(List.of("b"), removedIds(gone));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(greeterRef("b")));
  }

  @Test
  void jt_d6_a_stale_or_unknown_seed_gives_a_full_result() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    for (String seed : new String[] {"", "garbage", "tengri-jar-seed-1\nF\tnot-this-folder\n", "tengri-jar-seed-1"}) {
      DiscoverResult r = mShim.discover(seed);
      assertTrue(r.full(), seed);
      assertEquals(List.of("a"), ids(r));
    }
    Path other = Files.createDirectory(mTemp.resolve("other"));
    DiscoverResult otherSeed = mShim.discover(null);
    JarShim second = new JarShim();
    second.configShim(config(other));
    assertTrue(second.discover(otherSeed.seed()).full());
    second.close();
  }

  @Test
  void jt_d6_two_instances_of_one_component_and_the_class_loader_closes_with_the_last() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"),
      greeterHeaders("a", "A", "Capabilities", "gpu=true")));
    shim();
    assertEquals(0, mShim.openLoaders());
    InstanceRef one = mShim.start(greeterRef("a"), settings("who", "x"));
    InstanceRef two = mShim.start(greeterRef("a"), settings("who", "y"));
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
    assertThrows(InstanceNotFoundException.class, () -> mShim.resolve(one));
    mShim.stop(one);
    mShim.stop(new InstanceRef("nothing", greeterRef("a"), Map.of()));
    mShim.stop(two);
    assertEquals(0, mShim.openLoaders());
    assertTrue(mShim.running().isEmpty());
    // the JAR file can be removed once its loader is closed
    Files.delete(mFolder.resolve("a.jar"));
    assertThrows(ComponentNotFoundException.class, () -> mShim.start(greeterRef("a"), settings()));
  }

  @Test
  void jt_d6_an_unknown_component_and_an_unknown_instance() throws Exception {
    shim();
    assertThrows(ComponentNotFoundException.class, () -> mShim.start(greeterRef("zz"), settings()));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(greeterRef("zz")));
    InstanceRef ghost = new InstanceRef("ghost", greeterRef("zz"), Map.of());
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(ghost));
    assertThrows(InstanceNotFoundException.class, () -> mShim.reconfigure(ghost, settings()));
    assertThrows(InstanceNotFoundException.class, () -> mShim.resolve(ghost));
  }

  // ---- JT-D7 ----

  @Test
  void jt_d7_a_class_without_the_config_constructor_is_a_failing_candidate() throws Exception {
    String old = "package p; public class Old implements com.diamondq.tengri.shim.jar.Greeter { public Old() { } "
      + "public String greet() { return \"old\"; } }";
    jar("a.jar", compile(sources("Old", old, "New", greeter("New", "new"))), cat(components("old,new"),
      greeterHeaders("old", "Old"), greeterHeaders("new", "New")));
    shim();
    assertEquals(List.of("new", "old"), ids(mShim.discover(null)));
    assertTrue(broken("old").reason().contains("constructor"));
    assertEquals("new", startAndGreet("new"));
  }

  @Test
  void jt_d7_start_passes_the_config_to_the_constructor() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    assertEquals("a:bob", greet(mShim.start(greeterRef("a"), settings("who", "bob"))));
    assertEquals("a", greet(mShim.start(greeterRef("a"), null)));
  }

  @Test
  void jt_d7_a_start_that_fails_raises_component_failed_and_closes_the_loader() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.start(greeterRef("a"), settings("fail", "true")));
    assertEquals("a", ex.componentId());
    assertTrue(ex.reason().contains("boom"));
    assertEquals(0, mShim.openLoaders());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jt_d7_restart_makes_a_new_object_with_the_same_id_and_config() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings("who", "bob"));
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
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A", "Config",
      "who", "Config-who-Kind", "text", "Config-who-Description", "Who", "Config-n-Kind", "number")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Object before = mShim.resolve(inst);
    mShim.reconfigure(inst, settings("who", "eve"));
    Object after = mShim.resolve(inst);
    assertSame(before, after);
    assertEquals("a:eve", ((Greeter) after).greet());
    assertEquals(1, mShim.running().size());
    assertEquals(inst.instanceId(), mShim.running().get(0).instanceId());
    // the constructor fails: the old object and config stay
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(inst, settings("who", "zed", "fail", "true")));
    assertSame(after, mShim.resolve(inst));
    mShim.restart(inst);
    assertEquals("a:eve", greet(inst));
    assertEquals(1, mShim.openLoaders());
  }

  // ---- JH-D41 and JH-D42 ----

  /** A greeter that logs its make and close to the list in the system property, and fails on demand. */
  private static String logged(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter, AutoCloseable { final String w; public "
      + cls + "(ComponentConfig c) { if (System.getProperty(\"jt.fail\") != null) throw new IllegalStateException(\"no\");"
      + " w = c.settings().get(\"who\"); log(\"make:\" + w); } @SuppressWarnings(\"unchecked\") static void log("
      + "String s) { ((java.util.List<String>) System.getProperties().get(\"jt.events\")).add(s); } public String "
      + "greet() { return \"l:\" + w; } public void close() { log(\"close:\" + w); } }";
  }

  /** A greeter that takes its config in place, and refuses the setting fail=true. */
  private static String inPlace(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter, com.diamondq.tengri.TengriReconfigurable { "
      + "volatile String w; public " + cls + "(ComponentConfig c) { w = c.settings().get(\"who\"); } public String greet() "
      + "{ return \"r:\" + w; } public void reconfigure(ComponentConfig c) throws Exception { if (\"true\".equals(c"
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
    jar("a.jar", compile(sources("A", logged("A"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings("who", "bob"));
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
  void jh_d69_a_restart_whose_constructor_fails_removes_the_instance() throws Exception {
    events();
    jar("a.jar", compile(sources("A", logged("A"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Greeter object = (Greeter) mShim.resolve(inst);
    System.setProperty("jt.fail", "yes");
    assertThrows(ComponentFailedException.class, () -> mShim.restart(inst));
    assertEquals(List.of("make:bob", "close:bob"), mEvents);
    assertGone(inst, object);
    assertEquals(0, mShim.openLoaders());
    // the way back is a new instance
    System.clearProperty("jt.fail");
    InstanceRef fresh = mShim.start(greeterRef("a"), settings("who", "bob"));
    assertEquals("l:bob", ((Greeter) mShim.resolve(fresh)).greet());
    assertEquals(1, mShim.running().size());
  }

  /** The instance is not in running, its proxy raises, restart and reconfigure find no instance, and stop raises nothing. */
  private void assertGone(InstanceRef inst, Greeter object) throws Exception {
    assertTrue(mShim.running().isEmpty());
    assertThrows(IllegalStateException.class, object::greet);
    assertThrows(InstanceNotFoundException.class, () -> mShim.resolve(inst));
    assertThrows(InstanceNotFoundException.class, () -> mShim.restart(inst));
    assertThrows(InstanceNotFoundException.class, () -> mShim.reconfigure(inst, settings("who", "x")));
    mShim.stop(inst);
  }

  /** A greeter that needs a handle, and whose attach fails while the system property jt.fail is set. */
  private static String handled(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter, com.diamondq.tengri.TengriHandleAware { public "
      + cls + "(ComponentConfig c) { } public void attach(com.diamondq.tengri.TengriHandle h) { if (System.getProperty("
      + "\"jt.fail\") != null) throw new IllegalStateException(\"no handle\"); } public String greet() { return \"h\"; } }";
  }

  /** A Tengri object that makes handles whose closes are counted. */
  private static Tengri tengriWithHandles(int[] closed) {
    TengriHandleControl control = (TengriHandleControl) java.lang.reflect.Proxy.newProxyInstance(
      Tengri.class.getClassLoader(), new Class<?>[] {TengriHandleControl.class}, (proxy, method, args) -> {
        if (method.getName().equals("close")) closed[0]++;
        return null;
      });
    return (Tengri) java.lang.reflect.Proxy.newProxyInstance(Tengri.class.getClassLoader(), new Class<?>[] {Tengri.class},
      (proxy, method, args) -> {
        if (method.getName().equals("newHandle")) return control;
        throw new UnsupportedOperationException(method.getName());
      });
  }

  @Test
  void jh_d69_a_restart_whose_handle_fails_removes_the_instance_and_closes_the_handle() throws Exception {
    jar("a.jar", compile(sources("A", handled("A"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    int[] closed = new int[1];
    mShim.attach(tengriWithHandles(closed));
    InstanceRef inst = mShim.start(greeterRef("a"), settings());
    Greeter object = (Greeter) mShim.resolve(inst);
    System.setProperty("jt.fail", "yes");
    assertThrows(ComponentFailedException.class, () -> mShim.restart(inst));
    assertGone(inst, object);
    assertEquals(1, closed[0]);
    assertEquals(0, mShim.openLoaders());
    System.clearProperty("jt.fail");
    assertEquals("h", ((Greeter) mShim.resolve(mShim.start(greeterRef("a"), settings()))).greet());
  }

  /** A greeter whose greet() waits for the latch in the system property jt.release, after it has counted down jt.entered. */
  private static String slow(String cls) {
    return PRE + cls + " implements com.diamondq.tengri.shim.jar.Greeter, AutoCloseable { public " + cls
      + "(ComponentConfig c) { } public String greet() { ((java.util.concurrent.CountDownLatch) System"
      + ".getProperties().get(\"jt.entered\")).countDown(); try { ((java.util.concurrent.CountDownLatch) System"
      + ".getProperties().get(\"jt.release\")).await(); } catch (InterruptedException e) { throw new "
      + "IllegalStateException(e); } return \"slow\"; } public void close() { System.setProperty(\"jt.closed\", \"yes\"); } }";
  }

  @Test
  void eo_d44_a_restart_with_a_call_stuck_in_the_old_object_succeeds() throws Exception {
    java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
    System.getProperties().put("jt.entered", entered);
    System.getProperties().put("jt.release", release);
    try {
      jar("a.jar", compile(sources("A", slow("A"))), cat(components("a"), greeterHeaders("a", "A")));
      shim();
      InstanceRef inst = mShim.start(greeterRef("a"), settings());
      Greeter object = (Greeter) mShim.resolve(inst);
      // the wait limit is long: a restart that waited would not return in time
      TengriProxy.handle(object).orElseThrow().waitLimit(java.time.Duration.ofSeconds(60));
      String[] result = new String[1];
      Thread caller = new Thread(() -> result[0] = object.greet());
      caller.start();
      assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
      long begin = System.nanoTime();
      mShim.restart(inst);
      assertTrue(System.nanoTime() - begin < java.util.concurrent.TimeUnit.SECONDS.toNanos(20));
      // the old object closed with its call still running (EO-D44 point 1)
      assertEquals("yes", System.getProperty("jt.closed"));
      assertEquals(1, mShim.running().size());
      // the call that had begun stays on the old object (EO-D44 point 2)
      release.countDown();
      caller.join(10_000);
      assertEquals("slow", result[0]);
      assertEquals("slow", object.greet());
      assertEquals(1, mShim.running().size());
    }
    finally {
      System.getProperties().remove("jt.entered");
      System.getProperties().remove("jt.release");
      System.clearProperty("jt.closed");
    }
  }

  @Test
  void jh_d53_a_close_that_throws_is_component_failed_from_stop_and_the_instance_is_gone() throws Exception {
    String bad = PRE + "A implements com.diamondq.tengri.shim.jar.Greeter, AutoCloseable { public A(ComponentConfig c) { } "
      + "public String greet() { return \"a\"; } public void close() throws Exception { throw new Exception(\"no close\"); } }";
    jar("a.jar", compile(sources("A", bad)), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings());
    Greeter object = (Greeter) mShim.resolve(inst);
    ComponentFailedException e = assertThrows(ComponentFailedException.class, () -> mShim.stop(inst));
    assertTrue(e.reason().contains("no close"), e.reason());
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
    assertThrows(IllegalStateException.class, object::greet);
    // a second stop does nothing
    mShim.stop(inst);
  }

  @Test
  void jh_d41_a_stopped_instance_makes_its_proxy_raise() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings());
    Greeter object = (Greeter) mShim.resolve(inst);
    assertEquals("a", object.greet());
    mShim.stop(inst);
    assertThrows(IllegalStateException.class, object::greet);
  }

  @Test
  void jh_d42_an_object_with_tengri_reconfigurable_takes_the_config_in_place() throws Exception {
    jar("a.jar", compile(sources("A", inPlace("A"))), cat(components("a"), greeterHeaders("a", "A")));
    shim();
    InstanceRef inst = mShim.start(greeterRef("a"), settings("who", "bob"));
    Greeter object = (Greeter) mShim.resolve(inst);
    Object real = TengriProxy.unwrap(object);
    mShim.reconfigure(inst, settings("who", "eve"));
    assertSame(real, TengriProxy.unwrap(object));
    assertEquals("r:eve", object.greet());
    // JH-D42 point 5: the method throws, so the instance keeps its config, which a restart uses again
    assertThrows(ComponentFailedException.class, () -> mShim.reconfigure(inst, settings("who", "zed", "fail", "true")));
    assertSame(real, TengriProxy.unwrap(object));
    mShim.restart(inst);
    assertEquals("r:eve", object.greet());
    assertNotSame(real, TengriProxy.unwrap(object));
  }

  @Test
  void jt_d7_a_value_of_the_wrong_kind_raises_config_invalid() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), cat(components("a"), greeterHeaders("a", "A", "Config",
      "n,f,r", "Config-n-Kind", "number", "Config-n-Description", "N", "Config-f-Kind", "flag",
      "Config-f-Description", "F", "Config-r-Kind", "text", "Config-r-Description", "R", "Config-r-Required",
      "true")));
    shim();
    // EO-D43 point 1: the host checks the kind of a value (eo_d43_*), so the shim checks only that a required entry has one
    assertEquals("r", assertThrows(ConfigInvalidException.class, () -> mShim.start(greeterRef("a"), settings()))
      .entry());
    assertEquals(0, mShim.openLoaders());
    InstanceRef ok = mShim.start(greeterRef("a"), settings("r", "x", "n", "5", "f", "true"));
    assertEquals("r", assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(ok, settings())).entry());
  }
}
