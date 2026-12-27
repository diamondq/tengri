package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.Tengri;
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

/**
 * JT-D1 and JT-D3: the Tengri JAR shim. The plugin JARs are built in each test, with the JDK compiler.
 */
class JarPluginSourceTest {

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarPluginSource mSource;

  @BeforeEach
  void setUp() throws IOException {
    mFolder = Files.createDirectory(mTemp.resolve("plugins"));
  }

  @AfterEach
  void tearDown() {
    if (mSource != null) mSource.close();
  }

  private static String classpath() throws Exception {
    Path a = Paths.get(Greeter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    return a.toString();
  }

  /** Compiles one class (a source holding its fully qualified name) and returns the class files by entry name. */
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

  private static String greeter(String cls, String text) {
    return "package p; public class " + cls + " implements com.diamondq.tengri.shim.jar.Greeter { public String "
      + "greet() { return \"" + text + "\"; } }";
  }

  private static String namer(String cls, String text) {
    return "package p; public class " + cls + " implements com.diamondq.tengri.shim.jar.Namer { public String "
      + "name() { return \"" + text + "\"; } }";
  }

  private static Map<String, String> sources(String... pairs) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      m.put("p." + pairs[i], pairs[i + 1]);
    return m;
  }

  /** Writes a JAR with the main headers given as name/value pairs. */
  private void jar(String fileName, Map<String, byte[]> classes, String... headers) throws IOException {
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    for (int i = 0; i < headers.length; i += 2)
      mf.getMainAttributes().putValue(headers[i], headers[i + 1]);
    try (OutputStream os = Files.newOutputStream(mFolder.resolve(fileName));
      JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : classes.entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
  }

  private static List<String> greetings(JarPluginSource source, String criteria) {
    return source.find(Greeter.class, criteria).stream().map(Greeter::greet).sorted().collect(Collectors.toList());
  }

  @Test
  void jt_d1_one_implementation() throws Exception {
    jar("one.jar", compile(sources("A", greeter("A", "hello"))), "Tengri-Plugins", "a", "Tengri-Plugin-a-Interface",
      Greeter.class.getName(), "Tengri-Plugin-a-Class", "p.A", "Tengri-Plugin-a-Capabilities", "gpu=true,version=2");
    mSource = new JarPluginSource(mFolder);
    assertEquals(1, mSource.pluginCount());
    assertEquals(List.of("hello"), greetings(mSource, "(gpu=true)"));
    assertEquals(List.of(), greetings(mSource, "(gpu=false)"));
    assertEquals(List.of("hello"), greetings(mSource, "(version>=2)"));
    assertEquals(List.of(), mSource.find(Namer.class, "(gpu=true)"));
  }

  @Test
  void jt_d1_several_implementations_of_one_interface() throws Exception {
    jar("two.jar", compile(sources("A", greeter("A", "one"), "B", greeter("B", "two"))), "Tengri-Plugins", "a, b",
      "Tengri-Plugin-a-Interface", Greeter.class.getName(), "Tengri-Plugin-a-Class", "p.A",
      "Tengri-Plugin-a-Capabilities", "level=1", "Tengri-Plugin-b-Interface", Greeter.class.getName(),
      "Tengri-Plugin-b-Class", "p.B", "Tengri-Plugin-b-Capabilities", "level=2");
    mSource = new JarPluginSource(mFolder);
    assertEquals(List.of("one", "two"), greetings(mSource, "(level>=1)"));
    assertEquals(List.of("two"), greetings(mSource, "(level>=2)"));
  }

  @Test
  void jt_d1_implementations_of_different_interfaces() throws Exception {
    jar("mix.jar", compile(sources("A", greeter("A", "hi"), "B", namer("B", "bob"))), "Tengri-Plugins", "g,n",
      "Tengri-Plugin-g-Interface", Greeter.class.getName(), "Tengri-Plugin-g-Class", "p.A",
      "Tengri-Plugin-n-Interface", Namer.class.getName(), "Tengri-Plugin-n-Class", "p.B");
    mSource = new JarPluginSource(mFolder);
    assertEquals(2, mSource.pluginCount());
    assertEquals(List.of("hi"), greetings(mSource, "(!(x=1))"));
    assertEquals("bob", mSource.find(Namer.class, "(!(x=1))").get(0).name());
  }

  @Test
  void jt_d1_several_jars_through_the_host() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), "Tengri-Plugins", "a", "Tengri-Plugin-a-Interface",
      Greeter.class.getName(), "Tengri-Plugin-a-Class", "p.A", "Tengri-Plugin-a-Capabilities", "gpu=true");
    jar("b.jar", compile(sources("B", greeter("B", "b"))), "Tengri-Plugins", "b", "Tengri-Plugin-b-Interface",
      Greeter.class.getName(), "Tengri-Plugin-b-Class", "p.B", "Tengri-Plugin-b-Capabilities", "gpu=false");
    mSource = new JarPluginSource(mFolder);
    Tengri tengri = Tengri.builder().source(mSource).build();
    List<Greeter> found = tengri.provider(Greeter.class).find("(gpu=true)");
    assertEquals(1, found.size());
    assertEquals("a", found.get(0).greet());
    assertEquals(2, tengri.provider(Greeter.class).find("(|(gpu=true)(gpu=false))").size());
  }

  @Test
  void jt_d1_missing_header_means_no_plugin() throws Exception {
    jar("none.jar", compile(sources("A", greeter("A", "x"))));
    Files.writeString(mFolder.resolve("notajar.jar"), "garbage");
    Files.writeString(mFolder.resolve("readme.txt"), "ignored");
    mSource = new JarPluginSource(mFolder);
    assertEquals(0, mSource.pluginCount());
  }

  @Test
  void jt_d3_malformed_plugins_are_skipped_and_others_load() throws Exception {
    Map<String, byte[]> classes = compile(
      sources("Good", greeter("Good", "good"), "Bad", "package p; public class Bad { }", "Caps", greeter("Caps", "c")));
    jar("m.jar", classes, "Tengri-Plugins", "good,noiface,noclass,unknown,notimpl,badcaps,bad id,good",
      "Tengri-Plugin-good-Interface", Greeter.class.getName(), "Tengri-Plugin-good-Class", "p.Good",
      "Tengri-Plugin-noiface-Class", "p.Good", "Tengri-Plugin-noclass-Interface", Greeter.class.getName(),
      "Tengri-Plugin-unknown-Interface", Greeter.class.getName(), "Tengri-Plugin-unknown-Class", "p.Missing",
      "Tengri-Plugin-notimpl-Interface", Greeter.class.getName(), "Tengri-Plugin-notimpl-Class", "p.Bad",
      "Tengri-Plugin-badcaps-Interface", Greeter.class.getName(), "Tengri-Plugin-badcaps-Class", "p.Caps",
      "Tengri-Plugin-badcaps-Capabilities", "gpu");
    jar("zz.jar", compile(sources("B", greeter("B", "later"))), "Tengri-Plugins", "b", "Tengri-Plugin-b-Interface",
      Greeter.class.getName(), "Tengri-Plugin-b-Class", "p.B");
    mSource = new JarPluginSource(mFolder);
    assertEquals(2, mSource.pluginCount());
    assertEquals(List.of("good", "later"), greetings(mSource, "(!(x=1))"));
  }

  @Test
  void jt_d3_capability_types() {
    Map<String, Object> caps = JarPluginSource.parseCapabilities("gpu=true, off=false,n=-3,name=alpha beta,e=");
    assertEquals(Boolean.TRUE, caps.get("gpu"));
    assertEquals(Boolean.FALSE, caps.get("off"));
    assertEquals(-3L, caps.get("n"));
    assertEquals("alpha beta", caps.get("name"));
    assertEquals("", caps.get("e"));
    assertTrue(JarPluginSource.parseCapabilities(null).isEmpty());
    for (String bad : new String[] {"gpu", "=1", "a=1,,b=2", "a=1,"}) {
      try {
        JarPluginSource.parseCapabilities(bad);
        throw new AssertionError("expected a fault for " + bad);
      }
      catch (IllegalArgumentException expected) {
        // expected
      }
    }
  }

  @Test
  void jt_d3_long_headers_wrap_and_still_read() throws Exception {
    StringBuilder caps = new StringBuilder("c0=0");
    for (int i = 1; i < 40; i++)
      caps.append(",capability").append(i).append('=').append(i);
    jar("long.jar", compile(sources("A", greeter("A", "long"))), "Tengri-Plugins", "a",
      "Tengri-Plugin-a-Interface", Greeter.class.getName(), "Tengri-Plugin-a-Class", "p.A",
      "Tengri-Plugin-a-Capabilities", caps.toString());
    mSource = new JarPluginSource(mFolder);
    assertEquals(List.of("long"), greetings(mSource, "(capability39>=39)"));
  }

  @Test
  void jt_d3_one_class_loader_per_jar_with_the_shim_loader_as_parent() throws Exception {
    jar("a.jar", compile(sources("A", greeter("A", "a"))), "Tengri-Plugins", "a", "Tengri-Plugin-a-Interface",
      Greeter.class.getName(), "Tengri-Plugin-a-Class", "p.A");
    jar("b.jar", compile(sources("B", greeter("B", "b"))), "Tengri-Plugins", "b", "Tengri-Plugin-b-Interface",
      Greeter.class.getName(), "Tengri-Plugin-b-Class", "p.B");
    mSource = new JarPluginSource(mFolder);
    List<Greeter> found = mSource.find(Greeter.class, "(!(x=1))");
    assertEquals(2, found.size());
    ClassLoader first = found.get(0).getClass().getClassLoader();
    ClassLoader second = found.get(1).getClass().getClassLoader();
    assertNotSame(first, second);
    assertSame(JarPluginSource.class.getClassLoader(), first.getParent());
    assertSame(JarPluginSource.class.getClassLoader(), second.getParent());
    assertSame(Greeter.class, found.get(0).getClass().getInterfaces()[0]);
  }
}
