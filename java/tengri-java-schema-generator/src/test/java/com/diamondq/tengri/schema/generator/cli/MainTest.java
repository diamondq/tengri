package com.diamondq.tengri.schema.generator.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JH-D11: the command line writes the generated source under the root, in the folders of the package, and refuses a
 * bad call or a bad schema.
 */
class MainTest {

  private static final String SCHEMA = """
    namespace: com.acme
    contract: Store
    types:
      Color: {enum: [red, green]}
      Point:
        record:
          x: int
          y: int
    """;

  private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();

  private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

  private int run(String... args) {
    return Main.run(args, new PrintStream(outBytes, true, StandardCharsets.UTF_8),
      new PrintStream(errBytes, true, StandardCharsets.UTF_8));
  }

  private String err() {
    return errBytes.toString(StandardCharsets.UTF_8);
  }

  @Test
  void jh_d11_generates_under_root_in_package_folders(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/store/Store.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, SCHEMA);
    Path root = dir.resolve("out/src");
    int code = run(schema.toString(), root.toString(), "com.acme.store");
    assertEquals(0, code, err());
    Path color = root.resolve("com/acme/store/Color.java");
    Path point = root.resolve("com/acme/store/Point.java");
    assertTrue(Files.isRegularFile(color));
    assertTrue(Files.isRegularFile(point));
    String text = Files.readString(point);
    assertTrue(text.startsWith("package com.acme.store;"));
    assertTrue(text.contains("record Point"));
    assertTrue(outBytes.toString(StandardCharsets.UTF_8).contains("Point.java"));
  }

  @Test
  void jh_d11_missing_argument_is_refused_with_usage(@TempDir Path dir) {
    int code = run(dir.resolve("store.yaml").toString(), dir.toString());
    assertEquals(Main.EXIT_USAGE, code);
    assertTrue(err().contains("Usage:"));
  }

  @Test
  void jh_d11_no_arguments_is_refused_with_usage() {
    assertEquals(Main.EXIT_USAGE, run());
    assertTrue(err().contains("Usage:"));
  }

  @Test
  void jh_d11_unknown_file_is_refused_with_usage(@TempDir Path dir) {
    Path missing = dir.resolve("none.yaml");
    int code = run(missing.toString(), dir.resolve("out").toString(), "com.acme");
    assertEquals(Main.EXIT_USAGE, code);
    assertTrue(err().contains("none.yaml"));
    assertTrue(err().contains("Usage:"));
    assertFalse(Files.exists(dir.resolve("out")));
  }

  @Test
  void jh_d11_bad_package_is_refused(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/store/Store.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, SCHEMA);
    int code = run(schema.toString(), dir.resolve("out").toString(), "not a package");
    assertEquals(Main.EXIT_USAGE, code);
    assertTrue(err().contains("not a package"));
    assertFalse(Files.exists(dir.resolve("out")));
  }

  @Test
  void jh_d11_refused_schema_gives_nonzero_exit_and_position(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/store/Store.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, "namespace: com.acme\ncontract: Store\ntypes:\n  Point:\n    record:\n      x: Missing\n");
    int code = run(schema.toString(), dir.resolve("out").toString(), "com.acme");
    assertEquals(Main.EXIT_FAILED, code);
    assertTrue(err().contains("Store.yaml"), err());
    assertTrue(err().contains("line 6"), err());
    assertTrue(err().contains("Missing"), err());
    assertFalse(Files.exists(dir.resolve("out")));
  }

  @Test
  void jh_d11_schema_that_is_not_yaml_gives_nonzero_exit(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("bad.yaml");
    Files.writeString(schema, "namespace: com.acme\ncontract: [unclosed\n");
    int code = run(schema.toString(), dir.resolve("out").toString(), "com.acme");
    assertEquals(Main.EXIT_FAILED, code);
    assertTrue(err().contains("line"), err());
  }
}
