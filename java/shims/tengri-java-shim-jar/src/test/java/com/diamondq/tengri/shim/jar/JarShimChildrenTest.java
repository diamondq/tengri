package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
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

/** The Tengri JAR shim wraps a component that returns instances (EO-D35, EO-D26, JT-D8 points 1 and 2). */
public class JarShimChildrenTest {

  /** What the instances of the JARs record, in order (the class is shared with the JAR class loaders). */
  public static final List<String> EVENTS = new ArrayList<>();

  /** What the instance "other" returns for the model "other", set by the test. */
  public static volatile Object OTHER;

  /** The values that the instances were asked with. */
  public static final List<String> ASKED = new ArrayList<>();

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarShim mShim;

  @BeforeEach
  void setUp() throws IOException {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    EVENTS.clear();
    ASKED.clear();
    OTHER = null;
  }

  @AfterEach
  void tearDown() {
    if (mShim != null) mShim.close();
  }

  private static final String HAPI = "com.diamondq.tengri.shim.jar.HandleApi";

  private static final String HCAP = HAPI + ".HandleApiCapabilities";

  private static final String TEST = "com.diamondq.tengri.shim.jar.JarShimChildrenTest";

  /** A HandleApi object whose withModel returns a new object, itself ("self") or the one of the test ("other"). */
  private static String node(String cls) {
    return "package p; import com.diamondq.tengri.shim.ComponentConfig; public class " + cls + " implements " + HAPI
      + ", com.diamondq.tengri.TengriCapabilityReporter<" + HCAP + ">, AutoCloseable { final String name; public " + cls + "(ComponentConfig c) { this(\"" + cls + "\"); } " + cls
      + "(String n) { name = n; } public String name() { return name; } public " + HAPI + " withModel(String m) { "
      + "if (m.equals(\"self\")) return this; if (m.equals(\"other\")) return (" + HAPI + ") " + TEST + ".OTHER; "
      + "return new " + cls + "(\"child-\" + m); } public java.util.Optional<" + HAPI + "> maybeModel(String m) { "
      + "return java.util.Optional.of(withModel(m)); } public " + HCAP + " reported(" + HCAP + " d) { " + TEST
      + ".ASKED.add(name + \":\" + d.streaming() + \":\" + d.limit()); return name.startsWith(\"child\") ? new "
      + HCAP + "(d.streaming(), d.limit() + 100) : null; } public void close() { " + TEST
      + ".EVENTS.add(\"close \" + name); } }";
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

  /** Writes a JAR with one component with the id given, of the contract HandleApi. */
  private void jar(String cls, String source, String componentId) throws Exception {
    Manifest mf = new Manifest();
    String h = "Tengri-Component-" + componentId + "-";
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Components", componentId);
    mf.getMainAttributes().putValue(h + "Interface", HAPI);
    mf.getMainAttributes().putValue(h + "ContractId", "com.diamondq.tengri.test.HandleApi");
    mf.getMainAttributes().putValue(h + "Class", "p." + cls);
    mf.getMainAttributes().putValue(h + "Capabilities", "streaming=false,limit=1");
    try (OutputStream os = Files.newOutputStream(mFolder.resolve(cls + ".jar"));
      JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : compile(cls, source).entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
  }

  private JarShim shim(String cls) throws Exception {
    jar(cls, node(cls), "a");
    mShim = new JarShim();
    mShim.configShim(new ShimConfig(Map.of("folder", mFolder.toString())));
    return mShim;
  }

  private static Map<String, CapabilityValue> values(boolean streaming, long limit) {
    return new HandleApi.HandleApiCapabilities(streaming, limit).toValues();
  }

  private InstanceRef start() throws Exception {
    return mShim.start(new ComponentRef("a", "com.diamondq.tengri.test.HandleApi"), new ComponentConfig(Map.of()));
  }

  private List<InstanceRef> children() {
    return mShim.running().stream().filter(i -> i.parentInstanceId() != null).toList();
  }

  @Test
  void jt_d8_a_marked_contract_and_an_unmarked_one_both_get_the_stable_proxy() throws Exception {
    shim("Pa");
    assertTrue(Proxy.isProxyClass(mShim.resolve(start()).getClass()));

    Path other = Files.createDirectory(mTemp.resolve("plain"));
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Components", "g");
    mf.getMainAttributes().putValue("Tengri-Component-g-Interface", Greeter.class.getName());
    mf.getMainAttributes().putValue("Tengri-Component-g-ContractId", "com.diamondq.tengri.test.Greeter");
    mf.getMainAttributes().putValue("Tengri-Component-g-Class", "p.Gr");
    String source = "package p; public class Gr implements com.diamondq.tengri.shim.jar.Greeter { public Gr("
      + "com.diamondq.tengri.shim.ComponentConfig c) { } public String greet() { return \"hi\"; } }";
    try (OutputStream os = Files.newOutputStream(other.resolve("Gr.jar")); JarOutputStream jos = new JarOutputStream(os,
      mf)) {
      for (Map.Entry<String, byte[]> e : compile("Gr", source).entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
    JarShim plain = new JarShim();
    try {
      plain.configShim(new ShimConfig(Map.of("folder", other.toString())));
      Object object = plain.resolve(plain.start(new ComponentRef("g", "com.diamondq.tengri.test.Greeter"), new ComponentConfig(Map.of())));
      assertTrue(Proxy.isProxyClass(object.getClass()));
      assertNotNull(TengriProxy.unwrap(object));
      assertEquals("hi", ((Greeter) object).greet());
    }
    finally {
      plain.close();
    }
  }

  @Test
  void eo_d35_a_returned_new_object_is_a_child_instance() throws Exception {
    shim("Pb");
    InstanceRef parent = start();
    HandleApi child = ((HandleApi) mShim.resolve(parent)).withModel("m");
    assertEquals("child-m", child.name());
    List<InstanceRef> children = children();
    assertEquals(1, children.size());
    InstanceRef instance = children.get(0);
    assertEquals(parent.instanceId(), instance.parentInstanceId());
    assertEquals(new ComponentRef("a/withModel", "com.diamondq.tengri.test.HandleApi"), instance.component());
    assertNotEquals(parent.instanceId(), instance.instanceId());
    assertEquals(2, mShim.running().size());
    assertSame(child, mShim.resolve(instance));
  }

  @Test
  void eo_d35_a_child_starts_with_the_values_of_its_parent_and_its_own_answer_replaces_them() throws Exception {
    shim("Pc");
    InstanceRef parent = start();
    assertEquals(values(false, 1), parent.capabilities());
    ((HandleApi) mShim.resolve(parent)).withModel("m");
    assertEquals(values(false, 101), children().get(0).capabilities());
    // the parent answered with the described values, and the child was asked with the values of its parent
    assertEquals(List.of("Pc:false:1", "child-m:false:1"), ASKED);
  }

  @Test
  void eo_d35_a_child_cannot_be_restarted_or_reconfigured() throws Exception {
    shim("Pd");
    ((HandleApi) mShim.resolve(start())).withModel("m");
    InstanceRef child = children().get(0);
    assertThrows(NotRestartableException.class, () -> mShim.restart(child));
    assertThrows(NotRestartableException.class, () -> mShim.reconfigure(child, new ComponentConfig(Map.of())));
    assertEquals(1, children().size());
  }

  @Test
  void eo_d35_the_stop_of_a_child_closes_its_object_and_leaves_its_parent() throws Exception {
    shim("Pe");
    InstanceRef parent = start();
    HandleApi parentObject = (HandleApi) mShim.resolve(parent);
    HandleApi child = parentObject.withModel("m");
    mShim.stop(children().get(0));
    assertEquals(List.of("close child-m"), EVENTS);
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("Pe", parentObject.name());
    assertEquals(1, mShim.running().size());
    // the class loader stays open for the parent
    assertEquals(1, mShim.openLoaders());
    // stop of a child that is gone raises no error
    mShim.stop(new InstanceRef("c-gone", new ComponentRef("a/withModel", "com.diamondq.tengri.test.HandleApi"), Map.of(), null));
  }

  @Test
  void eo_d35_the_stop_of_a_parent_stops_its_children_first() throws Exception {
    shim("Pf");
    InstanceRef parent = start();
    HandleApi parentObject = (HandleApi) mShim.resolve(parent);
    HandleApi first = parentObject.withModel("a");
    HandleApi second = parentObject.withModel("b");
    mShim.stop(parent);
    assertEquals(List.of("close child-a", "close child-b", "close Pf"), EVENTS);
    assertTrue(mShim.running().isEmpty());
    assertThrows(IllegalStateException.class, first::name);
    assertThrows(IllegalStateException.class, second::name);
    assertThrows(IllegalStateException.class, parentObject::name);
  }

  @Test
  void jt_d8_the_last_instance_of_a_jar_stops_with_a_child_still_running() throws Exception {
    shim("Pg");
    InstanceRef parent = start();
    ((HandleApi) mShim.resolve(parent)).withModel("m");
    // the child runs, so the class loader is open
    assertEquals(1, mShim.openLoaders());
    mShim.stop(parent);
    // the child closed first, while the class loader was still open, and then the loader closed
    assertEquals(List.of("close child-m", "close Pg"), EVENTS);
    assertEquals(0, mShim.openLoaders());
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void eo_d35_closing_the_shim_stops_the_children_first() throws Exception {
    shim("Ph");
    ((HandleApi) mShim.resolve(start())).withModel("a");
    mShim.close();
    assertEquals(List.of("close child-a", "close Ph"), EVENTS);
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
  }

  @Test
  void eo_d35_a_restart_of_the_parent_keeps_the_proxy_marked_and_its_children_working() throws Exception {
    shim("Pi");
    InstanceRef parent = start();
    mShim.restart(parent);
    Object object = mShim.resolve(parent);
    assertTrue(Proxy.isProxyClass(object.getClass()));
    assertEquals("child-x", ((HandleApi) object).withModel("x").name());
    assertEquals(1, children().size());
  }

  @Test
  void eo_d35_a_restart_stops_the_children_deepest_first() throws Exception {
    shim("Pm");
    InstanceRef parent = start();
    HandleApi parentObject = (HandleApi) mShim.resolve(parent);
    HandleApi child = parentObject.withModel("a");
    HandleApi grandchild = child.withModel("b");
    assertEquals(2, children().size());
    EVENTS.clear();
    mShim.restart(parent);
    // JH-D42 point 4: the old object closes first, and the children stop once the new object has answered
    assertEquals(List.of("close Pm", "close child-b", "close child-a"), EVENTS);
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, grandchild::name);
    // the parent can make a new child afterwards
    assertEquals("child-c", ((HandleApi) mShim.resolve(parent)).withModel("c").name());
    assertEquals(1, children().size());
  }

  @Test
  void eo_d35_a_reconfigure_stops_the_children() throws Exception {
    shim("Pn");
    InstanceRef parent = start();
    HandleApi child = ((HandleApi) mShim.resolve(parent)).withModel("a");
    mShim.reconfigure(parent, new ComponentConfig(Map.of()));
    assertTrue(children().isEmpty());
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("child-d", ((HandleApi) mShim.resolve(parent)).withModel("d").name());
  }

  @Test
  void eo_d35_a_failed_reconfigure_leaves_the_children_running() throws Exception {
    jar("Pp", node("Pp").replace("public Pp(ComponentConfig c) { this(\"Pp\"); }",
      "public Pp(ComponentConfig c) { this(\"Pp\"); if (c.settings().containsKey(\"bad\")) throw new "
        + "IllegalStateException(\"bad\"); }"), "a");
    mShim = new JarShim();
    mShim.configShim(new ShimConfig(Map.of("folder", mFolder.toString())));
    InstanceRef parent = start();
    HandleApi object = (HandleApi) mShim.resolve(parent);
    HandleApi child = object.withModel("a");
    assertThrows(com.diamondq.tengri.shim.ComponentFailedException.class, () -> mShim.reconfigure(parent,
      new ComponentConfig(Map.of("bad", "1"))));
    assertEquals(1, children().size());
    assertEquals("child-a", child.name());
    assertSame(object, mShim.resolve(parent));
    assertEquals("Pp", object.name());
  }

  @Test
  void eo_d26_a_component_that_returns_itself_makes_no_child()throws Exception {
    shim("Pj");
    HandleApi object = (HandleApi) mShim.resolve(start());
    assertSame(object, object.withModel("self"));
    assertTrue(children().isEmpty());
    assertEquals(1, mShim.running().size());
  }

  private Tengri tengri() {
    return Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mFolder.toString()))).build();
  }

  @Test
  void eo_d26_an_instance_from_the_provider_is_returned_as_it_is() throws Exception {
    jar("Pk", node("Pk"), "a");
    jar("Po", node("Po"), "o");
    Tengri tengri = tengri();
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> other = finder.acquire("(componentId=o)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<HandleApi> parent = finder.acquire("(componentId=a)", StartPolicy.ALWAYS).orElseThrow();
    OTHER = other.instance();

    HandleApi returned = parent.instance().withModel("other");
    assertSame(other.instance(), returned);
    InstanceRef known = tengri.instanceOf(returned).orElseThrow();
    assertEquals(other.ref().instanceId(), known.instanceId());
    assertNull(known.parentInstanceId());
    // the producer stops, and the instance that it returned stays public and running
    finder.stop(parent);
    assertEquals(List.of("close Pk"), EVENTS);
    List<InstanceEntry<HandleApi>> found = finder.find("(componentId=o)");
    assertEquals(1, found.size());
    assertEquals("Po", found.get(0).instance().name());
    finder.stop(other);
  }

  @Test
  void jt_d8_a_child_that_stop_closes_is_not_listed_by_find() throws Exception {
    jar("Pl", node("Pl"), "a");
    Tengri tengri = tengri();
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> parent = finder.acquire("(componentId=a)", StartPolicy.ALWAYS).orElseThrow();
    HandleApi child = parent.instance().withModel("m");
    assertEquals("child-m", child.name());
    InstanceEntry<HandleApi> instance = finder.instanceOf(child).orElseThrow();
    assertEquals(parent.ref().instanceId(), instance.ref().parentInstanceId());
    assertEquals(1, finder.find("(componentId=a)").size());
    assertEquals(1, finder.find("(!(zz=true))").size());

    finder.stop(instance);
    assertEquals(List.of("close child-m"), EVENTS);
    assertThrows(IllegalStateException.class, child::name);
    assertEquals("Pl", parent.instance().name());
    assertEquals(1, finder.find("(!(zz=true))").size());
    assertNotSame(parent.instance(), child);
    finder.stop(parent);
  }
}
