package com.diamondq.tengri.schema.generator.parameters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ContractMethod;
import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D19 and JH-D30: a method may have an {@code as:}, the Java method is named by it, and each generated method
 * carries {@code @ContractMethod} with its schema name.
 */
class OverloadsTest {

  private static final String SPEECH = """
    namespace: com.acme
    contract: Speech
    types:
      Request: {record: {text: text}}
    methods:
      renderWithVoice:
        as: render
        params:
          - {name: text, type: text}
          - {name: voice, type: text}
        returns: bytes
      renderRequest:
        as: render
        params:
          - {name: request, type: Request}
        returns: bytes
      plain: {}
    """;

  private static SchemaException refused(String yaml) {
    return assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.speech"));
  }

  private static Class<?> compile(String yaml, Path out) throws Exception {
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.speech"))
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-d", out.toString()), null, units).call());
    URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, OverloadsTest.class.getClassLoader());
    return loader.loadClass("com.acme.speech.Speech");
  }

  @Test
  void es_d19_two_overloads_are_two_java_methods_with_distinct_schema_names(@TempDir Path out) throws Exception {
    Class<?> speech = compile(SPEECH, out);
    Method[] renders = Arrays.stream(speech.getMethods()).filter(m -> m.getName().equals("render"))
      .toArray(Method[]::new);
    assertEquals(2, renders.length);
    List<String> schemaNames = Arrays.stream(renders).map(m -> m.getAnnotation(ContractMethod.class).value()).sorted()
      .toList();
    assertEquals(List.of("renderRequest", "renderWithVoice"), schemaNames);
  }

  @Test
  void jh_d30_every_generated_method_has_the_annotation_with_its_schema_name(@TempDir Path out) throws Exception {
    Class<?> speech = compile(SPEECH, out);
    for (Method method : speech.getDeclaredMethods())
      assertTrue(method.isAnnotationPresent(ContractMethod.class), method.toString());
    Method plain = speech.getMethod("plain");
    assertEquals("plain", plain.getAnnotation(ContractMethod.class).value());
    assertEquals(3, speech.getDeclaredMethods().length);
  }

  @Test
  void es_d19_a_method_with_no_as_presents_its_own_name() {
    var schema = SchemaReader.read(SPEECH);
    assertNull(schema.methods().get(2).as());
    assertEquals("plain", schema.methods().get(2).presentedName());
    assertEquals("render", schema.methods().get(0).presentedName());
  }

  @Test
  void es_d19_the_as_follows_the_naming_rule() {
    SchemaException e = refused("namespace: com.acme\ncontract: Speech\nmethods:\n  a:\n    as: Render\n");
    assertTrue(e.getMessage().contains("as") && e.getMessage().contains("case style"), e.getMessage());
    e = refused("namespace: com.acme\ncontract: Speech\nmethods:\n  a:\n    as: class\n");
    assertTrue(e.getMessage().contains("reserved word"), e.getMessage());
  }

  @Test
  void es_d19_a_method_name_that_is_the_as_of_another_method_is_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Speech\nmethods:\n  render: {}\n  other:\n    as: render\n"
      + "    params: [{name: a, type: int}]\n");
    assertTrue(e.getMessage().contains("ES-D19") && e.getMessage().contains("render"), e.getMessage());
  }

  @Test
  void es_d19_methods_that_share_an_as_with_the_same_parameter_types_are_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Speech\nmethods:\n  a:\n    as: render\n"
      + "    params: [{name: x, type: text}]\n  b:\n    as: render\n    params: [{name: y, type: text}]\n");
    assertTrue(e.getMessage().contains("ES-D19") && e.getMessage().contains("do not differ"), e.getMessage());
  }

  @Test
  void jh_d30_overloads_with_the_same_erasure_are_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Speech\ntypes:\n  A: {enum: [x]}\n  B: {enum: [y]}\nmethods:\n  a:\n"
      + "    as: render\n    params: [{name: x, type: \"[A]\"}]\n  b:\n    as: render\n"
      + "    params: [{name: y, type: \"[B]\"}]\n");
    assertTrue(e.getMessage().contains("JH-D30") && e.getMessage().contains("erasure"), e.getMessage());
  }

  @Test
  void jh_d30_a_java_name_that_is_a_method_of_object_is_refused_through_as() {
    SchemaException e = refused("namespace: com.acme\ncontract: Speech\nmethods:\n  a:\n    as: hashCode\n");
    assertTrue(e.getMessage().contains("hashCode"), e.getMessage());
  }
}
