package com.diamondq.tengri.interfaces;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * JH-D15, EO-D16: the module holds the plugin shim interface of tengri as a YAML file on the class path, and holds no
 * code.
 */
class InterfacesModuleTest {

  @Test
  void jh_d15_the_two_schemas_are_on_the_class_path() throws IOException {
    for (String name : List.of("PluginShim", "Configuration", "Service"))
      try (InputStream in = InterfacesModuleTest.class.getResourceAsStream("/schemas/" + name + ".yaml")) {
        assertNotNull(in, "missing /schemas/" + name + ".yaml");
        String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(text.contains("interface: " + name), name + ".yaml does not declare the interface " + name);
      }
    assertNull(InterfacesModuleTest.class.getResource("/schemas/TengriProvider.yaml"),
      "the TengriProvider is a host API and not a schema (EO-D16)");
  }

  @Test
  void jh_d15_the_module_holds_only_the_one_file_and_no_code() throws IOException {
    Path main = Path.of("src", "main");
    try (Stream<Path> files = Files.walk(main)) {
      List<String> names = files.filter(Files::isRegularFile)
        .map(p -> main.relativize(p).toString().replace('\\', '/')).sorted().toList();
      assertEquals(List.of("resources/schemas/Configuration.yaml", "resources/schemas/PluginShim.yaml",
        "resources/schemas/Service.yaml"), names);
    }
  }
}
