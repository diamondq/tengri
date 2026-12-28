package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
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
 * ES-D24, EO-D25: the changes of the plugin shim interface in tengri-interfaces: the rule of CapabilityValue, the
 * optional parentInstanceId of PluginInstance, and the error NotRestartable.
 */
class PluginShimChangesTest {

  private static final String PACKAGE = "com.acme.shimchanges";

  private static Schema read() throws IOException {
    try (InputStream in = PluginShimChangesTest.class.getResourceAsStream("/schemas/PluginShim.yaml")) {
      assertTrue(in != null, "missing schema PluginShim in tengri-interfaces (JH-D15)");
      return SchemaReader.read(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  private static RecordDecl record(Schema schema, String name) {
    return (RecordDecl) schema.types().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
  }

  private static ClassLoader compile(Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(read(), PACKAGE,
      new GeneratorOptions(OptionalStyle.NULL, PackageInfo.AUTO));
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
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, PluginShimChangesTest.class.getClassLoader());
  }

  private static Object value(ClassLoader loader, Object flag, Object number, Object text, Object texts)
    throws Exception {
    Class<?> type = loader.loadClass(PACKAGE + ".CapabilityValue");
    return type.getDeclaredConstructor(Boolean.class, Long.class, String.class, List.class)
      .newInstance(flag, number, text, texts);
  }

  private static void refused(ThrowingCall call) {
    InvocationTargetException e = assertThrows(InvocationTargetException.class, call::run);
    assertInstanceOf(TengriInvalidCallException.class, e.getCause());
    assertTrue(e.getCause().getMessage().contains("exactlyOne"), e.getCause().getMessage());
  }

  private interface ThrowingCall {
    void run() throws Exception;
  }

  @Test
  void es_d24_capability_value_has_the_rule_exactly_one() throws IOException {
    RecordDecl value = record(read(), "CapabilityValue");
    assertEquals(List.of("flag", "number", "text", "texts"), value.fields().stream().map(FieldDecl::name).toList());
    assertEquals(1, value.rules().size());
    assertEquals("exactlyOne", value.rules().get(0).name());
    assertEquals("[has(flag), has(number), has(text), has(texts)].filter(x, x).size() == 1",
      value.rules().get(0).expression());
  }

  @Test
  void es_d24_one_field_is_valid_and_two_or_none_raise_the_invalid_call_error(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(out);
    assertDoesNotThrow(() -> value(loader, true, null, null, null));
    assertDoesNotThrow(() -> value(loader, null, 3L, null, null));
    assertDoesNotThrow(() -> value(loader, null, null, "a", null));
    assertDoesNotThrow(() -> value(loader, null, null, null, List.of("a", "b")));
    refused(() -> value(loader, null, null, null, null));
    refused(() -> value(loader, true, 3L, null, null));
    refused(() -> value(loader, null, null, "a", List.of("a")));
    refused(() -> value(loader, true, 3L, "a", List.of("a")));
  }

  @Test
  void eo_d25_a_plugin_instance_has_an_optional_parent_instance_id() throws IOException {
    RecordDecl instance = record(read(), "PluginInstance");
    FieldDecl parent = instance.fields().get(instance.fields().size() - 1);
    assertEquals("parentInstanceId", parent.name());
    assertEquals("text?", parent.type());
  }

  @Test
  void eo_d25_restart_and_reconfigure_list_not_restartable_with_the_instance_id() throws IOException {
    Schema schema = read();
    ErrorDecl error = schema.errors().stream().filter(e -> e.name().equals("NotRestartable")).findFirst().orElseThrow();
    assertEquals(List.of("instanceId"), error.fields().stream().map(FieldDecl::name).toList());
    for (MethodDecl m : schema.methods())
      assertEquals(m.name().equals("restart") || m.name().equals("reconfigure"), m.errors().contains("NotRestartable"),
        m.name());
  }

  @Test
  void eo_d25_the_not_restartable_exception_is_generated(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(out);
    Class<?> type = loader.loadClass(PACKAGE + ".NotRestartableException");
    assertTrue(Exception.class.isAssignableFrom(type));
    assertTrue(loader.loadClass(PACKAGE + ".PluginInstance").getRecordComponents().length == 4);
  }
}
