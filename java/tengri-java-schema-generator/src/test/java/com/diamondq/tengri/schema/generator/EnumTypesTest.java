package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.capabilities.Capabilities;
import com.diamondq.tengri.schema.generator.capabilities.CapabilityType;
import com.diamondq.tengri.schema.generator.descriptor.Descriptor;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import java.lang.reflect.Constructor;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D21, ES-D22 and JH-D33: an enum or a list of an enum as a capability, and a map keyed by an enum.
 */
class EnumTypesTest {

  private static final Position POS = new Position(3, 5);

  private static final String YAML = """
    namespace: com.acme
    contract: Voices
    types:
      Repeatability: {enum: [none, once, always]}
      VoiceKind: {enum: [male, female]}
      Point:
        record:
          x: int
      Counts:
        record:
          byKind: "{VoiceKind: int}"
          optionalKind: "{VoiceKind: [Point]?}"
    capabilities:
      repeatable: Repeatability
      kinds: "[VoiceKind]"
      secure: bool
    methods:
      count:
        params: [{name: kinds, type: "{VoiceKind: text}"}]
        returns: "{VoiceKind: int}"
    """;

  private static SchemaException refused(String yaml) {
    return assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(yaml), "com.acme"));
  }

  private static String file(List<GeneratedFile> files, String name) {
    return files.stream().filter(f -> f.path().endsWith("/" + name)).findFirst().orElseThrow().content();
  }

  @Test
  void es_d21_enum_and_list_of_enum_are_capability_types() {
    Schema schema = SchemaReader.read(YAML);
    assertEquals(List.of(CapabilityType.ENUM, CapabilityType.ENUM_LIST, CapabilityType.BOOL),
      schema.capabilities().stream().map(Capabilities::typeOf).toList());
    JavaGenerator.generate(schema, "com.acme.voices");
  }

  @Test
  void es_d21_typed_capabilities_has_the_enum_and_an_unmodifiable_list() {
    String source = file(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.voices"),
      "VoicesCapabilities.java");
    assertTrue(source.contains("public record VoicesCapabilities(Repeatability repeatable, java.util.List<VoiceKind> kinds, "
      + "boolean secure)"), source);
    assertTrue(source.contains("kinds = java.util.List.copyOf(kinds);"), source);
    assertTrue(!source.contains("repeatable = java.util.List"), source);
  }

  @Test
  void es_d21_capability_naming_a_record_or_an_unknown_name_is_refused() {
    for (String type : List.of("Point", "\"[Point]\"", "Missing", "\"[Missing]\"", "\"[[VoiceKind]]\"",
      "\"Missing?\"")) {
      SchemaException e = refused(
        "namespace: com.acme\ncontract: V\ntypes:\n  VoiceKind: {enum: [a]}\n  Point:\n    record:\n      x: int\ncapabilities:\n  kind: " + type
          + "\n");
      assertTrue(e.getMessage().contains("ES-D"), type + ": " + e.getMessage());
      assertEquals(9, e.position().line(), type);
    }
  }

  private static Descriptor descriptor(Object repeat, Object kinds) {
    return new Descriptor("p", "com.acme.voices.Voices", Map.of("repeatable", repeat, "kinds", kinds, "secure", true));
  }

  @Test
  void es_d21_descriptor_value_is_checked_against_the_enum_names() {
    Schema schema = SchemaReader.read(YAML);
    descriptor("once", List.of("male", "female")).check(schema);
    descriptor("once", List.of()).check(schema);
  }

  @Test
  void es_d21_descriptor_name_that_is_not_in_the_enum_is_refused() {
    Schema schema = SchemaReader.read(YAML);
    SchemaException e = assertThrows(SchemaException.class, () -> descriptor("sometimes", List.of("male")).check(schema));
    assertTrue(e.getMessage().contains("'sometimes'") && e.getMessage().contains("Repeatability"), e.getMessage());
    e = assertThrows(SchemaException.class, () -> descriptor("once", List.of("male", "other")).check(schema));
    assertTrue(e.getMessage().contains("'other'") && e.getMessage().contains("VoiceKind"), e.getMessage());
    // the name is case sensitive
    assertThrows(SchemaException.class, () -> descriptor("Once", List.of()).check(schema));
  }

  @Test
  void es_d21_descriptor_value_of_the_wrong_shape_is_refused() {
    Schema schema = SchemaReader.read(YAML);
    assertThrows(SchemaException.class, () -> descriptor(List.of("once"), List.of()).check(schema));
    assertThrows(SchemaException.class, () -> descriptor("once", "male").check(schema));
    assertThrows(SchemaException.class, () -> descriptor(1L, List.of()).check(schema));
    assertThrows(SchemaException.class, () -> descriptor("once", List.of(1L)).check(schema));
  }

  @Test
  void es_d22_map_keyed_by_an_enum_is_parsed() {
    TypeExpr key = new TypeExpr.Reference("VoiceKind");
    assertEquals(new TypeExpr.MapOf(key, new TypeExpr.Primitive(TypeExpr.Kind.INT)), TypeParser.parse("{VoiceKind: int}",
      POS));
    assertEquals(new TypeExpr.MapOf(new TypeExpr.Primitive(TypeExpr.Kind.TEXT), new TypeExpr.Primitive(TypeExpr.Kind.INT)),
      TypeParser.parse("{text: int}", POS));
    assertEquals(TypeParser.parse("{ VoiceKind : [int?] }", POS), TypeParser.parse("{VoiceKind:[int?]}", POS));
  }

  @Test
  void es_d22_map_key_that_is_not_text_or_an_enum_is_refused() {
    for (String bad : List.of("{int: text}", "{bool: text}", "{bytes: int}", "{float: int}", "{1x: int}", "{[text]: int}",
      "{VoiceKind?: int}"))
      assertThrows(SchemaException.class, () -> TypeParser.parse(bad, POS), bad);
    for (String key : List.of("Point", "Missing", "voiceKind")) {
      SchemaException e = refused(
        "namespace: com.acme\ncontract: V\ntypes:\n  VoiceKind: {enum: [a]}\n  Point:\n    record:\n      x: int\n      m: \"{" + key
          + ": int}\"\n");
      assertEquals(8, e.position().line(), key);
      assertTrue(e.getMessage().contains("ES-D22") || e.getMessage().contains("declares"), e.getMessage());
    }
    SchemaException e = refused(
      "namespace: com.acme\ncontract: V\ntypes:\n  Point:\n    record:\n      x: int\nmethods:\n  m:\n    params: [{name: a, type: \"{Point: int}\"}]\n");
    assertTrue(e.getMessage().contains("ES-D22"), e.getMessage());
  }

  @Test
  void jh_d33_java_types_of_a_map_keyed_by_an_enum() {
    assertEquals("java.util.Map<VoiceKind, java.lang.Long>", JavaGenerator.javaType("{VoiceKind: int}", POS));
    assertEquals("java.util.Map<java.lang.String, java.lang.Long>", JavaGenerator.javaType("{text: int}", POS));
    assertEquals("java.util.List<java.util.Map<VoiceKind, java.util.List<Point>>>",
      JavaGenerator.javaType("[{VoiceKind: [Point]}]", POS));
  }

  @Test
  void jh_d33_key_in_a_generated_record_and_in_a_method() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.voices");
    String counts = file(files, "Counts.java");
    assertTrue(counts.contains("java.util.Map<VoiceKind, java.lang.Long> byKind"), counts);
    assertTrue(counts.contains("java.util.Map<VoiceKind, java.util.@org.jspecify.annotations.Nullable List<Point>> "
      + "optionalKind"), counts);
    String methods = file(files, "Voices.java");
    assertTrue(methods.contains("java.util.Map<VoiceKind, java.lang.Long> count(java.util.Map<VoiceKind, java.lang.String> kinds)"),
      methods);
  }

  @Test
  void jh_d33_generated_types_compile_and_capabilities_compare(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.voices");
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile f : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + f.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return f.content();
        }
      });
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString(), "-cp", System.getProperty("java.class.path")), null, units).call());
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Class<?> repeat = loader.loadClass("com.acme.voices.Repeatability");
      Class<?> kind = loader.loadClass("com.acme.voices.VoiceKind");
      Constructor<?> constructor = loader.loadClass("com.acme.voices.VoicesCapabilities").getConstructors()[0];
      Object once = repeat.getEnumConstants()[1];
      List<Object> mutable = new ArrayList<>(List.of(kind.getEnumConstants()[0]));
      Object a = constructor.newInstance(once, mutable, true);
      mutable.add(kind.getEnumConstants()[1]);
      Object b = constructor.newInstance(once, List.of(kind.getEnumConstants()[0]), true);
      Object c = constructor.newInstance(repeat.getEnumConstants()[2], List.of(kind.getEnumConstants()[0]), true);
      assertEquals(a, b);
      assertNotEquals(a, c);
    }
  }
}
