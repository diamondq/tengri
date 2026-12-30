package com.diamondq.tengri.schema.generator.capabilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.Constructor;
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
 * ES-D5: a capability is a name with a boolean, an integer, text or a list of text, and its typed form is generated.
 */
class CapabilitiesTest {

  private static final String ALL = """
    namespace: com.acme
    contract: Store
    capabilities:
      secure: bool
      maxItems: int
      region: text
      formats: "[text]"
    """;

  private static GeneratedFile form(String yaml) {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.store");
    return files.stream().filter(f -> f.path().endsWith("Capabilities.java")).findFirst().orElseThrow();
  }

  private static SchemaException refused(String yaml) {
    return assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(yaml), "com.acme"));
  }

  @Test
  void es_d5_each_of_the_four_types_is_read() {
    var capabilities = SchemaReader.read(ALL).capabilities();
    assertEquals(List.of(CapabilityType.BOOL, CapabilityType.INT, CapabilityType.TEXT, CapabilityType.TEXT_LIST),
      capabilities.stream().map(Capabilities::typeOf).toList());
  }

  @Test
  void es_d5_each_of_the_four_types_is_generated() {
    GeneratedFile file = form(ALL);
    assertEquals("com/acme/store/StoreCapabilities.java", file.path());
    // JH-D27: a capability value is never null, so it carries no annotation
    assertFalse(file.content().contains("Nullable"), file.content());
    assertTrue(file.content().contains("public record StoreCapabilities(boolean secure, long maxItems, "
      + "java.lang.String region, java.util.List<java.lang.String> formats)"), file.content());
  }

  @Test
  void es_d5_schema_without_capabilities_generates_no_typed_form() {
    assertEquals(List.of("com/acme/package-info.java"), JavaGenerator.generate(SchemaReader.read("namespace: com.acme\ncontract: Store\n"),
      "com.acme").stream().map(GeneratedFile::path).toList());
    assertNull(Capabilities.generate(SchemaReader.read("namespace: com.acme\ncontract: Store\n"), "com.acme"));
  }

  @Test
  void es_d5_typed_form_compiles_and_values_compare(@TempDir Path out) throws Exception {
    GeneratedFile file = form(ALL);
    JavaFileObject unit = new SimpleJavaFileObject(URI.create("string:///" + file.path()),
      JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return file.content();
      }
    };
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString()), null, List.of(unit))
      .call());
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Constructor<?> constructor = loader.loadClass("com.acme.store.StoreCapabilities").getConstructors()[0];
      List<String> mutable = new ArrayList<>(List.of("json"));
      Object a = constructor.newInstance(true, 10L, "eu", mutable);
      mutable.add("xml");
      Object b = constructor.newInstance(true, 10L, "eu", List.of("json"));
      Object c = constructor.newInstance(true, 11L, "eu", List.of("json"));
      assertEquals(a, b);
      assertNotEquals(a, c);
    }
  }

  @Test
  void es_d5_capability_of_another_type_is_refused() {
    for (String type : List.of("float", "bytes", "file", "\"[int]\"", "\"text??\"", "\"[text]?\"", "\"{text: text}\"", "\"[[text]]\"", "Color",
      "\"int | text\"", "\"Box<int>\"", "boolean", "string")) {
      SchemaException e = refused("namespace: com.acme\ncontract: Store\ncapabilities:\n  maxItems: " + type + "\n");
      assertTrue(e.getMessage().contains("ES-D5"), type + ": " + e.getMessage());
      assertEquals(4, e.position().line(), type);
    }
  }

  @Test
  void es_d5_capability_names_are_checked() {
    assertTrue(refused("namespace: com.acme\ncontract: Store\ncapabilities:\n  Max_Items: int\n").getMessage().contains("capability"));
    assertTrue(refused("namespace: com.acme\ncontract: Store\ncapabilities:\n  class: int\n").getMessage().contains("capability"));
    assertTrue(refused("namespace: com.acme\ncontract: Store\ncapabilities:\n  hashCode: int\n").getMessage().contains("Object"));
  }

  @Test
  void es_d5_typed_form_name_may_not_be_declared_as_a_type() {
    assertTrue(refused("namespace: com.acme\ncontract: Store\ntypes:\n  StoreCapabilities: {enum: [a]}\ncapabilities:\n  x: int\n")
      .getMessage().contains("typed form"));
  }
}
