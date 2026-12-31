package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.test.ComponentJars;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JH-D56: a test that uses two shims through one Tengri object, a component JAR built at test time and an embedded
 * component.
 */
class CrossShimTest {

  private static final String SOURCE = "package p; import com.diamondq.tengri.shim.ComponentConfig;"
    + " public class JarGreeter implements com.diamondq.tengri.integration.Greeter {"
    + " public JarGreeter(ComponentConfig c) { } public String greet() { return \"from the jar\"; } }";

  @Test
  void jh_d56_a_component_jar_and_an_embedded_component_through_one_tengri_object(@TempDir Path folder)
    throws IOException {
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Tengri-Components", "jar-greeter");
    headers.put("Tengri-Component-jar-greeter-Interface", Greeter.class.getName());
    headers.put("Tengri-Component-jar-greeter-ContractId", "com.diamondq.tengri.test.Greeter");
    headers.put("Tengri-Component-jar-greeter-Class", "p.JarGreeter");
    headers.put("Tengri-Component-jar-greeter-Capabilities", "origin=jar");
    ComponentJars.build(folder.resolve("jar-greeter.jar"), Map.of("p.JarGreeter", SOURCE), headers, Greeter.class);

    EmbeddedComponent embedded = EmbeddedComponent.of("embedded-greeter", Greeter.class,
      Map.of("origin", new com.diamondq.tengri.shim.CapabilityValue(null, null, "embedded", null)), null, false, true,
      (ComponentConfig config) -> (Greeter) () -> "from the host");

    Tengri tengri = Tengri.builder()
      .jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())))
      .embeddedComponent(embedded)
      .build();
    try {
      var finder = tengri.finder(Greeter.class);
      Optional<InstanceEntry<Greeter>> jar = finder.acquire("(origin=jar)", StartPolicy.IF_NONE);
      Optional<InstanceEntry<Greeter>> host = finder.acquire("(origin=embedded)", StartPolicy.IF_NONE);
      assertEquals("from the jar", jar.orElseThrow().instance().greet());
      assertEquals("from the host", host.orElseThrow().instance().greet());
      assertEquals(List.of("from the host", "from the jar"), finder.find("").stream()
        .map(e -> e.instance().greet())
        .sorted()
        .collect(Collectors.toList()));
    }
    finally {
      tengri.close();
    }
  }
}
