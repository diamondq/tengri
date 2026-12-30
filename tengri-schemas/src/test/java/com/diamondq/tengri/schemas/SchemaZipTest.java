package com.diamondq.tengri.schemas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

/**
 * EO-D22: the schema is released as a zip artifact under the lockstep version, which is the one of {@code revision}.
 */
class SchemaZipTest {

  private static final Path SCHEMAS = Path.of("src", "main", "resources", "schemas");

  @Test
  void eo_d22_the_version_of_the_module_is_the_revision() {
    String version = System.getProperty("tengri.project.version");
    String revision = System.getProperty("tengri.revision");
    assertTrue(revision != null && !revision.isEmpty() && !revision.startsWith("$"), "revision is not set: " + revision);
    assertEquals(revision, version);
  }

  @Test
  void jh_d23_the_root_pom_declares_the_nexus_repositories() throws IOException {
    String pom = Files.readString(Path.of("..", "pom.xml"));
    assertTrue(pom.contains("<id>dq-release</id>"), "no server id dq-release");
    assertTrue(pom.contains("https://nexus.diamondq.com/repository/maven-public-releases/"), "no release repository");
    assertTrue(pom.contains("https://nexus.diamondq.com/repository/maven-public-snapshots/"), "no snapshot repository");
    assertTrue(pom.contains("<revision>1.0.0-SNAPSHOT</revision>"), "revision is not set once in the root POM");
  }

  @Test
  void eo_d22_the_zip_holds_every_schema_file() throws IOException {
    String version = System.getProperty("tengri.project.version");
    Path zip = Path.of("target", "tengri-schemas-" + version + "-schemas.zip");
    assertTrue(Files.isRegularFile(zip), "missing " + zip);
    TreeSet<String> expected = new TreeSet<>();
    try (Stream<Path> files = Files.walk(SCHEMAS)) {
      files.filter(Files::isRegularFile).forEach(p -> expected.add(SCHEMAS.relativize(p).toString().replace('\\', '/')));
    }
    assertTrue(!expected.isEmpty(), "no schema files");
    TreeSet<String> actual = new TreeSet<>();
    try (ZipFile z = new ZipFile(zip.toFile())) {
      z.stream().filter(e -> !e.isDirectory()).map(ZipEntry::getName).forEach(actual::add);
    }
    assertEquals(List.copyOf(expected), List.copyOf(actual));
  }

  @Test
  void jh_d46_the_zip_has_the_folders_of_the_contract_ids() throws IOException {
    String version = System.getProperty("tengri.project.version");
    Path zip = Path.of("target", "tengri-schemas-" + version + "-schemas.zip");
    TreeSet<String> actual = new TreeSet<>();
    try (ZipFile z = new ZipFile(zip.toFile())) {
      z.stream().filter(e -> !e.isDirectory()).map(ZipEntry::getName).forEach(actual::add);
    }
    assertEquals(List.of("com/diamondq/tengri/common/Common.yaml", "com/diamondq/tengri/configsource/ConfigSource.yaml",
      "com/diamondq/tengri/service/Service.yaml", "com/diamondq/tengri/shim/Shim.yaml"), List.copyOf(actual));
  }
}
