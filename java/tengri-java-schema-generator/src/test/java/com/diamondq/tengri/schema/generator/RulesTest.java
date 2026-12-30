package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D15 and JH-D25: the rules of a record are read, type-checked, and enforced by the compact constructor of the
 * generated record.
 */
class RulesTest {

  private static final String EMOTION = """
    namespace: com.acme
    contract: Feelings
    types:
      Emotion:
        record:
          value: float
        rules:
          - inRange: "value >= 0.0 && value <= 1.0"
    """;

  private static final String SPAN = """
    namespace: com.acme
    contract: Spans
    types:
      Span:
        record:
          start: int
          end: int
          note: "text?"
          size: "int?"
        rules:
          - ordered: "start <= end"
          - sizeIsPositive: "!has(size) || size > 0"
          - noteNotEmpty: "!has(note) || note != ''"
    """;

  private static List<GeneratedFile> generate(String yaml, OptionalStyle style) {
    return JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.rules", new GeneratorOptions(style, PackageInfo.AUTO));
  }

  private static ClassLoader compile(List<GeneratedFile> files, Path out) throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString()), null, units).call(),
      "the generated source compiles");
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, RulesTest.class.getClassLoader());
  }

  private static Object make(ClassLoader loader, String name, Class<?>[] types, Object... args) throws Exception {
    return loader.loadClass("com.acme.rules." + name).getDeclaredConstructor(types).newInstance(args);
  }

  private static TengriInvalidCallException refused(ThrowingCall call) {
    InvocationTargetException e = assertThrows(InvocationTargetException.class, call::run);
    return assertInstanceOf(TengriInvalidCallException.class, e.getCause());
  }

  private interface ThrowingCall {
    void run() throws Exception;
  }

  @Test
  void es_d15_the_rules_of_a_record_are_read() {
    RecordDecl record = (RecordDecl) SchemaReader.read(EMOTION).types().get(0);
    assertEquals(1, record.rules().size());
    assertEquals("inRange", record.rules().get(0).name());
    assertEquals("value >= 0.0 && value <= 1.0", record.rules().get(0).expression());
    assertTrue(record.rules().get(0).position().line() > 1);
  }

  @Test
  void es_d15_a_record_with_no_rules_has_no_compact_constructor() {
    String source = generate("namespace: com.acme\ncontract: P\ntypes:\n  Point: {record: {x: int}}\n", OptionalStyle.NULL).get(0).content();
    assertTrue(!source.contains("TENGRI_RULES"), source);
  }

  @Test
  void es_d15_jh_d25_a_valid_value_is_made_and_a_violated_rule_names_the_rule(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(generate(EMOTION, OptionalStyle.NULL), out);
    Class<?>[] types = {double.class};
    assertDoesNotThrow(() -> make(loader, "Emotion", types, 0.5));
    TengriInvalidCallException e = refused(() -> make(loader, "Emotion", types, 1.5));
    assertTrue(e.getMessage().contains("inRange"), e.getMessage());
    assertTrue(e.getMessage().contains("Emotion"), e.getMessage());
  }

  @Test
  void jh_d25_a_record_made_by_a_binding_read_is_checked(@TempDir Path out) throws Exception {
    // A binding reads a record by calling its canonical constructor with reflection, as the shims do.
    ClassLoader loader = compile(generate(EMOTION, OptionalStyle.NULL), out);
    Class<?> emotion = loader.loadClass("com.acme.rules.Emotion");
    var constructor = emotion.getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    assertEquals(0.25, emotion.getRecordComponents()[0].getAccessor().invoke(constructor.newInstance(0.25)));
    InvocationTargetException e = assertThrows(InvocationTargetException.class, () -> constructor.newInstance(-0.1));
    assertInstanceOf(TengriInvalidCallException.class, e.getCause());
  }

  @Test
  void es_d15_a_rule_over_two_fields_and_an_optional_field_with_has_in_the_null_style(@TempDir Path out)
    throws Exception {
    ClassLoader loader = compile(generate(SPAN, OptionalStyle.NULL), out);
    Class<?>[] types = {long.class, long.class, String.class, Long.class};
    assertDoesNotThrow(() -> make(loader, "Span", types, 1L, 2L, null, null));
    assertDoesNotThrow(() -> make(loader, "Span", types, 1L, 2L, "n", 4L));
    assertTrue(refused(() -> make(loader, "Span", types, 3L, 2L, null, null)).getMessage().contains("ordered"));
    assertTrue(refused(() -> make(loader, "Span", types, 1L, 2L, null, 0L)).getMessage().contains("sizeIsPositive"));
    assertTrue(refused(() -> make(loader, "Span", types, 1L, 2L, "", null)).getMessage().contains("noteNotEmpty"));
  }

  @Test
  void jh_d25_has_is_false_for_an_empty_optional_in_the_optional_style(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(generate(SPAN, OptionalStyle.OPTIONAL), out);
    Class<?>[] types = {long.class, long.class, Optional.class, Optional.class};
    assertDoesNotThrow(() -> make(loader, "Span", types, 1L, 2L, Optional.empty(), Optional.empty()));
    assertDoesNotThrow(() -> make(loader, "Span", types, 1L, 2L, Optional.of("n"), Optional.of(4L)));
    assertTrue(refused(() -> make(loader, "Span", types, 1L, 2L, Optional.empty(), Optional.of(-1L))).getMessage()
      .contains("sizeIsPositive"));
    assertTrue(refused(() -> make(loader, "Span", types, 1L, 2L, Optional.of(""), Optional.empty())).getMessage()
      .contains("noteNotEmpty"));
  }

  @Test
  void es_d15_a_rule_that_names_an_unknown_field_is_refused_with_its_position() {
    SchemaException e = assertThrows(SchemaException.class, () -> generate("""
      namespace: com.acme
      contract: F
      types:
        Emotion:
          record: {value: float}
          rules:
            - bad: "other >= 0.0"
      """, OptionalStyle.NULL));
    assertTrue(e.getMessage().contains("bad"), e.getMessage());
    assertTrue(e.getMessage().contains("other"), e.getMessage());
    assertEquals(7, e.position().line());
  }

  @Test
  void es_d15_a_rule_that_is_not_boolean_is_refused() {
    SchemaException e = assertThrows(SchemaException.class, () -> generate("""
      namespace: com.acme
      contract: F
      types:
        Emotion:
          record: {value: float}
          rules:
            - sum: "value + 1.0"
      """, OptionalStyle.NULL));
    assertTrue(e.getMessage().contains("sum"), e.getMessage());
    assertTrue(e.getMessage().contains("bool"), e.getMessage());
  }

  @Test
  void es_d15_a_rule_that_does_not_parse_is_refused() {
    assertThrows(SchemaException.class, () -> generate("""
      namespace: com.acme
      contract: F
      types:
        Emotion:
          record: {value: float}
          rules:
            - broken: "value >= "
      """, OptionalStyle.NULL));
  }

  @Test
  void es_d15_a_rule_name_is_used_once_in_a_record() {
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read("""
      namespace: com.acme
      contract: F
      types:
        Emotion:
          record: {value: float}
          rules:
            - inRange: "value >= 0.0"
            - inRange: "value <= 1.0"
      """));
    assertTrue(e.getMessage().contains("inRange"), e.getMessage());
  }

  @Test
  void es_d15_only_a_record_has_rules_and_a_rule_is_one_name_and_one_expression() {
    assertThrows(SchemaException.class, () -> SchemaReader.read("""
      namespace: com.acme
      contract: F
      types:
        Color:
          enum: [red]
          rules:
            - x: "true"
      """));
    assertThrows(SchemaException.class, () -> SchemaReader.read("""
      namespace: com.acme
      contract: F
      types:
        Emotion:
          record: {value: float}
          rules:
            - {a: "true", b: "true"}
      """));
    assertThrows(SchemaException.class, () -> SchemaReader.read("""
      namespace: com.acme
      contract: F
      types:
        Emotion:
          record: {value: float}
          rules: "true"
      """));
  }

  @Test
  void es_d15_a_rule_sees_an_enum_as_its_name_and_a_list_and_a_map(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(generate("""
      namespace: com.acme
      contract: F
      types:
        Color: {enum: [red, green]}
        Palette:
          record:
            main: Color
            tags: "[text]"
            weights: "{text: float}"
          rules:
            - mainIsRed: "main == 'red'"
            - hasTags: "size(tags) > 0 && tags[0] != ''"
            - weighted: "'a' in weights && weights['a'] > 0.0"
      """, OptionalStyle.NULL), out);
    Class<?> color = loader.loadClass("com.acme.rules.Color");
    Class<?>[] types = {color, List.class, java.util.Map.class};
    Object red = color.getEnumConstants()[0];
    Object green = color.getEnumConstants()[1];
    assertDoesNotThrow(() -> make(loader, "Palette", types, red, List.of("x"), java.util.Map.of("a", 1.0)));
    assertTrue(refused(() -> make(loader, "Palette", types, green, List.of("x"), java.util.Map.of("a", 1.0)))
      .getMessage().contains("mainIsRed"));
    assertTrue(refused(() -> make(loader, "Palette", types, red, List.of(), java.util.Map.of("a", 1.0))).getMessage()
      .contains("hasTags"));
    assertTrue(Files.exists(out));
  }
}
