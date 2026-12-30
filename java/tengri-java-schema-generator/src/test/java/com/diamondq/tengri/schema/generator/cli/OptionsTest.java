package com.diamondq.tengri.schema.generator.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** JH-D26: the options of the generator and the flags of the command line. */
class OptionsTest {

  private static final String SCHEMA = """
    namespace: com.acme
    contract: Store
    types:
      Point:
        record:
          x: int
          y: int?
    """;

  private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

  private int run(String... args) {
    return Main.run(args, new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
      new PrintStream(errBytes, true, StandardCharsets.UTF_8));
  }

  private String err() {
    return errBytes.toString(StandardCharsets.UTF_8);
  }

  @Test
  void jh_d26_defaults_are_null_and_auto() {
    assertEquals(OptionalStyle.NULL, GeneratorOptions.DEFAULTS.optionalStyle());
    assertEquals(PackageInfo.AUTO, GeneratorOptions.DEFAULTS.packageInfo());
  }

  @Test
  void jh_d26_values_parse() {
    assertEquals(OptionalStyle.NULL, OptionalStyle.parse("null"));
    assertEquals(OptionalStyle.OPTIONAL, OptionalStyle.parse("optional"));
    assertEquals(PackageInfo.AUTO, PackageInfo.parse("auto"));
    assertEquals(PackageInfo.NEVER, PackageInfo.parse("never"));
    assertThrows(IllegalArgumentException.class, () -> OptionalStyle.parse("Optional"));
    assertThrows(IllegalArgumentException.class, () -> PackageInfo.parse("always"));
  }

  @Test
  void jh_d26_no_option_gives_the_same_files() {
    var schema = SchemaReader.read(SCHEMA);
    List<GeneratedFile> before = JavaGenerator.generate(schema, "com.acme.store");
    assertEquals(before, JavaGenerator.generate(schema, "com.acme.store", GeneratorOptions.DEFAULTS));
  }

  @Test
  void jh_d26_flags_are_accepted_before_the_positional_arguments(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/store/Store.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, SCHEMA);
    Path plain = dir.resolve("plain");
    Path flagged = dir.resolve("flagged");
    assertEquals(0, run(schema.toString(), plain.toString(), "com.acme.store"), err());
    assertEquals(0, run("--optional=optional", "--package-info=never", schema.toString(), flagged.toString(),
      "com.acme.store"), err());
    // JH-D26 (JH-I34): the optional style changes the type of the optional component.
    assertTrue(Files.readString(flagged.resolve("com/acme/store/Point.java")).contains(
      "java.util.Optional<java.lang.Long> y"));
    assertEquals(0, run("--optional=null", "--package-info=auto", schema.toString(), flagged.toString(),
      "com.acme.store"), err());
    assertEquals(Files.readString(plain.resolve("com/acme/store/Point.java")),
      Files.readString(flagged.resolve("com/acme/store/Point.java")));
  }

  @Test
  void jh_d26_wrong_value_is_refused(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/store/Store.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, SCHEMA);
    assertEquals(Main.EXIT_USAGE, run("--optional=maybe", schema.toString(), dir.toString(), "com.acme"));
    assertTrue(err().contains("'maybe' is not allowed for --optional"), err());
    assertTrue(err().contains("Usage:"));
    assertEquals(Main.EXIT_USAGE, run("--package-info=always", schema.toString(), dir.toString(), "com.acme"));
    assertTrue(err().contains("'always' is not allowed for --package-info"), err());
  }

  @Test
  void jh_d26_unknown_flag_is_refused(@TempDir Path dir) {
    assertEquals(Main.EXIT_USAGE, run("--bogus", "a", "b", "com.acme"));
    assertTrue(err().contains("Unknown option '--bogus'"), err());
  }
}
