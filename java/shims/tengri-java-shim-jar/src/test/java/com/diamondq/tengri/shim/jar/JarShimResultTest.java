package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.lang.reflect.UndeclaredThrowableException;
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

/**
 * The Tengri JAR shim gives a result that is data or the proxy of a known instance, and an instance that another makes
 * is independent (EO-D35, EO-D36, JH-D49, JT-D8).
 */
public class JarShimResultTest {

  /** What the instances of the JARs record, in order (the class is shared with the JAR class loaders). */
  public static final List<String> EVENTS = new ArrayList<>();

  /** What the instance "other" returns for the model "other", set by the test. */
  public static volatile Object OTHER;

  /** The values that the instances were asked with. */
  public static final List<String> ASKED = new ArrayList<>();

  /** A filter that matches every instance. */
  private static final String ALL = "(!(zz=true))";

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

  private static final String TEST = "com.diamondq.tengri.shim.jar.JarShimResultTest";

  /** A HandleApi object whose withModel returns a new object, itself ("self") or the one of the test ("other"). */
  private static String node(String cls) {
    return "package p; import com.diamondq.tengri.shim.ComponentConfig; public class " + cls + " implements " + HAPI
      + ", com.diamondq.tengri.TengriCapabilityReporter<" + HCAP + ">, AutoCloseable { final String name; public " + cls + "(ComponentConfig c) { this(\"" + cls + "\"); } " + cls
      + "(String n) { name = n; } public String name() { return name; } public " + HAPI + " withModel(String m) { "
      + "if (m.equals(\"self\")) return this; if (m.equals(\"other\")) return (" + HAPI + ") " + TEST + ".OTHER; "
      + "return new " + cls + "(\"made-\" + m); } public java.util.Optional<" + HAPI + "> maybeModel(String m) { "
      + "return java.util.Optional.of(withModel(m)); } public " + HCAP + " reported(" + HCAP + " d) { " + TEST
      + ".ASKED.add(name + \":\" + d.streaming() + \":\" + d.limit()); return null; } public void close() { " + TEST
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

  private Tengri tengri() {
    return Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mFolder.toString()))).build();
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
  void eo_d36_a_result_that_is_not_a_known_component_raises_component_failed_and_makes_no_instance() throws Exception {
    shim("Pb");
    HandleApi object = (HandleApi) mShim.resolve(start());
    UndeclaredThrowableException thrown = assertThrows(UndeclaredThrowableException.class, () -> object.withModel("m"));
    assertInstanceOf(ComponentFailedException.class, thrown.getCause());
    assertThrows(UndeclaredThrowableException.class, () -> object.maybeModel("m"));
    // the shim made no instance of the object that the method returned, and the class loader and the object stay
    assertEquals(1, mShim.running().size());
    assertEquals(1, mShim.openLoaders());
    assertEquals("Pb", object.name());
  }

  @Test
  void eo_d26_a_component_that_returns_itself_gives_its_own_proxy() throws Exception {
    shim("Pj");
    HandleApi object = (HandleApi) mShim.resolve(start());
    assertSame(object, object.withModel("self"));
    assertSame(object, object.maybeModel("self").orElseThrow());
    assertEquals(1, mShim.running().size());
  }

  @Test
  void jh_d49_a_known_instance_that_a_method_returns_is_handed_out_as_its_proxy() throws Exception {
    jar("Pk", node("Pk"), "a");
    jar("Po", node("Po"), "o");
    Tengri tengri = tengri();
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> other = finder.acquire("(componentId=o)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<HandleApi> creator = finder.acquire("(componentId=a)", StartPolicy.ALWAYS).orElseThrow();
    OTHER = other.instance();

    HandleApi returned = creator.instance().withModel("other");
    assertSame(other.instance(), returned);
    assertEquals(other.ref().instanceId(), tengri.instanceOf(returned).orElseThrow().instanceId());
    // the stop of the creator stops no other instance: the one that it returned stays public and running
    finder.stop(creator);
    assertEquals(List.of("close Pk"), EVENTS);
    List<InstanceEntry<HandleApi>> found = finder.find("(componentId=o)");
    assertEquals(1, found.size());
    assertEquals("Po", found.get(0).instance().name());
    finder.stop(other);
  }

  @Test
  void eo_d35_an_instance_that_another_makes_is_listed_found_and_independent_of_its_creator() throws Exception {
    jar("Pl", node("Pl"), "a");
    jar("Pq", node("Pq"), "o");
    Tengri tengri = tengri();
    ComponentFinder<HandleApi> finder = tengri.finder(HandleApi.class);
    InstanceEntry<HandleApi> creator = finder.acquire("(componentId=a)", StartPolicy.ALWAYS).orElseThrow();
    // the creator asks the finder for another component, which is an ordinary instance
    InstanceEntry<HandleApi> made = finder.acquire("(componentId=o)", StartPolicy.ALWAYS).orElseThrow();
    assertEquals(2, finder.find(ALL).size());
    assertEquals(1, finder.find("(componentId=o)").size());
    assertEquals(made.ref().instanceId(), finder.acquire("(componentId=o)", StartPolicy.NEVER).orElseThrow().ref()
      .instanceId());

    finder.stop(creator);
    assertEquals(List.of("close Pl"), EVENTS);
    assertEquals(1, finder.find(ALL).size());
    assertEquals("Pq", made.instance().name());
    finder.stop(made);
  }

  @Test
  void eo_d35_restart_and_reconfigure_of_one_instance_stop_no_other() throws Exception {
    shim("Pn");
    InstanceRef creator = start();
    InstanceRef other = start();
    HandleApi otherObject = (HandleApi) mShim.resolve(other);

    mShim.restart(creator);
    assertEquals(List.of("close Pn"), EVENTS);
    mShim.reconfigure(creator, new ComponentConfig(Map.of()));
    assertEquals(List.of("close Pn", "close Pn"), EVENTS);
    assertEquals(2, mShim.running().size());
    assertEquals("Pn", otherObject.name());
    assertSame(otherObject, mShim.resolve(other));
  }

  @Test
  void eo_d35_the_stop_of_an_instance_stops_no_other_and_the_close_of_the_shim_stops_every_one() throws Exception {
    shim("Ph");
    InstanceRef first = start();
    start();
    assertEquals(1, mShim.openLoaders());
    mShim.stop(first);
    assertEquals(List.of("close Ph"), EVENTS);
    assertEquals(1, mShim.running().size());
    // the class loader stays open for the instance that runs
    assertEquals(1, mShim.openLoaders());
    // stop of an instance that is gone raises no error
    mShim.stop(first);
    mShim.close();
    assertEquals(List.of("close Ph", "close Ph"), EVENTS);
    assertTrue(mShim.running().isEmpty());
    assertEquals(0, mShim.openLoaders());
  }

  @Test
  void eo_d36_an_instance_is_asked_for_its_capabilities_with_its_own_described_values() throws Exception {
    shim("Pc");
    InstanceRef ref = start();
    assertEquals(values(false, 1), ref.capabilities());
    assertEquals(List.of("Pc:false:1"), ASKED);
  }
}
