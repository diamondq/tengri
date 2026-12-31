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
 * ES-D24, EO-D35, ES-D36: the changes of the shim contract in tengri-schemas: the rule of CapabilityValue, the
 * InstanceRef with no parent, the error NotRestartable and the config entry kind instance.
 */
class ShimChangesTest {

  private static final String PACKAGE = "com.acme.shimchanges";

  private static Schema read() throws IOException {
    return TengriSchemas.read("Shim");
  }

  private static RecordDecl record(Schema schema, String name) {
    return (RecordDecl) schema.types().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
  }

  private static ClassLoader compile(Path out) throws Exception {
    List<GeneratedFile> files = TengriSchemas.generate("Shim", PACKAGE,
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
    return new URLClassLoader(new java.net.URL[] {out.toUri().toURL()}, ShimChangesTest.class.getClassLoader());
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
  void eo_d35_an_instance_has_no_parent_instance_id() throws IOException {
    RecordDecl instance = record(read(), "InstanceRef");
    assertEquals(List.of("instanceId", "component", "capabilities"),
      instance.fields().stream().map(FieldDecl::name).toList());
  }

  @Test
  void es_d36_a_config_entry_may_be_a_component_reference() throws Exception {
    Schema common = TengriSchemas.read("Common");
    com.diamondq.tengri.schema.generator.model.EnumDecl kind = (com.diamondq.tengri.schema.generator.model.EnumDecl) common
      .types().stream().filter(t -> t.name().equals("ConfigEntryKind")).findFirst().orElseThrow();
    assertEquals(List.of("flag", "number", "text", "texts", "instance", "decimal"), kind.values());
    FieldDecl contract = record(common, "ConfigEntryDescription").fields().stream()
      .filter(f -> f.name().equals("contractId")).findFirst().orElseThrow();
    assertEquals("text?", contract.type());
  }

  @Test
  void es_d37_a_config_entry_has_an_optional_filter_and_an_optional_shared_flag() throws Exception {
    RecordDecl entry = record(TengriSchemas.read("Common"), "ConfigEntryDescription");
    FieldDecl filter = entry.fields().stream().filter(f -> f.name().equals("filter")).findFirst().orElseThrow();
    FieldDecl shared = entry.fields().stream().filter(f -> f.name().equals("shared")).findFirst().orElseThrow();
    assertEquals("text?", filter.type());
    assertEquals("bool?", shared.type());
  }

  @Test
  void es_d37_describe_may_raise_component_failed_and_discover_raises_the_checked_discover_failed() throws IOException {
    Schema schema = read();
    ErrorDecl error = schema.errors().stream().filter(e -> e.name().equals("DiscoverFailed")).findFirst().orElseThrow();
    assertTrue(error.checked());
    assertEquals(List.of("reason"), error.fields().stream().map(FieldDecl::name).toList());
    for (MethodDecl m : schema.methods()) {
      assertEquals(m.name().equals("discover"), m.errors().contains("DiscoverFailed"), m.name());
      if (m.name().equals("describe"))
        assertTrue(m.errors().contains("ComponentFailed"));
    }
  }

  @Test
  void es_d37_the_generated_shim_declares_the_two_errors(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(out);
    Class<?> shim = loader.loadClass(PACKAGE + ".Shim");
    Class<?> discoverFailed = loader.loadClass(PACKAGE + ".DiscoverFailedException");
    Class<?> componentFailed = loader.loadClass(PACKAGE + ".ComponentFailedException");
    assertTrue(Exception.class.isAssignableFrom(discoverFailed) && !RuntimeException.class.isAssignableFrom(discoverFailed));
    assertTrue(List.of(shim.getMethod("discover", String.class).getExceptionTypes()).contains(discoverFailed));
    assertTrue(List.of(shim.getMethod("describe", loader.loadClass(PACKAGE + ".ComponentRef")).getExceptionTypes())
      .contains(componentFailed));
  }

  @Test
  void eo_d35_restart_and_reconfigure_list_not_restartable_with_the_instance_id() throws IOException {
    Schema schema = read();
    ErrorDecl error = schema.errors().stream().filter(e -> e.name().equals("NotRestartable")).findFirst().orElseThrow();
    assertEquals(List.of("instanceId"), error.fields().stream().map(FieldDecl::name).toList());
    for (MethodDecl m : schema.methods())
      assertEquals(m.name().equals("restart") || m.name().equals("reconfigure"), m.errors().contains("NotRestartable"),
        m.name());
  }

  @Test
  void eo_d35_the_not_restartable_exception_is_generated(@TempDir Path out) throws Exception {
    ClassLoader loader = compile(out);
    Class<?> type = loader.loadClass(PACKAGE + ".NotRestartableException");
    assertTrue(Exception.class.isAssignableFrom(type));
    assertTrue(loader.loadClass(PACKAGE + ".InstanceRef").getRecordComponents().length == 3);
  }
}
