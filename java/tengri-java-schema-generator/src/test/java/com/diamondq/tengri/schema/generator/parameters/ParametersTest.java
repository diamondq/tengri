package com.diamondq.tengri.schema.generator.parameters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.Contract;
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
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D7: a method has named parameters in a fixed order; a parameter may be optional, and is then null when absent;
 * the schema has no default values.
 */
class ParametersTest {

  private static final String YAML = """
    namespace: com.acme
    contract: Store
    types:
      Point: {record: {x: int}}
    errors:
      NotFound: {checked: true, message: gone}
    methods:
      find:
        params:
          - {name: id, type: text}
          - {name: limit, type: int, optional: true}
          - {name: point, type: Point}
          - {name: flag, type: bool, optional: true}
          - {name: tags, type: "[text]", optional: true}
        returns: Point
        errors: [NotFound]
      ping: {}
    """;

  private static SchemaException refused(String yaml) {
    return assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.store"));
  }

  private static String store(List<GeneratedFile> files) {
    return files.stream().filter(f -> f.path().equals("com/acme/store/Store.java")).findFirst().orElseThrow().content();
  }

  @Test
  void es_d7_the_parameters_are_generated_in_the_declared_order() {
    String source = store(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store"));
    assertTrue(source.contains("Point find(java.lang.String id, java.lang.@org.jspecify.annotations.Nullable Long limit, "
      + "Point point, java.lang.@org.jspecify.annotations.Nullable Boolean flag, "
      + "java.util.@org.jspecify.annotations.Nullable List<java.lang.String> tags) "
      + "throws com.acme.store.NotFoundException;"),
      source);
    assertTrue(source.contains("void ping();"), source);
  }

  @Test
  void es_d7_an_optional_parameter_is_boxed_so_it_is_null_when_absent(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store");
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    Boolean ok = compiler.getTask(null, null, null, List.of("-d", out.toString()), null, units).call();
    assertTrue(ok);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Method find = loader.loadClass("com.acme.store.Store").getMethod("find", String.class, Long.class,
        loader.loadClass("com.acme.store.Point"), Boolean.class, List.class);
      assertEquals(5, find.getParameterCount());
      assertTrue(!find.getParameterTypes()[1].isPrimitive() && !find.getParameterTypes()[3].isPrimitive());
      assertTrue(find.getParameterTypes()[0].equals(String.class) && find.getParameterTypes()[2].getSimpleName()
        .equals("Point"));
    }
  }

  @Test
  void es_d7_a_required_parameter_keeps_its_primitive_type() {
    String yaml = "namespace: com.acme\ncontract: Store\nmethods:\n  m:\n    params:\n      - {name: a, type: int}\n"
      + "      - {name: b, type: bool}\n    returns: float\n";
    assertTrue(store(JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.store"))
      .contains("double m(long a, boolean b);"));
  }

  @Test
  void es_d7_a_default_value_is_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Store\nmethods:\n  m:\n    params:\n"
      + "      - {name: a, type: int, optional: true, default: 3}\n");
    assertTrue(e.getMessage().contains("ES-D7") && e.getMessage().contains("default"), e.getMessage());
    assertEquals(6, e.position().line());
  }

  @Test
  void es_d7_a_repeated_parameter_name_is_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Store\nmethods:\n  m:\n    params:\n      - {name: a, type: int}\n"
      + "      - {name: a, type: text}\n");
    assertTrue(e.getMessage().contains("'a'") && e.getMessage().contains("ES-D7"), e.getMessage());
  }

  @Test
  void es_d7_a_method_named_like_a_method_of_object_is_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Store\nmethods:\n  hashCode: {}\n");
    assertTrue(e.getMessage().contains("hashCode"), e.getMessage());
  }

  @Test
  void es_d7_a_type_named_like_the_contract_is_refused_when_it_has_methods() {
    SchemaException e = refused("namespace: com.acme\ncontract: Store\ntypes:\n  Store: {enum: [a]}\nmethods:\n  m: {}\n");
    assertTrue(e.getMessage().contains("Store") && e.getMessage().contains("ES-D7"), e.getMessage());
  }

  @Test
  void jh_d20_the_generated_contract_carries_the_contract_id_in_the_source() {
    String source = store(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store"));
    assertTrue(source.contains("@com.diamondq.tengri.Contract(\"com.acme.store.Store\")\npublic interface Store {"), source);
  }

  @Test
  void jh_d20_the_generated_contract_has_the_annotation_with_its_id_at_run_time(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store");
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-d", out.toString()), null, units).call());
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()},
      ParametersTest.class.getClassLoader())) {
      Class<?> store = loader.loadClass("com.acme.store.Store");
      Contract annotation = store.getAnnotation(Contract.class);
      assertEquals("com.acme.store.Store", annotation.value());
    }
  }

  @Test
  void es_d7_no_contract_is_generated_without_methods() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read("namespace: com.acme\ncontract: Store\n"), "com.acme.store");
    assertEquals(List.of("com/acme/store/package-info.java"), files.stream().map(GeneratedFile::path).toList());
  }
}
