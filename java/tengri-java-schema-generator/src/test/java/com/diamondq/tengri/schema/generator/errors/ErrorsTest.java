package com.diamondq.tengri.schema.generator.errors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.model.Schema;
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
 * ES-D4: an error has a name, a message and optional fields, a method lists the errors it may raise, and an error is
 * checked or unchecked.
 */
class ErrorsTest {

  private static final String YAML = """
    namespace: com.acme
    contract: Store
    types:
      Color: {enum: [red, green]}
    errors:
      NotFound:
        checked: true
        message: "No such item, \\"sorry\\"\\nbye"
        fields: {id: text, tags: "[Color]", note: "text?"}
      Busy:
        checked: false
        message: busy
    methods:
      find:
        errors: [NotFound, Busy, TengriError]
      ping: {}
    """;

  private static SchemaException refused(String yaml) {
    return assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(yaml), "com.acme"));
  }

  private static JavaFileObject unit(String path, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }

  private static void compile(List<GeneratedFile> files, List<JavaFileObject> extra, Path out) {
    List<JavaFileObject> units = new ArrayList<>(extra);
    files.forEach(f -> units.add(unit(f.path(), f.content())));
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString()), null, units).call(),
      "the generated source compiles");
  }

  @Test
  void es_d4_declared_error_generates_an_exception_with_its_fields(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store");
    GeneratedFile notFound = files.stream().filter(f -> f.path().equals("com/acme/store/NotFoundException.java"))
      .findFirst().orElseThrow();
    assertTrue(notFound.content().contains("public java.lang.String id()"), notFound.content());
    compile(files, List.of(), out);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Class<?> type = loader.loadClass("com.acme.store.NotFoundException");
      Object e = type.getConstructor(String.class, List.class, String.class).newInstance("a1", List.of(), null);
      assertEquals("No such item, \"sorry\"\nbye", ((Throwable) e).getMessage());
      assertEquals("a1", type.getMethod("id").invoke(e));
      assertEquals(List.of(), type.getMethod("tags").invoke(e));
      assertEquals(null, type.getMethod("note").invoke(e));
    }
  }

  @Test
  void es_d4_a_field_less_error_is_allowed(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store");
    compile(files, List.of(), out);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Object e = loader.loadClass("com.acme.store.BusyException").getConstructor().newInstance();
      assertEquals("busy", ((Throwable) e).getMessage());
    }
  }

  @Test
  void es_d4_the_attribute_chooses_a_checked_or_unchecked_exception(@TempDir Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.store");
    compile(files, List.of(), out);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Class<?> checked = loader.loadClass("com.acme.store.NotFoundException");
      Class<?> unchecked = loader.loadClass("com.acme.store.BusyException");
      assertEquals(Exception.class, checked.getSuperclass());
      assertFalse(RuntimeException.class.isAssignableFrom(checked));
      assertEquals(RuntimeException.class, unchecked.getSuperclass());
    }
  }

  @Test
  void es_d4_a_method_declares_the_errors_it_lists(@TempDir Path out) throws Exception {
    Schema schema = SchemaReader.read(YAML);
    List<GeneratedFile> files = JavaGenerator.generate(schema, "com.acme.store");
    var find = schema.methods().get(0);
    var ping = schema.methods().get(1);
    assertEquals(" throws com.acme.store.NotFoundException, com.acme.store.BusyException",
      Errors.throwsClause(schema, find, "com.acme.store"));
    assertEquals("", Errors.throwsClause(schema, ping, "com.acme.store"));
    // The generated interface Store (ES-D7) carries the throws clause.
    compile(files, List.of(), out);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Method method = loader.loadClass("com.acme.store.Store").getMethod("find");
      assertEquals(List.of("com.acme.store.NotFoundException", "com.acme.store.BusyException"),
        java.util.Arrays.stream(method.getExceptionTypes()).map(Class::getName).toList());
    }
  }

  @Test
  void es_d4_a_method_that_lists_an_unknown_error_is_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: Store\nmethods:\n  find:\n    errors: [Missing]\n");
    assertTrue(e.getMessage().contains("Missing") && e.getMessage().contains("ES-D4"), e.getMessage());
    assertEquals(5, e.position().line());
  }

  @Test
  void es_d4_a_method_that_lists_an_error_twice_is_refused() {
    String yaml = "namespace: com.acme\ncontract: Store\nerrors:\n  Busy: {checked: false, message: m}\nmethods:\n  find:\n"
      + "    errors: [Busy, Busy]\n";
    assertTrue(refused(yaml).getMessage().contains("more than once"));
  }

  @Test
  void es_d4_the_built_in_error_is_unchecked_and_needs_no_declaration() {
    assertEquals("java.lang.RuntimeException", Errors.BUILT_IN_JAVA_TYPE);
    assertTrue(RuntimeException.class.getName().equals(Errors.BUILT_IN_JAVA_TYPE));
    Schema schema = SchemaReader.read("namespace: com.acme\ncontract: Store\nmethods:\n  find:\n    errors: [TengriError]\n");
    // Only the generated interface Store (ES-D7) and the package-info: the built-in error has no class and adds no
    // throws clause.
    assertEquals(2, JavaGenerator.generate(schema, "com.acme").size());
    assertTrue(JavaGenerator.generate(schema, "com.acme").get(0).content().contains("void find();"));
    assertEquals("", Errors.throwsClause(schema, schema.methods().get(0), "com.acme"));
  }

  @Test
  void es_d4_the_built_in_error_name_cannot_be_declared() {
    assertTrue(refused("namespace: com.acme\ncontract: Store\nerrors:\n  TengriError: {checked: true, message: m}\n").getMessage()
      .contains("built-in"));
  }

  @Test
  void es_d4_an_error_without_checked_or_message_is_refused() {
    assertTrue(refused("namespace: com.acme\ncontract: Store\nerrors:\n  Busy: {message: m}\n").getMessage().contains("checked"));
    assertTrue(refused("namespace: com.acme\ncontract: Store\nerrors:\n  Busy: {checked: true}\n").getMessage().contains("message"));
  }

  @Test
  void es_d4_error_names_fields_and_types_are_checked() {
    assertTrue(refused("namespace: com.acme\ncontract: Store\nerrors:\n  busy: {checked: true, message: m}\n").getMessage()
      .contains("error name"));
    assertTrue(refused("namespace: com.acme\ncontract: Store\nerrors:\n  Busy: {checked: true, message: m, fields: {getMessage: text}}\n")
      .getMessage().contains("Throwable"));
    assertTrue(refused("namespace: com.acme\ncontract: Store\nerrors:\n  Busy: {checked: true, message: m, fields: {x: Nope}}\n")
      .getMessage().contains("Nope"));
    assertTrue(refused("namespace: com.acme\ncontract: Store\ntypes:\n  BusyException: {enum: [a]}\nerrors:\n"
      + "  Busy: {checked: true, message: m}\n").getMessage().contains("BusyException"));
  }
}
