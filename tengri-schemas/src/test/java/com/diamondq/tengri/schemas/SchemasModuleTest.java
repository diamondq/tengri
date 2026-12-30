package com.diamondq.tengri.schemas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * JH-D15, JH-D46, EO-D16: the module holds the contracts of tengri as YAML files on the class path, in the folders of
 * their ids, and holds no code.
 */
class SchemasModuleTest {

  /** The path of a contract of tengri on the class path: its id as folders (JH-D46 point 1, ES-D30 point 4). */
  private static String path(String name) {
    return "/schemas/com/diamondq/tengri/" + name.toLowerCase(Locale.ROOT) + "/" + name + ".yaml";
  }

  private static String text(String name) throws IOException {
    try (InputStream in = SchemasModuleTest.class.getResourceAsStream(path(name))) {
      assertNotNull(in, "missing " + path(name));
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void jh_d46_the_schemas_share_one_namespace_and_the_common_types() throws IOException {
    for (String name : List.of("Shim", "ConfigSource", "Service", "Common"))
      assertTrue(text(name).contains("\nnamespace: com.diamondq.tengri\n"), name + " is not in the namespace");
    String common = text("Common");
    assertTrue(common.contains("\n  ConfigEntryKind:\n") && common.contains("\n  ConfigEntryDescription:\n"));
    assertTrue(!common.contains("\nmethods:"), "Common has types only (ES-D31 point 3)");
    for (String name : List.of("Shim", "ConfigSource")) {
      String text = text(name);
      assertTrue(text.contains("\nimports:\n  com.diamondq.tengri.common.Common: [ConfigEntryDescription]\n"),
        name + " does not import Common");
      assertTrue(!text.contains("\n  ConfigEntryKind:\n") && !text.contains("\n  ConfigEntryDescription:\n"),
        name + " declares a type of Common");
    }
  }

  @Test
  void jh_d15_the_schemas_are_on_the_class_path() throws IOException {
    for (String name : List.of("Shim", "ConfigSource", "Service", "Common"))
      assertTrue(text(name).contains("contract: " + name), name + ".yaml does not declare the contract " + name);
    assertNull(SchemasModuleTest.class.getResource(path("ComponentFinder")),
      "the ComponentFinder is a host API and not a schema (EO-D16)");
  }

  @Test
  void jh_d15_the_module_holds_only_the_schema_files_and_no_code() throws IOException {
    Path main = Path.of("src", "main");
    try (Stream<Path> files = Files.walk(main)) {
      List<String> names = files.filter(Files::isRegularFile)
        .map(p -> main.relativize(p).toString().replace('\\', '/')).sorted().toList();
      assertEquals(List.of("resources/schemas/com/diamondq/tengri/common/Common.yaml",
        "resources/schemas/com/diamondq/tengri/configsource/ConfigSource.yaml",
        "resources/schemas/com/diamondq/tengri/service/Service.yaml",
        "resources/schemas/com/diamondq/tengri/shim/Shim.yaml"), names);
    }
  }
}
