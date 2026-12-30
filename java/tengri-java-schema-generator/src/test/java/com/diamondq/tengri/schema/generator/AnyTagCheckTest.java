package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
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
 * JH-D35: a generated error checks the tag of its any fields, and the rules of an outer record see the any of a nested
 * record as the pair of type and value.
 */
class AnyTagCheckTest {

  private static final String YAML = """
    namespace: com.acme
    contract: Tags
    types:
      Inner:
        record:
          v: any
      Outer:
        record:
          inner: Inner
          inners: "[Inner]"
        rules:
          - innerIsInt: "inner.v.type == 'int' && inner.v.value > 3"
          - allText: "inners.all(i, i.v.type == 'text')"
    errors:
      Broken:
        checked: false
        message: broken
        fields: {what: any, list: "[any]", plain: text}
      MoreBroken:
        extends: Broken
        checked: false
        message: more
        fields: {extra: "any?"}
    """;

  private static ClassLoader load(Path out) throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.tags"))
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString(), "-cp",
      System.getProperty("java.class.path")), null, units).call(), "the generated source compiles");
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, AnyTagCheckTest.class.getClassLoader());
  }

  private static Object make(ClassLoader loader, String name, Object... args) throws Exception {
    return loader.loadClass("com.acme.tags." + name).getDeclaredConstructors()[0].newInstance(args);
  }

  private static Object makeError(ClassLoader loader, String name, Object... args) throws Exception {
    // the public constructor with the fields only is the first one with that many parameters
    for (var constructor : loader.loadClass("com.acme.tags." + name).getConstructors())
      if (constructor.getParameterCount() == args.length)
        return constructor.newInstance(args);
    throw new IllegalStateException("no constructor");
  }

  private static TengriInvalidCallException refused(Callable call) {
    InvocationTargetException e = assertThrows(InvocationTargetException.class, call::run);
    return assertInstanceOf(TengriInvalidCallException.class, e.getCause());
  }

  private interface Callable {
    void run() throws Exception;
  }

  @Test
  void jh_d35_an_error_with_a_bad_any_raises_the_invalid_call_error(@TempDir Path out) throws Exception {
    ClassLoader loader = load(out);
    assertDoesNotThrow(() -> makeError(loader, "BrokenException", 1L, List.of("a", 2L), "p"));
    refused(() -> makeError(loader, "BrokenException", 1, List.of(), "p"));
    refused(() -> makeError(loader, "BrokenException", null, List.of(), "p"));
    TengriInvalidCallException e = refused(() -> makeError(loader, "BrokenException", 1L, List.of(1), "p"));
    assertTrue(e.getMessage().contains("java.lang.Integer"), e.getMessage());
  }

  @Test
  void jh_d35_an_error_that_extends_another_checks_the_fields_of_each(@TempDir Path out) throws Exception {
    ClassLoader loader = load(out);
    assertDoesNotThrow(() -> makeError(loader, "MoreBrokenException", 1L, List.of(), "p", null));
    assertDoesNotThrow(() -> makeError(loader, "MoreBrokenException", 1L, List.of(), "p", "x"));
    refused(() -> makeError(loader, "MoreBrokenException", 1L, List.of(), "p", 2));
    refused(() -> makeError(loader, "MoreBrokenException", 1, List.of(), "p", "x"));
  }

  @Test
  void jh_d35_the_rules_of_an_outer_record_see_the_any_of_a_nested_record_as_a_pair(@TempDir Path out)
    throws Exception {
    ClassLoader loader = load(out);
    Object four = make(loader, "Inner", 4L);
    Object two = make(loader, "Inner", 2L);
    Object text = make(loader, "Inner", "a");
    assertDoesNotThrow(() -> make(loader, "Outer", four, List.of(text)));
    TengriInvalidCallException e = refused(() -> make(loader, "Outer", two, List.of(text)));
    assertTrue(e.getMessage().contains("innerIsInt"), e.getMessage());
    e = refused(() -> make(loader, "Outer", text, List.of(text)));
    assertTrue(e.getMessage().contains("innerIsInt"), e.getMessage());
    e = refused(() -> make(loader, "Outer", four, List.of(four)));
    assertTrue(e.getMessage().contains("allText"), e.getMessage());
    // the nested record itself refuses a bad any
    refused(() -> make(loader, "Inner", 4));
    assertTrue(Map.of().isEmpty());
  }
}
