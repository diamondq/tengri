package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ReturnsInstance;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URLClassLoader;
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
 * ES-D20 and JH-D31 point 1: the type instance(Name) as the result of a method, the generated return of the contract and
 * the annotation of the core API.
 */
class ComponentReturnTest {

  private static final Position POS = new Position(3, 5);

  /** A medialy-style contract: a method that returns an instance of the contract itself. */
  private static final String YAML = """
    namespace: com.acme
    contract: Medialy
    types:
      Model: {record: {name: text}}
    methods:
      withModel:
        params:
          - {name: model, type: Model}
        returns: "instance(Medialy)"
      maybeModel:
        params:
          - {name: name, type: text}
        returns: "instance(Medialy)?"
      label:
        returns: text
    """;

  private static String yamlWith(String method) {
    return "namespace: com.acme\ncontract: Medialy\ntypes:\n  Model: {record: {name: text}}\nmethods:\n" + method;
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
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString(), "-cp",
      System.getProperty("java.class.path")), null, units).call(), "the generated source compiles");
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, ComponentReturnTest.class.getClassLoader());
  }

  private static List<GeneratedFile> generate(String yaml, OptionalStyle style) {
    return JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.media", new GeneratorOptions(style, PackageInfo.AUTO));
  }

  private static String interfaceSource(String yaml, OptionalStyle style) {
    return generate(yaml, style).stream().filter(file -> file.path().endsWith("/Medialy.java")).findFirst().orElseThrow()
      .content();
  }

  @Test
  void es_d20_the_parser_reads_a_component_and_an_optional_instance() {
    assertEquals(new TypeExpr.Instance("Medialy"), TypeParser.parse("instance(Medialy)", POS));
    assertEquals(new TypeExpr.Optional(new TypeExpr.Instance("Medialy")), TypeParser.parse("instance(Medialy)?", POS));
    assertEquals(new TypeExpr.Instance("Medialy"), TypeParser.parse(" instance ( Medialy ) ", POS));
  }

  @Test
  void es_d20_the_parser_refuses_a_component_that_names_nothing_or_a_primitive() {
    for (String bad : List.of("instance()", "instance(text)", "instance(", "instance(Medialy", "instance(1x)", "instance(A|B)"))
      assertThrows(SchemaException.class, () -> TypeParser.parse(bad, POS), bad);
  }

  @Test
  void es_d20_a_type_called_component_without_a_bracket_is_still_a_name() {
    assertEquals(new TypeExpr.Reference("component"), TypeParser.parse("component", POS));
  }

  @Test
  void es_d20_the_result_of_a_method_may_be_a_component_or_an_optional_instance() {
    assertEquals(3, SchemaReader.read(YAML).methods().size());
    String source = interfaceSource(YAML, OptionalStyle.NULL);
    assertTrue(source.contains("Medialy withModel(Model model);"), source);
    assertTrue(source.contains("@org.jspecify.annotations.Nullable Medialy maybeModel(java.lang.String name);"), source);
  }

  @Test
  void es_d20_a_parameter_cannot_hold_a_instance() {
    String yaml = yamlWith("  m:\n    params:\n      - {name: other, type: \"instance(Medialy)\"}\n");
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_an_optional_parameter_cannot_hold_a_instance() {
    String yaml = yamlWith("  m:\n    params:\n      - {name: other, type: \"instance(Medialy)?\"}\n");
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_a_field_cannot_hold_a_instance() {
    String yaml = "namespace: com.acme\ncontract: Medialy\ntypes:\n  Holder: {record: {one: \"instance(Medialy)\"}}\nmethods:\n  m: {}\n";
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_a_list_or_a_map_cannot_hold_a_instance() {
    for (String type : List.of("[instance(Medialy)]", "{text: instance(Medialy)}", "[instance(Medialy)?]")) {
      String yaml = yamlWith("  m:\n    returns: \"" + type + "\"\n");
      assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL), type);
    }
  }

  @Test
  void es_d20_a_capability_cannot_be_a_instance() {
    String yaml = "namespace: com.acme\ncontract: Medialy\ncapabilities:\n  other: \"instance(Medialy)\"\nmethods:\n  m: {}\n";
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_the_name_must_be_the_contract_of_the_schema() {
    String yaml = yamlWith("  m:\n    returns: \"instance(Other)\"\n");
    SchemaException e = assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
    assertTrue(e.getMessage().contains("ES-D20"), e.getMessage());
    String declaredType = yamlWith("  m:\n    returns: \"instance(Model)\"\n");
    assertThrows(SchemaException.class, () -> generate(declaredType, OptionalStyle.NULL));
  }

  @Test
  void jh_d31_the_contract_is_the_result_and_carries_the_annotation() {
    String source = interfaceSource(YAML, OptionalStyle.NULL);
    assertTrue(source.contains("@com.diamondq.tengri.ReturnsInstance\n"), source);
  }

  @Test
  void jh_d31_the_optional_style_gives_an_optional_of_the_contract() {
    String source = interfaceSource(YAML, OptionalStyle.OPTIONAL);
    assertTrue(source.contains("Medialy withModel(Model model);"), source);
    assertTrue(source.contains("java.util.Optional<Medialy> maybeModel(java.lang.String name);"), source);
  }

  @Test
  void jh_d31_an_contract_with_no_component_result_has_no_annotation() {
    String source = interfaceSource(yamlWith("  m:\n    returns: text\n"), OptionalStyle.NULL);
    assertFalse(source.contains("ReturnsInstance"), source);
  }

  @Test
  void jh_d31_the_generated_contract_compiles_and_is_marked(@TempDir Path out) throws Exception {
    for (OptionalStyle style : OptionalStyle.values()) {
      Path folder = out.resolve(style.name());
      java.nio.file.Files.createDirectories(folder);
      ClassLoader loader = compile(generate(YAML, style), folder);
      Class<?> type = loader.loadClass("com.acme.media.Medialy");
      assertTrue(type.isAnnotationPresent(ReturnsInstance.class));
      Method withModel = null;
      Method maybeModel = null;
      for (Method method : type.getMethods()) {
        if (method.getName().equals("withModel"))
          withModel = method;
        if (method.getName().equals("maybeModel"))
          maybeModel = method;
      }
      assertEquals(type, withModel.getReturnType());
      assertEquals(style == OptionalStyle.OPTIONAL ? Optional.class : type, maybeModel.getReturnType());
    }
  }
}
