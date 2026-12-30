package com.diamondq.tengri.schema.generator.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.cli.Main;
import com.diamondq.tengri.schema.generator.model.ImportDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D29, ES-D31 and JH-D45: the reader takes <code>imports:</code>, and the loader finds the imported contracts on
 * a search path of folders and zips.
 */
class ImportsTest {

  private static final String COMMON = """
    namespace: com.acme
    contract: Common
    types:
      Color: {enum: [red, green]}
      Point: {record: {x: int, y: int}}
    errors:
      Gone: {checked: true, message: gone}
    """;

  private static final String STORE = """
    namespace: com.acme
    contract: Store
    imports:
      com.acme.common.Common: [Color, Point]
    methods:
      get: {returns: Point}
    """;

  private static void write(Path folder, String id, String yaml) throws IOException {
    Path file = folder.resolve(id.replace('.', '/') + ".yaml");
    Files.createDirectories(file.getParent());
    Files.writeString(file, yaml, StandardCharsets.UTF_8);
  }

  private static Path zip(Path file, Map<String, String> entries) throws IOException {
    try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
      for (Map.Entry<String, String> entry : entries.entrySet()) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    }
    return file;
  }

  private static ImportLoader.Loaded load(String yaml, Path... entries) throws IOException {
    return ImportLoader.load(List.of(SchemaReader.read(yaml)), SearchPath.of(List.of(entries)));
  }

  private static String message(String yaml, Path... entries) {
    SchemaException e = assertThrows(SchemaException.class, () -> load(yaml, entries));
    return e.getMessage();
  }

  @Test
  void es_d29_the_reader_takes_a_list_of_names_an_alias_and_a_key_alone() {
    Schema schema = SchemaReader.read("""
      namespace: com.acme
      contract: Store
      imports:
        com.acme.common.Common: [Color, Point]
        com.acme.other.Other: {as: Oth, names: [A]}
        com.acme.third.Third:
        com.acme.fourth.Fourth: {as: F}
      """);
    List<ImportDecl> imports = schema.imports();
    assertEquals(4, imports.size());
    assertEquals(List.of("Color", "Point"), imports.get(0).names());
    assertNull(imports.get(0).alias());
    assertEquals("Common", imports.get(0).qualifier());
    assertEquals("Oth", imports.get(1).alias());
    assertEquals("Oth", imports.get(1).qualifier());
    assertEquals(List.of("A"), imports.get(1).names());
    assertTrue(imports.get(2).names().isEmpty());
    assertTrue(imports.get(3).names().isEmpty());
    assertEquals("F", imports.get(3).alias());
  }

  @Test
  void es_d29_a_repeated_key_is_refused() {
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read("""
      namespace: com.acme
      contract: Store
      imports:
        com.acme.common.Common: [Color]
        com.acme.common.Common: [Point]
      """));
    assertTrue(e.getMessage().contains("duplicate key 'com.acme.common.Common'"), e.getMessage());
  }

  @Test
  void es_d29_a_bad_import_is_refused() {
    for (String bad : List.of("Common: [A]", "com.acme.common.Common: 5", "com.acme.common.Common: {x: 1}",
      "com.acme.common.Common: [A, A]", "com.acme.common.Common: {as: [x]}")) {
      assertThrows(SchemaException.class,
        () -> SchemaReader.read("namespace: com.acme\ncontract: Store\nimports:\n  " + bad + "\n"), bad);
    }
  }

  @Test
  void jh_d45_a_contract_on_a_folder_of_the_path_is_found(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.common.Common", COMMON);
    ImportLoader.Loaded loaded = load(STORE, dir);
    assertEquals(1, loaded.roots().size());
    assertEquals(List.of("com.acme.common.Common"), List.copyOf(loaded.imported().keySet()));
    assertEquals("Color", loaded.imported().get("com.acme.common.Common").types().get(0).name());
  }

  @Test
  void jh_d45_a_schema_that_imports_common_from_a_zip_on_the_path_loads_its_types(@TempDir Path dir)
    throws IOException {
    Path zip = zip(dir.resolve("lib.zip"), Map.of("com/acme/common/Common.yaml", COMMON));
    ImportLoader.Loaded loaded = load(STORE, zip);
    Schema common = loaded.imported().get("com.acme.common.Common");
    assertEquals(2, common.types().size());
    assertEquals("Gone", common.errors().get(0).name());
    // An imported contract is not one of the contracts to generate (JH-D45 point 1).
    assertTrue(loaded.roots().stream().noneMatch(s -> s.name().equals("Common")));
  }

  @Test
  void jh_d45_the_path_is_ordered_and_a_later_entry_may_hold_the_rest(@TempDir Path dir) throws IOException {
    Path a = Files.createDirectories(dir.resolve("a"));
    Path zip = zip(dir.resolve("b.zip"), Map.of("com/acme/common/Common.yaml", COMMON));
    assertEquals(1, load(STORE, a, zip).imported().size());
  }

  @Test
  void es_d31_a_missing_contract_is_an_error_that_names_the_contract_and_the_names(@TempDir Path dir) throws IOException {
    String message = message(STORE, dir);
    assertTrue(message.contains("com.acme.common.Common"), message);
    assertTrue(message.contains("Color"), message);
    assertTrue(message.contains("not on the search path"), message);
  }

  @Test
  void es_d31_a_missing_name_is_an_error_that_names_the_contract_and_the_name(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.common.Common", COMMON);
    String message = message(STORE.replace("[Color, Point]", "[Color, Nope]"), dir);
    assertTrue(message.contains("com.acme.common.Common"), message);
    assertTrue(message.contains("'Nope'"), message);
  }

  @Test
  void es_d31_an_imported_file_whose_path_does_not_agree_with_its_id_is_refused(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.common.Common", COMMON.replace("contract: Common", "contract: Other"));
    String message = message(STORE, dir);
    assertTrue(message.contains("does not agree"), message);
  }

  @Test
  void jh_d45_the_same_file_on_two_entries_is_fine(@TempDir Path dir) throws IOException {
    Path a = Files.createDirectories(dir.resolve("a"));
    write(a, "com.acme.common.Common", COMMON);
    Path zip = zip(dir.resolve("b.zip"), Map.of("com/acme/common/Common.yaml", COMMON));
    assertEquals(1, load(STORE, a, zip).imported().size());
  }

  @Test
  void jh_d45_different_files_for_one_id_on_two_entries_are_an_error(@TempDir Path dir) throws IOException {
    Path a = Files.createDirectories(dir.resolve("a"));
    write(a, "com.acme.common.Common", COMMON);
    Path zip = zip(dir.resolve("b.zip"),
      Map.of("com/acme/common/Common.yaml", COMMON.replace("[red, green]", "[red, blue]")));
    String message = message(STORE, a, zip);
    assertTrue(message.contains("twice"), message);
    assertTrue(message.contains("differ"), message);
  }

  @Test
  void jh_d45_a_zip_entry_with_dot_dot_or_an_absolute_path_is_refused(@TempDir Path dir) throws IOException {
    for (String name : List.of("../x/Common.yaml", "com/../../Common.yaml", "/com/acme/common/Common.yaml",
      "C:/com/Common.yaml")) {
      Map<String, String> entries = new LinkedHashMap<>();
      entries.put("com/acme/common/Common.yaml", COMMON);
      entries.put(name, "x: 1");
      Path zip = zip(dir.resolve("bad.zip"), entries);
      String message = message(STORE, zip);
      assertTrue(message.contains("refused"), name + ": " + message);
    }
  }

  @Test
  void jh_d45_an_entry_that_is_neither_a_folder_nor_a_zip_is_refused(@TempDir Path dir) throws IOException {
    Path file = Files.writeString(dir.resolve("x.txt"), "x");
    assertTrue(message(STORE, file).contains("not a folder and not a '.zip'"));
    assertTrue(message(STORE, dir.resolve("missing")).contains("not a folder"));
  }

  @Test
  void es_d31_a_cycle_through_a_record_is_an_error(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.b.B", """
      namespace: com.acme
      contract: B
      imports:
        com.acme.a.A: [Pa]
      types:
        Pb: {record: {a: Pa}}
      """);
    String a = """
      namespace: com.acme
      contract: A
      imports:
        com.acme.b.B: [Pb]
      types:
        Pa: {record: {b: Pb}}
      """;
    String message = message(a, dir);
    assertTrue(message.contains("com.acme.a.A -> com.acme.b.B -> com.acme.a.A"), message);
    assertTrue(message.contains("cycle"), message);
  }

  @Test
  void es_d31_a_cycle_through_instance_results_is_allowed(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.b.B", """
      namespace: com.acme
      contract: B
      imports:
        com.acme.a.A:
      methods:
        back: {returns: "instance(A)"}
      """);
    String a = """
      namespace: com.acme
      contract: A
      imports:
        com.acme.b.B:
      methods:
        next: {returns: "instance(B)"}
      """;
    ImportLoader.Loaded loaded = load(a, dir);
    // B imports A, which is a contract to generate, so A is not loaded a second time.
    assertEquals(List.of("com.acme.b.B"), List.copyOf(loaded.imported().keySet()));
  }

  @Test
  void es_d31_a_qualified_name_is_a_use_by_value_for_the_cycle(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.b.B", """
      namespace: com.acme
      contract: B
      imports:
        com.acme.a.A:
      types:
        Pb: {record: {a: "A.Pa"}}
      """);
    String a = """
      namespace: com.acme
      contract: A
      imports:
        com.acme.b.B: [Pb]
      types:
        Pa: {record: {x: int}}
      """;
    assertTrue(message(a, dir).contains("cycle"));
  }

  @Test
  void es_d31_a_contract_with_only_types_and_errors_is_allowed() {
    Schema schema = SchemaReader.read(COMMON);
    assertTrue(schema.methods().isEmpty());
    assertTrue(schema.capabilities().isEmpty());
    assertEquals(2, schema.types().size());
  }

  @Test
  void es_d31_imports_are_not_transitive_and_one_declaration_loads_once(@TempDir Path dir) throws IOException {
    write(dir, "com.acme.common.Common", COMMON);
    write(dir, "com.acme.mid.Mid", """
      namespace: com.acme
      contract: Mid
      imports:
        com.acme.common.Common: [Color]
      types:
        Shade: {record: {c: Color}}
      """);
    String top = """
      namespace: com.acme
      contract: Top
      imports:
        com.acme.mid.Mid: [Shade]
        com.acme.common.Common: [Point]
      """;
    ImportLoader.Loaded loaded = load(top, dir);
    assertEquals(List.of("com.acme.mid.Mid", "com.acme.common.Common"), List.copyOf(loaded.imported().keySet()));
  }

  @Test
  void jh_d45_the_command_line_takes_a_repeatable_import_path(@TempDir Path dir) throws IOException {
    Path lib = Files.createDirectories(dir.resolve("lib"));
    Path zip = zip(dir.resolve("lib.zip"), Map.of("com/acme/common/Common.yaml", COMMON));
    write(dir, "com.acme.store.Store", STORE.replace("imports:\n  com.acme.common.Common: [Color, Point]\n", "")
      .replace("methods:\n  get: {returns: Point}\n", ""));
    write(dir, "com.acme.top.Top", """
      namespace: com.acme
      contract: Top
      imports:
        com.acme.common.Common:
      """);
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code = Main.run(new String[] {"--import-path=" + lib, "--import-path=" + zip,
      dir.resolve("com/acme/top/Top.yaml").toString(), dir.resolve("out").toString(), "com.acme.top"},
      new PrintStream(new ByteArrayOutputStream()), new PrintStream(err, true, StandardCharsets.UTF_8));
    assertEquals(0, code, err.toString(StandardCharsets.UTF_8));
    // Without the zip the import cannot be found.
    ByteArrayOutputStream err2 = new ByteArrayOutputStream();
    int failed = Main.run(new String[] {"--import-path=" + lib, dir.resolve("com/acme/top/Top.yaml").toString(),
      dir.resolve("out2").toString(), "com.acme.top"}, new PrintStream(new ByteArrayOutputStream()),
      new PrintStream(err2, true, StandardCharsets.UTF_8));
    assertEquals(1, failed);
    assertTrue(err2.toString(StandardCharsets.UTF_8).contains("com.acme.common.Common"));
  }
}
