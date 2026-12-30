package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * JH-D46: the generated sources of the core API are what the generator writes from the schemas of tengri-schemas. The
 * contracts Common, Shim and ConfigSource are generated into the core API, and Common is imported by the other two, so
 * there is one ConfigEntryKind and one ConfigEntryDescription.
 */
class CoreApiGeneratedTest {

  /** The package of each contract in the core API: the default one, except ConfigSource (JH-D45 point 3). */
  private static final Map<String, String> PACKAGES = Map.of("Common", "com.diamondq.tengri.common", "Shim",
    "com.diamondq.tengri.shim", "ConfigSource", "com.diamondq.tengri.configuration");

  private static Path apiSources() {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null) {
      Path folder = dir.resolve("java").resolve("tengri-java-api").resolve("src").resolve("main").resolve("java");
      if (Files.isDirectory(folder))
        return folder;
      dir = dir.getParent();
    }
    throw new AssertionError("java/tengri-java-api/src/main/java not found");
  }

  @Test
  void jh_d46_the_generated_sources_of_the_core_api_equal_the_generator_output() throws IOException {
    Path root = apiSources();
    int checked = 0;
    for (Map.Entry<String, String> contract : PACKAGES.entrySet())
      for (GeneratedFile file : TengriSchemas.generate(contract.getKey(), contract.getValue())) {
        // A package-info.java is written once and kept by hand (JH-D27 point 3).
        if (file.path().endsWith("/" + JavaGenerator.PACKAGE_INFO))
          continue;
        Path target = root.resolve(file.path());
        assertTrue(Files.isRegularFile(target), "the core API lacks the generated file " + file.path());
        assertEquals(file.content(), Files.readString(target, StandardCharsets.UTF_8),
          "the core API file differs from the generator output: " + file.path());
        checked++;
      }
    assertTrue(checked > 20, "too few files checked: " + checked);
  }

  @Test
  void jh_d46_there_is_one_config_entry_kind_and_one_config_entry_description() throws IOException {
    Path root = apiSources();
    List<String> names;
    try (var files = Files.walk(root)) {
      names = files.filter(Files::isRegularFile).map(p -> root.relativize(p).toString().replace('\\', '/'))
        .filter(p -> p.endsWith("/ConfigEntryKind.java") || p.endsWith("/ConfigEntryDescription.java")).sorted()
        .toList();
    }
    assertEquals(List.of("com/diamondq/tengri/common/ConfigEntryDescription.java",
      "com/diamondq/tengri/common/ConfigEntryKind.java"), names);
  }
}
