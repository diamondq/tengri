package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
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

/**
 * JT-D11: the manifest of a JAR declares a dependency as a config entry of kind instance, with its contract id, its Java
 * contract class, a filter and a shared flag.
 */
public class JarShimDependencyTest {

  /** The value of the entry "dep" that the consumers were started with (the class is shared with the JAR loaders). */
  public static final List<String> SEEN = new ArrayList<>();

  private static final String NAMER_ID = "com.diamondq.tengri.test.Namer";

  private static final String GREETER_ID = "com.diamondq.tengri.test.Greeter";

  @TempDir
  Path mTemp;

  private Path mFolder;

  private JarShim mShim;

  @BeforeEach
  void setUp() throws IOException {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    SEEN.clear();
  }

  @AfterEach
  void tearDown() {
    if (mShim != null) mShim.close();
  }

  private Map<String, byte[]> compile() throws Exception {
    String pre = "package p; import com.diamondq.tengri.shim.ComponentConfig; public class ";
    Map<String, String> sources = new LinkedHashMap<>();
    sources.put("Cons", pre + "Cons implements com.diamondq.tengri.shim.jar.Greeter { public Cons(ComponentConfig c) { "
      + "com.diamondq.tengri.shim.jar.JarShimDependencyTest.SEEN.add(String.valueOf(c.settings().get(\"dep\"))); } "
      + "public String greet() { return \"cons\"; } }");
    sources.put("Prov", pre + "Prov implements com.diamondq.tengri.shim.jar.Namer { public Prov(ComponentConfig c) { } "
      + "public String name() { return \"prov\"; } }");
    Path src = Files.createTempDirectory(mTemp, "src");
    Path out = Files.createTempDirectory(mTemp, "out");
    Path a = Paths.get(Greeter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path b = Paths.get(ComponentConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-cp", a + File.pathSeparator + b));
    for (Map.Entry<String, String> e : sources.entrySet()) {
      Path f = src.resolve("p/" + e.getKey() + ".java");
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

  /** Writes a JAR with the consumer "cons" (a Greeter) whose entry "dep" has the extra headers, and the provider "prov". */
  private void jar(String... entryHeaders) throws Exception {
    Manifest mf = new Manifest();
    Attributes m = mf.getMainAttributes();
    m.put(Attributes.Name.MANIFEST_VERSION, "1.0");
    m.putValue("Tengri-Components", "cons,prov");
    m.putValue("Tengri-Component-cons-Interface", Greeter.class.getName());
    m.putValue("Tengri-Component-cons-ContractId", GREETER_ID);
    m.putValue("Tengri-Component-cons-Class", "p.Cons");
    m.putValue("Tengri-Component-cons-Config", "dep");
    m.putValue("Tengri-Component-cons-Config-dep-Kind", "instance");
    m.putValue("Tengri-Component-cons-Config-dep-Description", "The provider");
    m.putValue("Tengri-Component-cons-Config-dep-ContractId", NAMER_ID);
    for (int i = 0; i < entryHeaders.length; i += 2)
      m.putValue("Tengri-Component-cons-Config-dep-" + entryHeaders[i], entryHeaders[i + 1]);
    m.putValue("Tengri-Component-prov-Interface", Namer.class.getName());
    m.putValue("Tengri-Component-prov-ContractId", NAMER_ID);
    m.putValue("Tengri-Component-prov-Class", "p.Prov");
    try (OutputStream os = Files.newOutputStream(mFolder.resolve("d.jar")); JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : compile().entrySet()) {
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

  private static ComponentRef cons() {
    return new ComponentRef("cons", GREETER_ID);
  }

  private ComponentFailedException broken() throws Exception {
    // the component is still listed, and describe and start of it fail (JT-D10 point 1)
    assertEquals(2, mShim.discover(null).components().size());
    ComponentFailedException e = assertThrows(ComponentFailedException.class, () -> mShim.describe(cons()));
    assertThrows(ComponentFailedException.class, () -> mShim.start(cons(), new ComponentConfig(Map.of())));
    assertTrue(e.reason().contains("d.jar") && e.reason().contains("'cons'") && e.reason().contains("dep"), e.reason());
    return e;
  }

  @Test
  void jt_d11_the_entry_has_the_filter_and_the_shared_flag() throws Exception {
    jar("Interface", Namer.class.getName(), "Filter", " (componentId=prov) ", "Shared", "false");
    shim();
    assertEquals(List.of(new ConfigEntryDescription("dep", "The provider", ConfigEntryKind.instance, false, false, null,
      NAMER_ID, "(componentId=prov)", Boolean.FALSE)), mShim.describe(cons()).entries());
  }

  @Test
  void jt_d11_shared_is_true_or_false_and_an_absent_one_is_left_to_the_host() throws Exception {
    jar("Interface", Namer.class.getName(), "Filter", "(componentId=prov)", "Shared", "true");
    shim();
    assertEquals(Boolean.TRUE, mShim.describe(cons()).entries().get(0).shared());
    mShim.close();
    jar("Interface", Namer.class.getName(), "Filter", "(componentId=prov)");
    shim();
    ConfigEntryDescription e = mShim.describe(cons()).entries().get(0);
    assertEquals(null, e.shared());
    assertEquals("(componentId=prov)", e.filter());
  }

  @Test
  void jt_d11_a_shared_that_is_not_true_or_false_is_a_fault_of_the_component() throws Exception {
    jar("Interface", Namer.class.getName(), "Shared", "yes");
    shim();
    assertTrue(broken().reason().contains("Shared"));
  }

  @Test
  void jt_d14_an_instance_entry_without_an_interface_is_a_failing_candidate() throws Exception {
    jar("Filter", "(componentId=prov)");
    shim();
    assertTrue(broken().reason().contains("no Interface"));
  }

  @Test
  void jt_d14_an_entry_of_another_kind_needs_no_interface() throws Exception {
    jar("Kind", "text");
    shim();
    assertEquals(ConfigEntryKind.text, mShim.describe(cons()).entries().get(0).kind());
  }

  @Test
  void jt_d11_a_filter_and_a_shared_flag_of_another_kind_are_ignored() throws Exception {
    jar("Kind", "text", "Interface", "java.lang.Nothing", "Filter", "(a=b)", "Shared", "false");
    shim();
    assertEquals(List.of(new ConfigEntryDescription("dep", "The provider", ConfigEntryKind.text, false, false, null, null,
      null, null)), mShim.describe(cons()).entries());
  }

  @Test
  void jt_d11_an_interface_that_is_not_found_is_a_fault_of_the_component() throws Exception {
    jar("Interface", "com.acme.NoSuchContract", "Filter", "(componentId=prov)");
    shim();
    assertTrue(broken().reason().contains("com.acme.NoSuchContract"));
  }

  @Test
  void jt_d11_an_interface_that_is_not_a_contract_is_a_fault_of_the_component() throws Exception {
    jar("Interface", "java.lang.Runnable");
    shim();
    assertTrue(broken().reason().contains("java.lang.Runnable") && broken().reason().contains("not a contract"));
    mShim.close();
    jar("Interface", "java.lang.String");
    shim();
    assertTrue(broken().reason().contains("not a contract"));
  }

  @Test
  void jt_d11_an_interface_with_another_contract_id_is_a_fault_of_the_component() throws Exception {
    jar("Interface", Greeter.class.getName());
    shim();
    String reason = broken().reason();
    assertTrue(reason.contains(GREETER_ID) && reason.contains(NAMER_ID), reason);
  }

  @Test
  void jt_d11_a_declared_dependency_is_filled_by_the_host_and_handed_over_as_a_proxy() throws Exception {
    jar("Interface", Namer.class.getName(), "Filter", "(componentId=prov)");
    try (Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mFolder.toString()))).build()) {
      InstanceEntry<Greeter> consumer =
        tengri.finder(Greeter.class).acquire("(componentId=cons)", StartPolicy.ALWAYS).orElseThrow();
      // the provider started before the consumer, and its instance id is the value of the entry
      assertEquals(1, SEEN.size());
      InstanceEntry<Object> provider = tengri.instanceById(SEEN.get(0)).orElseThrow();
      assertEquals("prov", provider.ref().component().componentId());
      assertTrue(provider.instance() instanceof Namer);
      assertTrue(TengriProxy.handle(provider.instance()).isPresent(), "a proxy of the core API");
      assertEquals("prov", ((Namer) provider.instance()).name());
      assertEquals("cons", consumer.instance().greet());
    }
  }

  @Test
  void jt_d11_a_value_of_the_caller_wins_over_the_filter() throws Exception {
    jar("Interface", Namer.class.getName(), "Filter", "(componentId=prov)");
    try (Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", mFolder.toString()))).build()) {
      InstanceEntry<Namer> own =
        tengri.finder(Namer.class).acquire("(componentId=prov)", StartPolicy.ALWAYS).orElseThrow();
      tengri.finder(Greeter.class).acquire("(componentId=cons)", StartPolicy.ALWAYS,
        new ComponentConfig(Map.of("dep", own.ref().instanceId()))).orElseThrow();
      assertEquals(List.of(own.ref().instanceId()), SEEN);
      assertEquals(1, tengri.finder(Namer.class).find("(componentId=prov)").size());
    }
  }
}
