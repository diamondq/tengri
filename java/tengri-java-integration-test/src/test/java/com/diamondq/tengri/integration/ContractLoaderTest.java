package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.test.ComponentJars;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** JH-D55: a shared contract is on the host class path, a mismatch is a TengriException, and the context loader stays. */
class ContractLoaderTest {

  private static final String SHARED_SOURCE = "package p; import com.diamondq.tengri.shim.ComponentConfig;"
    + " public class JarGreeter implements com.diamondq.tengri.integration.Greeter {"
    + " public JarGreeter(ComponentConfig c) { com.diamondq.tengri.integration.Probe.see(); }"
    + " public String greet() { return \"from the jar\"; } }";

  /** The jar defines a contract of its own, with the id of the Greeter, in its own loader, as a second contract of a class (as the Interface header of a component it is a fault, JT-D10). */
  private static final String OWN_CONTRACT = "package p; @com.diamondq.tengri.Contract(\"com.diamondq.tengri.test.Greeter\")"
    + " public interface OwnGreeter { String greet(); }";

  private static final String OWN_SOURCE = "package p; import com.diamondq.tengri.shim.ComponentConfig;"
    + " public class OwnJarGreeter implements OwnGreeter, com.diamondq.tengri.integration.Greeter {"
    + " public OwnJarGreeter(ComponentConfig c) { } public String greet() { return \"own\"; } }";

  private static Map<String, String> headers(String id, String iface, String cls) {
    Map<String, String> h = new LinkedHashMap<>();
    h.put("Tengri-Components", id);
    h.put("Tengri-Component-" + id + "-Interface", iface);
    h.put("Tengri-Component-" + id + "-ContractId", "com.diamondq.tengri.test.Greeter");
    h.put("Tengri-Component-" + id + "-Class", cls);
    h.put("Tengri-Component-" + id + "-Capabilities", "origin=jar");
    return h;
  }

  private static EmbeddedComponent embedded() {
    return EmbeddedComponent.of("embedded-greeter", Greeter.class,
      Map.of("origin", new CapabilityValue(null, null, "embedded", null)), null, false, true, (ComponentConfig config) -> {
        Probe.see();
        return new Greeter() {

          @Override
          public String greet() {
            return "from the host";
          }
        };
      });
  }

  @Test
  void jh_d55_a_contract_on_the_class_path_is_one_class_for_every_shim(@TempDir Path folder) throws IOException {
    ComponentJars.build(folder.resolve("jar-greeter.jar"), Map.of("p.JarGreeter", SHARED_SOURCE),
      headers("jar-greeter", Greeter.class.getName(), "p.JarGreeter"), Greeter.class);
    Tengri tengri = Tengri.builder()
      .jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())))
      .embeddedComponent(embedded())
      .build();
    try {
      var finder = tengri.finder(Greeter.class);
      Greeter jar = finder.acquire("(origin=jar)", StartPolicy.IF_NONE).orElseThrow().instance();
      Greeter host = finder.acquire("(origin=embedded)", StartPolicy.IF_NONE).orElseThrow().instance();
      assertInstanceOf(Greeter.class, jar);
      assertInstanceOf(Greeter.class, host);
      assertEquals(2, finder.find("").size());
    }
    finally {
      tengri.close();
    }
  }

  @Test
  void jh_d55_a_contract_class_of_another_loader_raises_a_tengri_exception_that_names_the_loaders(@TempDir Path folder)
    throws IOException {
    Map<String, String> sources = new LinkedHashMap<>();
    sources.put("p.OwnGreeter", OWN_CONTRACT);
    sources.put("p.OwnJarGreeter", OWN_SOURCE);
    // the header names the contract of the host (so the shim lists a working component), and the class also implements
    // a contract of its own with the same id, which the proxy of the shim picks first (the mismatch that JH-D55 point 3 names)
    ComponentJars.build(folder.resolve("own-greeter.jar"), sources, headers("own-greeter", Greeter.class.getName(),
      "p.OwnJarGreeter"), Greeter.class);
    Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString()))).build();
    try {
      var finder = tengri.finder(Greeter.class);
      TengriException started = assertThrows(TengriException.class, () -> finder.acquire("(origin=jar)",
        StartPolicy.IF_NONE));
      assertFalse(started.getCause() instanceof ClassCastException);
      assertTrue(started.getMessage().contains(Greeter.class.getName()), started.getMessage());
      assertTrue(started.getMessage().contains("com.diamondq.tengri.test.Greeter"), started.getMessage());
      assertTrue(started.getMessage().contains("loader"), started.getMessage());
      // the instance is running now, so running() meets the same mismatch
      TengriException listed = assertThrows(TengriException.class, () -> finder.find(""));
      assertTrue(listed.getMessage().contains(Greeter.class.getName()), listed.getMessage());
      assertTrue(listed.getMessage().contains("loader"), listed.getMessage());
    }
    finally {
      tengri.close();
    }
  }

  @Test
  void jh_d55_a_call_leaves_the_context_class_loader_as_it_was(@TempDir Path folder) throws IOException {
    ComponentJars.build(folder.resolve("jar-greeter.jar"), Map.of("p.JarGreeter", SHARED_SOURCE),
      headers("jar-greeter", Greeter.class.getName(), "p.JarGreeter"), Greeter.class);
    Tengri tengri = Tengri.builder()
      .jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())))
      .embeddedComponent(embedded())
      .build();
    Thread thread = Thread.currentThread();
    ClassLoader original = thread.getContextClassLoader();
    ClassLoader mine = new URLClassLoader(new URL[0], original);
    Probe.reset();
    try {
      thread.setContextClassLoader(mine);
      var finder = tengri.finder(Greeter.class);
      InstanceEntry<Greeter> jar = finder.acquire("(origin=jar)", StartPolicy.IF_NONE).orElseThrow();
      InstanceEntry<Greeter> host = finder.acquire("(origin=embedded)", StartPolicy.IF_NONE).orElseThrow();
      jar.instance().greet();
      host.instance().greet();
      finder.find("");
      finder.stop(jar);
      assertSame(mine, thread.getContextClassLoader());
      assertEquals(2, Probe.SEEN.size());
      for (ClassLoader seen : Probe.SEEN) {
        // the component code runs with the loader of the caller: no call switched it to a loader of the shim
        assertSame(mine, seen);
      }
      assertNotEquals(original, thread.getContextClassLoader());
    }
    finally {
      thread.setContextClassLoader(original);
      tengri.close();
    }
  }
}
