package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D2 and JH-D12: the value types are read and generated as Java types, and a union or a generic is refused.
 */
class JavaGeneratorTest {

  private static final Position POS = new Position(3, 5);

  private static final String ALL_TYPES = """
    namespace: com.acme
    contract: Store
    types:
      Color: {enum: [red, green]}
      Point:
        record:
          x: int
          y: float
      Everything:
        record:
          flag: bool
          count: int
          ratio: float
          label: text
          data: bytes
          tags: "[text]"
          scores: "{text: int}"
          nick: "text?"
          counts: "int?"
          colors: "[{text: Color?}]"
          origin: Point
          maybePoint: "Point?"
          nested: "[[bool]]"
    """;

  private static String parse(String type) {
    return TypeParser.parse(type, POS).toString();
  }

  @Test
  void es_d2_primitives_text_and_bytes_are_read() {
    assertEquals(new TypeExpr.Primitive(TypeExpr.Kind.BOOL), TypeParser.parse("bool", POS));
    assertEquals(new TypeExpr.Primitive(TypeExpr.Kind.INT), TypeParser.parse("int", POS));
    assertEquals(new TypeExpr.Primitive(TypeExpr.Kind.FLOAT), TypeParser.parse("float", POS));
    assertEquals(new TypeExpr.Primitive(TypeExpr.Kind.TEXT), TypeParser.parse("text", POS));
    assertEquals(new TypeExpr.Primitive(TypeExpr.Kind.BYTES), TypeParser.parse("bytes", POS));
  }

  @Test
  void es_d2_lists_maps_optionals_and_references_nest() {
    TypeExpr color = new TypeExpr.Reference("Color");
    TypeExpr expected = new TypeExpr.ListOf(new TypeExpr.MapOf(new TypeExpr.Optional(color)));
    assertEquals(expected, TypeParser.parse("[{text: Color?}]", POS));
    assertEquals(expected, TypeParser.parse(" [ { text : Color ? } ] ", POS));
  }

  @Test
  void jh_d12_union_is_refused_with_type_and_position() {
    SchemaException e = assertThrows(SchemaException.class, () -> parse("int | text"));
    assertTrue(e.getMessage().startsWith("line 3, column 5: "), e.getMessage());
    assertTrue(e.getMessage().contains("'int | text'"), e.getMessage());
    assertTrue(e.getMessage().contains("union"), e.getMessage());
    assertTrue(e.getMessage().contains("character 5"), e.getMessage());
    assertThrows(SchemaException.class, () -> parse("[A | B]"));
  }

  @Test
  void jh_d12_generic_is_refused_with_type_and_position() {
    SchemaException e = assertThrows(SchemaException.class, () -> parse("Box<int>"));
    assertTrue(e.getMessage().startsWith("line 3, column 5: "), e.getMessage());
    assertTrue(e.getMessage().contains("'Box<int>'"), e.getMessage());
    assertTrue(e.getMessage().contains("generic"), e.getMessage());
    assertTrue(e.getMessage().contains("character 4"), e.getMessage());
  }

  @Test
  void jh_d12_malformed_types_and_non_text_map_keys_are_refused() {
    for (String bad : List.of("", "[int", "int]", "{int: text}", "{text text}", "{text: }", "int??", "?", "1x", "a-b",
      "[]", "{text: int", "Int Text"))
      assertThrows(SchemaException.class, () -> parse(bad), bad);
  }

  @Test
  void jh_d12_names_are_case_sensitive() {
    assertEquals(new TypeExpr.Reference("Int"), TypeParser.parse("Int", POS));
    assertEquals(new TypeExpr.Reference("text2"), TypeParser.parse("text2", POS));
  }

  @Test
  void jh_d12_unknown_reference_is_refused() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> JavaGenerator.generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  P:\n    record:\n      c: Missing\n"),
        "com.acme"));
    assertTrue(e.getMessage().contains("'Missing'"), e.getMessage());
    assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader
      .read("namespace: com.acme\ncontract: Store\nmethods:\n  m:\n    params:\n      - {name: a, type: \"[Gone]\"}\n"), "com.acme"));
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\nmethods:\n  m:\n    returns: Gone\n"), "com.acme"));
  }

  @Test
  void jh_d12_declared_type_may_not_be_named_like_a_primitive() {
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  int: {enum: [a]}\n"), "com.acme"));
  }

  @Test
  void jh_d12_java_types_are_mapped() {
    assertEquals("boolean", JavaGenerator.javaType("bool", POS));
    assertEquals("long", JavaGenerator.javaType("int", POS));
    assertEquals("double", JavaGenerator.javaType("float", POS));
    assertEquals("java.lang.String", JavaGenerator.javaType("text", POS));
    assertEquals("byte[]", JavaGenerator.javaType("bytes", POS));
    assertEquals("java.util.List<java.lang.Long>", JavaGenerator.javaType("[int]", POS));
    assertEquals("java.util.Map<java.lang.String, java.lang.Boolean>", JavaGenerator.javaType("{text: bool}", POS));
    assertEquals("java.lang.@org.jspecify.annotations.Nullable Double", JavaGenerator.javaType("float?", POS));
    assertEquals("java.util.List<java.util.Map<java.lang.String, @org.jspecify.annotations.Nullable Color>>",
      JavaGenerator.javaType("[{text: Color?}]", POS));
  }

  @Test
  void es_d2_declared_enum_and_record_are_generated() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(ALL_TYPES), "com.acme.store");
    assertEquals(List.of("com/acme/store/Color.java", "com/acme/store/Point.java", "com/acme/store/Everything.java",
      "com/acme/store/package-info.java"),
      files.stream().map(GeneratedFile::path).toList());
    assertTrue(files.get(0).content().contains("public enum Color {\n  red,\n  green\n}"), files.get(0).content());
    assertTrue(files.get(1).content().contains("public record Point(long x, double y)"), files.get(1).content());
    assertTrue(files.get(2).content().contains("java.util.List<java.util.Map<java.lang.String, @org.jspecify.annotations.Nullable Color>> colors"));
    assertTrue(files.get(2).content().contains("java.lang.@org.jspecify.annotations.Nullable Long counts"));
    assertTrue(files.get(2).content().contains("byte[] data"));
  }

  @Test
  void es_d2_schema_with_every_type_generates_compiling_source(@TempDir Path classes) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(ALL_TYPES), "com.acme.store");
    List<String> errors = compile(files, classes);
    assertTrue(errors.isEmpty(), String.join("\n", errors));
  }

  @Test
  void es_d2_generated_source_compiles_to_a_directory(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(ALL_TYPES), "com.acme.store");
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    List<Path> sources = new ArrayList<>();
    for (GeneratedFile file : files) {
      Path path = out.resolve("src").resolve(file.path());
      Files.createDirectories(path.getParent());
      Files.writeString(path, file.content());
      sources.add(path);
    }
    Path classes = Files.createDirectories(out.resolve("classes"));
    List<String> args = new ArrayList<>(List.of("-d", classes.toString()));
    sources.forEach(p -> args.add(p.toString()));
    int result = compiler.run(null, null, null, args.toArray(String[]::new));
    assertEquals(0, result);
    assertTrue(Files.exists(classes.resolve("com/acme/store/Everything.class")));
  }

  @Test
  void es_d2_enum_value_and_record_field_that_java_cannot_hold_are_refused() {
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  C: {enum: [class]}\n"), "com.acme"));
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  C: {enum: [a-b]}\n"), "com.acme"));
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  R:\n    record:\n      hashCode: int\n"), "com.acme"));
  }

  @Test
  void es_d2_union_or_generic_in_a_schema_is_refused() {
    SchemaException union = assertThrows(SchemaException.class, () -> JavaGenerator.generate(
      SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  R:\n    record:\n      v: \"int | text\"\n"), "com.acme"));
    assertTrue(union.getMessage().contains("union"), union.getMessage());
    SchemaException generic = assertThrows(SchemaException.class, () -> JavaGenerator.generate(
      SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  R:\n    record:\n      v: \"Box<int>\"\n"), "com.acme"));
    assertTrue(generic.getMessage().contains("generic"), generic.getMessage());
  }

  private static final String FILE_SCHEMA = """
    namespace: com.acme
    contract: Store
    types:
      Upload:
        record:
          name: text
          content: file
          copy: "file?"
          parts: "[file]"
          byName: "{text: file}"
          raw: bytes
    methods:
      ingest:
        params:
          - {name: input, type: file}
          - {name: extra, type: "[file]"}
          - {name: maybe, type: "file?"}
          - {name: data, type: bytes}
        returns: file
    """;

  @Test
  void es_d8_jh_d13_file_is_read_and_is_not_bytes() {
    assertEquals(new TypeExpr.Primitive(TypeExpr.Kind.FILE), TypeParser.parse("file", POS));
    assertNotEquals(TypeParser.parse("bytes", POS), TypeParser.parse("file", POS));
    assertEquals(new TypeExpr.ListOf(new TypeExpr.Primitive(TypeExpr.Kind.FILE)), TypeParser.parse("[file]", POS));
    assertEquals(new TypeExpr.Optional(new TypeExpr.Primitive(TypeExpr.Kind.FILE)), TypeParser.parse("file?", POS));
    assertEquals(new TypeExpr.Reference("File"), TypeParser.parse("File", POS));
  }

  @Test
  void es_d8_jh_d13_file_is_a_path_and_bytes_stays_byte_array() {
    assertEquals("java.nio.file.Path", JavaGenerator.javaType("file", POS));
    assertEquals("byte[]", JavaGenerator.javaType("bytes", POS));
    assertEquals("java.nio.file.@org.jspecify.annotations.Nullable Path", JavaGenerator.javaType("file?", POS));
    assertEquals("java.util.List<java.nio.file.Path>", JavaGenerator.javaType("[file]", POS));
    assertEquals("java.util.Map<java.lang.String, java.nio.file.Path>", JavaGenerator.javaType("{text: file}", POS));
    assertEquals("java.util.List<java.util.Map<java.lang.String, java.nio.file.@org.jspecify.annotations.Nullable Path>>",
      JavaGenerator.javaType("[{text: file?}]", POS));
  }

  @Test
  void jh_d13_declared_type_may_not_be_named_file() {
    SchemaException e = assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  file: {enum: [a]}\n"), "com.acme"));
    assertTrue(e.getMessage().contains("'file'"), e.getMessage());
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: Store\ntypes:\n  file:\n    record:\n      a: int\n"), "com.acme"));
  }

  @Test
  void es_d8_jh_d13_record_with_file_components_is_generated_and_distinct_from_bytes() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(FILE_SCHEMA), "com.acme.store");
    String content = files.get(0).content();
    assertTrue(content.contains("java.nio.file.Path content"), content);
    assertTrue(content.contains("java.nio.file.@org.jspecify.annotations.Nullable Path copy"), content);
    assertTrue(content.contains("java.util.List<java.nio.file.Path> parts"), content);
    assertTrue(content.contains("java.util.Map<java.lang.String, java.nio.file.Path> byName"), content);
    assertTrue(content.contains("byte[] raw"), content);
  }

  @Test
  void es_d8_jh_d13_schema_with_file_generates_compiling_source(@TempDir Path classes) {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(FILE_SCHEMA), "com.acme.store");
    List<String> errors = compile(files, classes);
    assertTrue(errors.isEmpty(), String.join("\n", errors));
  }

  @Test
  void es_d2_bad_package_is_refused() {
    assertThrows(IllegalArgumentException.class,
      () -> JavaGenerator.generate(SchemaReader.read("namespace: com.acme\ncontract: Store\n"), "com.class"));
  }

  private static List<String> compile(List<GeneratedFile> files, Path classes) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    boolean ok = compiler.getTask(null, null, diagnostics, List.of("-proc:none", "-d", classes.toString()), null, units)
      .call();
    List<String> errors = new ArrayList<>();
    for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics())
      if (d.getKind() == Diagnostic.Kind.ERROR)
        errors.add(d.toString());
    if (!ok && errors.isEmpty())
      errors.add("compilation failed");
    return errors;
  }
}
