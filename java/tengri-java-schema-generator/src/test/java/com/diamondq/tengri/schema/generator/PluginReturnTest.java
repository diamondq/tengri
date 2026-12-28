package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriReturnsPlugin;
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
 * ES-D20 and JH-D31 point 1: the type plugin(Name) as the result of a method, the generated return of the interface and
 * the annotation of the core API.
 */
class PluginReturnTest {

  private static final Position POS = new Position(3, 5);

  /** A medialy-style interface: a method that returns a plugin of the interface itself. */
  private static final String YAML = """
    interface: Medialy
    types:
      Model: {record: {name: text}}
    methods:
      withModel:
        params:
          - {name: model, type: Model}
        returns: "plugin(Medialy)"
      maybeModel:
        params:
          - {name: name, type: text}
        returns: "plugin(Medialy)?"
      label:
        returns: text
    """;

  private static String yamlWith(String method) {
    return "interface: Medialy\ntypes:\n  Model: {record: {name: text}}\nmethods:\n" + method;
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
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, PluginReturnTest.class.getClassLoader());
  }

  private static List<GeneratedFile> generate(String yaml, OptionalStyle style) {
    return JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.media", new GeneratorOptions(style, PackageInfo.AUTO));
  }

  private static String interfaceSource(String yaml, OptionalStyle style) {
    return generate(yaml, style).stream().filter(file -> file.path().endsWith("/Medialy.java")).findFirst().orElseThrow()
      .content();
  }

  @Test
  void es_d20_the_parser_reads_a_plugin_and_an_optional_plugin() {
    assertEquals(new TypeExpr.Plugin("Medialy"), TypeParser.parse("plugin(Medialy)", POS));
    assertEquals(new TypeExpr.Optional(new TypeExpr.Plugin("Medialy")), TypeParser.parse("plugin(Medialy)?", POS));
    assertEquals(new TypeExpr.Plugin("Medialy"), TypeParser.parse(" plugin ( Medialy ) ", POS));
  }

  @Test
  void es_d20_the_parser_refuses_a_plugin_that_names_nothing_or_a_primitive() {
    for (String bad : List.of("plugin()", "plugin(text)", "plugin(", "plugin(Medialy", "plugin(1x)", "plugin(A|B)"))
      assertThrows(SchemaException.class, () -> TypeParser.parse(bad, POS), bad);
  }

  @Test
  void es_d20_a_type_called_plugin_without_a_bracket_is_still_a_name() {
    assertEquals(new TypeExpr.Reference("plugin"), TypeParser.parse("plugin", POS));
  }

  @Test
  void es_d20_the_result_of_a_method_may_be_a_plugin_or_an_optional_plugin() {
    assertEquals(3, SchemaReader.read(YAML).methods().size());
    String source = interfaceSource(YAML, OptionalStyle.NULL);
    assertTrue(source.contains("Medialy withModel(Model model);"), source);
    assertTrue(source.contains("@org.jspecify.annotations.Nullable Medialy maybeModel(java.lang.String name);"), source);
  }

  @Test
  void es_d20_a_parameter_cannot_hold_a_plugin() {
    String yaml = yamlWith("  m:\n    params:\n      - {name: other, type: \"plugin(Medialy)\"}\n");
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_an_optional_parameter_cannot_hold_a_plugin() {
    String yaml = yamlWith("  m:\n    params:\n      - {name: other, type: \"plugin(Medialy)?\"}\n");
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_a_field_cannot_hold_a_plugin() {
    String yaml = "interface: Medialy\ntypes:\n  Holder: {record: {one: \"plugin(Medialy)\"}}\nmethods:\n  m: {}\n";
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_a_list_or_a_map_cannot_hold_a_plugin() {
    for (String type : List.of("[plugin(Medialy)]", "{text: plugin(Medialy)}", "[plugin(Medialy)?]")) {
      String yaml = yamlWith("  m:\n    returns: \"" + type + "\"\n");
      assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL), type);
    }
  }

  @Test
  void es_d20_a_capability_cannot_be_a_plugin() {
    String yaml = "interface: Medialy\ncapabilities:\n  other: \"plugin(Medialy)\"\nmethods:\n  m: {}\n";
    assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
  }

  @Test
  void es_d20_the_name_must_be_the_interface_of_the_schema() {
    String yaml = yamlWith("  m:\n    returns: \"plugin(Other)\"\n");
    SchemaException e = assertThrows(SchemaException.class, () -> generate(yaml, OptionalStyle.NULL));
    assertTrue(e.getMessage().contains("ES-D20"), e.getMessage());
    String declaredType = yamlWith("  m:\n    returns: \"plugin(Model)\"\n");
    assertThrows(SchemaException.class, () -> generate(declaredType, OptionalStyle.NULL));
  }

  @Test
  void jh_d31_the_interface_is_the_result_and_carries_the_annotation() {
    String source = interfaceSource(YAML, OptionalStyle.NULL);
    assertTrue(source.contains("@com.diamondq.tengri.TengriReturnsPlugin\n"), source);
  }

  @Test
  void jh_d31_the_optional_style_gives_an_optional_of_the_interface() {
    String source = interfaceSource(YAML, OptionalStyle.OPTIONAL);
    assertTrue(source.contains("Medialy withModel(Model model);"), source);
    assertTrue(source.contains("java.util.Optional<Medialy> maybeModel(java.lang.String name);"), source);
  }

  @Test
  void jh_d31_an_interface_with_no_plugin_result_has_no_annotation() {
    String source = interfaceSource(yamlWith("  m:\n    returns: text\n"), OptionalStyle.NULL);
    assertFalse(source.contains("TengriReturnsPlugin"), source);
  }

  @Test
  void jh_d31_the_generated_interface_compiles_and_is_marked(@TempDir Path out) throws Exception {
    for (OptionalStyle style : OptionalStyle.values()) {
      Path folder = out.resolve(style.name());
      java.nio.file.Files.createDirectories(folder);
      ClassLoader loader = compile(generate(YAML, style), folder);
      Class<?> type = loader.loadClass("com.acme.media.Medialy");
      assertTrue(type.isAnnotationPresent(TengriReturnsPlugin.class));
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
