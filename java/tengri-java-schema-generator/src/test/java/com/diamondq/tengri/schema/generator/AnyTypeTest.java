package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D23 and JH-D32: the type any in the reader, the Object of the generated code, the check of an any component and
 * the pair of a rule.
 */
class AnyTypeTest {

  private static final Position POS = new Position(3, 5);

  /** The FixedVoice of medialy: a map keyed by an enum of lists of any. */
  private static final String YAML = """
    namespace: com.acme
    contract: Voices
    types:
      AttributeKind: {enum: [EXACT_AGE, GENDER]}
      Gender: {enum: [FEMALE, MALE]}
      FixedVoice:
        record:
          attributes: "{AttributeKind: [any]}"
      Holder:
        record:
          one: any
          maybe: "any?"
          many: "[any]"
          byName: "{text: any}"
        rules:
          - isText: "one.type == 'text'"
          - maybeInt: "!has(maybe) || maybe.type == 'int'"
          - manyFirst: "size(many) == 0 || many[0].type == 'int'"
    """;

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
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString(), "-cp",
      System.getProperty("java.class.path")), null, units).call(), "the generated source compiles");
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, AnyTypeTest.class.getClassLoader());
  }

  private static ClassLoader load(OptionalStyle style, Path out) throws Exception {
    return compile(
      JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.any", new GeneratorOptions(style, PackageInfo.AUTO)), out);
  }

  private static Object make(ClassLoader loader, String name, Object... args) throws Exception {
    Class<?> type = loader.loadClass("com.acme.any." + name);
    return type.getDeclaredConstructors()[0].newInstance(args);
  }

  private static TengriInvalidCallException refused(ThrowingCall call) {
    InvocationTargetException e = assertThrows(InvocationTargetException.class, call::run);
    return assertInstanceOf(TengriInvalidCallException.class, e.getCause());
  }

  private interface ThrowingCall {
    void run() throws Exception;
  }

  @Test
  void es_d23_the_type_any_is_parsed_wherever_a_type_may_be() {
    TypeExpr any = new TypeExpr.Primitive(TypeExpr.Kind.ANY);
    assertEquals(any, TypeParser.parse("any", POS));
    assertEquals(new TypeExpr.Optional(any), TypeParser.parse("any?", POS));
    assertEquals(new TypeExpr.ListOf(any), TypeParser.parse("[any]", POS));
    assertEquals(new TypeExpr.MapOf(any), TypeParser.parse("{text: any}", POS));
    assertEquals(new TypeExpr.MapOf(new TypeExpr.Reference("Kind"), new TypeExpr.ListOf(any)),
      TypeParser.parse("{Kind: [any]}", POS));
  }

  @Test
  void es_d23_any_is_not_a_map_key_and_not_a_capability_type() {
    assertThrows(SchemaException.class, () -> TypeParser.parse("{any: int}", POS));
    for (String type : List.of("any", "\"[any]\"", "\"any?\""))
      assertThrows(SchemaException.class, () -> JavaGenerator
        .generate(SchemaReader.read("namespace: com.acme\ncontract: V\ncapabilities:\n  kind: " + type + "\n"), "com.acme"), type);
  }

  @Test
  void es_d23_a_declared_type_cannot_be_named_any() {
    assertThrows(SchemaException.class, () -> JavaGenerator
      .generate(SchemaReader.read("namespace: com.acme\ncontract: V\ntypes:\n  any: {enum: [a]}\n"), "com.acme"));
  }

  @Test
  void jh_d32_java_types_of_any() {
    assertEquals("java.lang.Object", JavaGenerator.javaType("any", POS));
    assertEquals("java.lang.@org.jspecify.annotations.Nullable Object", JavaGenerator.javaType("any?", POS));
    assertEquals("java.util.Optional<java.lang.Object>", JavaGenerator.javaType("any?", POS, OptionalStyle.OPTIONAL));
    assertEquals("java.util.List<java.lang.Object>", JavaGenerator.javaType("[any]", POS));
    assertEquals("java.util.Map<java.lang.String, java.lang.Object>", JavaGenerator.javaType("{text: any}", POS));
    assertEquals("java.util.Map<AttributeKind, java.util.List<java.lang.Object>>",
      JavaGenerator.javaType("{AttributeKind: [any]}", POS));
  }

  @Test
  void jh_d32_fixed_voice_attributes_generate_as_a_map_keyed_by_an_enum_of_lists_of_any(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.any");
    String source = files.stream().filter(f -> f.path().endsWith("/FixedVoice.java")).findFirst().orElseThrow().content();
    assertTrue(source.contains("java.util.Map<AttributeKind, java.util.List<java.lang.Object>> attributes"), source);
    assertTrue(source.contains("TengriAny.checkValue(attributes, \"{AttributeKind: [any]}\", TENGRI_TYPES)"), source);
    ClassLoader loader = compile(files, out);
    Class<?> kind = loader.loadClass("com.acme.any.AttributeKind");
    Object age = kind.getEnumConstants()[0];
    Object gender = kind.getEnumConstants()[1];
    Object female = loader.loadClass("com.acme.any.Gender").getEnumConstants()[0];
    assertDoesNotThrow(() -> make(loader, "FixedVoice", Map.of(age, List.of(30L), gender, List.of(female))));
    TengriInvalidCallException e = refused(() -> make(loader, "FixedVoice", Map.of(age, List.of(30))));
    assertTrue(e.getMessage().contains("java.lang.Integer"), e.getMessage());
    // a type that the contract does not declare is refused, here a record of the java API
    refused(() -> make(loader, "FixedVoice", Map.of(age, List.of(Optional.of(1L)))));
    refused(() -> make(loader, "FixedVoice", Map.of(age, java.util.Arrays.asList((Object) null))));
  }

  @Test
  void jh_d32_the_compact_constructor_checks_each_any_component_and_its_rules(@TempDir Path out) throws Exception {
    ClassLoader loader = load(OptionalStyle.NULL, out);
    assertDoesNotThrow(() -> make(loader, "Holder", "a", 1L, List.of(2L), Map.of("k", true)));
    assertDoesNotThrow(() -> make(loader, "Holder", "a", null, List.of(), Map.of()));
    refused(() -> make(loader, "Holder", 5, null, List.of(), Map.of()));
    refused(() -> make(loader, "Holder", null, null, List.of(), Map.of()));
    refused(() -> make(loader, "Holder", "a", 1, List.of(), Map.of()));
    refused(() -> make(loader, "Holder", "a", null, List.of(1), Map.of()));
    refused(() -> make(loader, "Holder", "a", null, List.of(), Map.of("k", 1)));
  }

  @Test
  void es_d23_a_rule_reads_the_pair_of_type_and_value(@TempDir Path out) throws Exception {
    ClassLoader loader = load(OptionalStyle.NULL, out);
    TengriInvalidCallException e = refused(() -> make(loader, "Holder", 1L, null, List.of(), Map.of()));
    assertTrue(e.getMessage().contains("isText"), e.getMessage());
    e = refused(() -> make(loader, "Holder", "a", "x", List.of(), Map.of()));
    assertTrue(e.getMessage().contains("maybeInt"), e.getMessage());
    e = refused(() -> make(loader, "Holder", "a", null, List.of("x"), Map.of()));
    assertTrue(e.getMessage().contains("manyFirst"), e.getMessage());
  }

  @Test
  void jh_d32_the_optional_style_holds_an_optional_any(@TempDir Path out) throws Exception {
    ClassLoader loader = load(OptionalStyle.OPTIONAL, out);
    assertDoesNotThrow(() -> make(loader, "Holder", "a", Optional.empty(), List.of(), Map.of()));
    assertDoesNotThrow(() -> make(loader, "Holder", "a", Optional.of(3L), List.of(), Map.of()));
    TengriInvalidCallException e = refused(() -> make(loader, "Holder", "a", Optional.of("x"), List.of(), Map.of()));
    assertTrue(e.getMessage().contains("maybeInt"), e.getMessage());
  }

  @Test
  void es_d23_a_rule_over_an_any_is_type_checked_as_a_pair() {
    String head = "namespace: com.acme\ncontract: V\ntypes:\n  R:\n    record:\n      v: any\n    rules:\n      - r: ";
    assertDoesNotThrow(() -> JavaGenerator.generate(SchemaReader.read(head + "\"v.type == 'int' && v.value > 3\"\n"), "com.acme"));
    assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(head + "\"v == 'int'\"\n"), "com.acme"));
    assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(head + "\"w.type == 'int'\"\n"), "com.acme"));
  }

  @Test
  void es_d23_a_method_may_take_and_return_any() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(
      "namespace: com.acme\ncontract: V\nmethods:\n  echo:\n    params: [{name: a, type: any}, {name: b, type: \"[any]?\"}]\n    returns: any\n"),
      "com.acme.v");
    String methods = files.stream().filter(f -> f.path().endsWith("/V.java")).findFirst().orElseThrow().content();
    assertTrue(methods.contains("java.lang.Object echo(java.lang.Object a,"), methods);
  }
}
