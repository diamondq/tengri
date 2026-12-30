package com.diamondq.tengri.shim.jar;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** JH-D35 point 2: the Tengri JAR shim checks the tag of an any in a call, also for a contract that is not marked. */
class JarShimAnyTest {

  @TempDir
  Path mTemp;

  private JarShim mShim;

  @AfterEach
  void tearDown() {
    if (mShim != null)
      mShim.close();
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

  private JarShim shim(String cls, String iface, String contractId, String source) throws Exception {
    Path folder = Files.createDirectory(mTemp.resolve("components-" + cls));
    Manifest mf = new Manifest();
    String h = "Tengri-Component-a-";
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    mf.getMainAttributes().putValue("Tengri-Components", "a");
    mf.getMainAttributes().putValue(h + "Interface", iface);
    mf.getMainAttributes().putValue(h + "ContractId", contractId);
    mf.getMainAttributes().putValue(h + "Class", "p." + cls);
    try (OutputStream os = Files.newOutputStream(folder.resolve(cls + ".jar")); JarOutputStream jos = new JarOutputStream(
      os, mf)) {
      for (Map.Entry<String, byte[]> e : compile(cls, source).entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
    mShim = new JarShim();
    mShim.configShim(new ShimConfig(Map.of("folder", folder.toString())));
    return mShim;
  }

  private AnyApi anyApi() throws Exception {
    String api = AnyApi.class.getName();
    String source = "package p; public class Echo implements " + api + " { public Echo(" + ComponentConfig.class.getName()
      + " c) { } public Object echo(Object v) { return \"bad\".equals(v) ? Integer.valueOf(7) : v; } public "
      + "java.util.List<Object> many(java.util.List<Object> v) { return v; } }";
    JarShim shim = shim("Echo", api, "com.diamondq.tengri.test.AnyApi", source);
    return (AnyApi) shim.resolve(shim.start(new ComponentRef("a", "com.diamondq.tengri.test.AnyApi"), new ComponentConfig(Map.of())));
  }

  @Test
  void jh_d35_a_bad_any_argument_raises_the_invalid_call_error() throws Exception {
    AnyApi api = anyApi();
    assertTrue(Proxy.isProxyClass(api.getClass()));
    assertThrows(TengriInvalidCallException.class, () -> api.echo(new Object()));
    assertThrows(TengriInvalidCallException.class, () -> api.echo(Integer.valueOf(1)));
    assertThrows(TengriInvalidCallException.class, () -> api.many(List.of("a", new Object())));
  }

  @Test
  void jh_d35_a_bad_any_result_raises_the_invalid_call_error() throws Exception {
    AnyApi api = anyApi();
    assertThrows(TengriInvalidCallException.class, () -> api.echo("bad"));
  }

  @Test
  void jh_d35_a_good_any_goes_through() throws Exception {
    AnyApi api = anyApi();
    assertEquals(5L, api.echo(5L));
    assertEquals("x", api.echo("x"));
    assertDoesNotThrow(() -> api.many(List.of("a", 2L, List.of(true))));
    assertEquals(List.of("a", 2L), api.many(List.of("a", 2L)));
  }

  @Test
  void jh_d41_a_component_with_no_any_gets_the_stable_proxy_which_checks_nothing() throws Exception {
    String source = "package p; public class Gr implements " + Greeter.class.getName() + " { public Gr("
      + ComponentConfig.class.getName() + " c) { } public String greet() { return \"hi\"; } }";
    JarShim shim = shim("Gr", Greeter.class.getName(), "com.diamondq.tengri.test.Greeter", source);
    Object object = shim.resolve(shim.start(new ComponentRef("a", "com.diamondq.tengri.test.Greeter"), new ComponentConfig(Map.of())));
    assertTrue(Proxy.isProxyClass(object.getClass()));
    assertEquals(Greeter.class.getName(), TengriProxy.unwrap(object).getClass().getInterfaces()[0].getName());
    assertEquals("hi", ((Greeter) object).greet());
  }
}
