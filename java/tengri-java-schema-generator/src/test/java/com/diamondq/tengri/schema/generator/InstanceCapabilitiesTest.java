package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D28 and JH-D43: the refusal of the key instanceCapabilities, no capabilities method, and the values of the typed
 * record.
 */
class InstanceCapabilitiesTest {

  private static final String YAML = """
    namespace: com.acme
    contract: Speech
    types:
      Repeatability: {enum: [none, once, always]}
      Lang: {enum: [en, fr]}
    capabilities:
      repeatable: Repeatability
      langs: "[Lang]"
      secure: bool
      limit: int
      name: text
      tags: "[text]"
    methods:
      speak:
        params: [{name: text, type: text}]
        returns: text
    """;

  private static String file(List<GeneratedFile> files, String name) {
    return files.stream().filter(f -> f.path().endsWith("/" + name)).findFirst().orElseThrow().content();
  }

  private static URLClassLoader compile(List<GeneratedFile> files, Path out) throws Exception {
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile f : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + f.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return f.content();
        }
      });
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null,
      List.of("-proc:none", "-d", out.toString(), "-cp", System.getProperty("java.class.path")), null, units).call());
    return new URLClassLoader(new URL[] {out.toUri().toURL()}, InstanceCapabilitiesTest.class.getClassLoader());
  }

  @Test
  void es_d28_the_key_instance_capabilities_is_refused_as_an_unknown_key() {
    for (String value : List.of("true", "false")) {
      SchemaException e = assertThrows(SchemaException.class,
        () -> SchemaReader.read(YAML.replace("methods:", "instanceCapabilities: " + value + "\nmethods:")));
      assertTrue(e.getMessage().contains("instanceCapabilities"), e.getMessage());
      assertEquals(13, e.position().line());
    }
    assertThrows(SchemaException.class, () -> SchemaReader.read("namespace: com.acme\ncontract: A\ninstanceCapabilities: true\n"));
  }

  @Test
  void es_d28_the_name_capabilities_is_not_reserved_for_a_method() {
    String source = file(JavaGenerator.generate(SchemaReader.read("namespace: com.acme\ncontract: A\nmethods:\n  capabilities: {}\n"),
      "com.acme"), "A.java");
    assertTrue(source.contains("capabilities()"), source);
  }

  @Test
  void jh_d43_contract_with_capabilities_has_the_record_and_no_method() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech");
    assertFalse(file(files, "Speech.java").contains("capabilities("), file(files, "Speech.java"));
    assertTrue(file(files, "SpeechCapabilities.java").contains("toValues"));
    assertTrue(file(files, "SpeechCapabilities.java").contains("fromValues"));
    assertTrue(file(files, "SpeechCapabilities.java").contains("TYPES"));
  }

  @Test
  void jh_d43_contract_with_capabilities_and_no_method_has_the_record_and_no_interface() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader
      .read("namespace: com.acme\ncontract: A\ncapabilities:\n  a: bool\n"), "com.acme");
    assertTrue(files.stream().anyMatch(f -> f.path().endsWith("/ACapabilities.java")));
    assertFalse(files.stream().anyMatch(f -> f.path().endsWith("/A.java")));
  }

  @Test
  void jh_d43_the_generated_sources_compile_with_the_record_and_no_method(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = compile(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech"), out)) {
      Class<?> speech = loader.loadClass("com.acme.speech.Speech");
      for (Method method : speech.getMethods())
        assertFalse(method.getName().equals("capabilities"), method.toString());
    }
  }

  private static Object described(ClassLoader loader) throws Exception {
    Class<?> caps = loader.loadClass("com.acme.speech.SpeechCapabilities");
    Class<?> repeat = loader.loadClass("com.acme.speech.Repeatability");
    Class<?> lang = loader.loadClass("com.acme.speech.Lang");
    return caps.getConstructors()[0].newInstance(repeat.getEnumConstants()[1],
      List.of(lang.getEnumConstants()[0], lang.getEnumConstants()[1]), true, 5L, "x", List.of("a", "b"));
  }

  @Test
  void jh_d43_round_trip_of_to_values_and_from_values(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = compile(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech"), out)) {
      Class<?> caps = loader.loadClass("com.acme.speech.SpeechCapabilities");
      Object described = described(loader);
      @SuppressWarnings("unchecked")
      Map<String, CapabilityValue> values = (Map<String, CapabilityValue>) caps.getMethod("toValues")
        .invoke(described);
      assertEquals(new CapabilityValue(null, null, "once", null), values.get("repeatable"));
      assertEquals(new CapabilityValue(null, null, null, List.of("en", "fr")), values.get("langs"));
      assertEquals(new CapabilityValue(true, null, null, null), values.get("secure"));
      assertEquals(new CapabilityValue(null, 5L, null, null), values.get("limit"));
      assertEquals(new CapabilityValue(null, null, "x", null), values.get("name"));
      assertEquals(new CapabilityValue(null, null, null, List.of("a", "b")), values.get("tags"));
      assertEquals(described, caps.getMethod("fromValues", Map.class).invoke(null, values));
      // a name that the contract does not declare, such as componentId, is ignored
      Map<String, CapabilityValue> more = new HashMap<>(values);
      more.put("componentId", new CapabilityValue(null, null, "p", null));
      assertEquals(described, caps.getMethod("fromValues", Map.class).invoke(null, more));
    }
  }

  @Test
  void jh_d43_types_maps_a_name_to_its_type(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = compile(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech"), out)) {
      Object types = loader.loadClass("com.acme.speech.SpeechCapabilities").getField("TYPES").get(null);
      assertEquals(Map.of("repeatable", "Repeatability", "langs", "[Lang]", "secure", "bool", "limit", "int", "name",
        "text", "tags", "[text]"), types);
    }
  }

  private static String failure(Class<?> caps, Map<String, CapabilityValue> values) throws Exception {
    InvocationTargetException e = assertThrows(InvocationTargetException.class,
      () -> caps.getMethod("fromValues", Map.class).invoke(null, values));
    assertTrue(e.getCause() instanceof TengriInvalidCallException, String.valueOf(e.getCause()));
    return e.getCause().getMessage();
  }

  @Test
  void jh_d43_a_wrong_value_raises_the_invalid_call_error(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = compile(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech"), out)) {
      Class<?> caps = loader.loadClass("com.acme.speech.SpeechCapabilities");
      @SuppressWarnings("unchecked")
      Map<String, CapabilityValue> good = (Map<String, CapabilityValue>) caps.getMethod("toValues")
        .invoke(described(loader));
      // an enum name that the enum does not have, alone and in a list
      Map<String, CapabilityValue> bad = new HashMap<>(good);
      bad.put("repeatable", new CapabilityValue(null, null, "sometimes", null));
      String message = failure(caps, bad);
      assertTrue(message.contains("'sometimes'") && message.contains("Repeatability"), message);
      bad.put("repeatable", good.get("repeatable"));
      bad.put("langs", new CapabilityValue(null, null, null, List.of("en", "de")));
      assertTrue(failure(caps, bad).contains("'de'"));
      // the name of an enum value is case sensitive
      bad.put("langs", good.get("langs"));
      bad.put("repeatable", new CapabilityValue(null, null, "Once", null));
      failure(caps, bad);
      // a value of the wrong type, one with two fields set, one that is missing, and a null element
      for (String[] change : new String[][] {{"secure", "text"}, {"limit", "bool"}, {"name", "texts"}}) {
        bad = new HashMap<>(good);
        bad.put(change[0], switch (change[1]) {
          case "text" -> new CapabilityValue(null, null, "t", null);
          case "bool" -> new CapabilityValue(true, null, null, null);
          default -> new CapabilityValue(null, null, null, List.of("t"));
        });
        assertTrue(failure(caps, bad).contains("'" + change[0] + "'"));
      }
      // a value with two fields set is refused by the rule of CapabilityValue itself (ES-D24), before the record sees it
      assertThrows(TengriInvalidCallException.class, () -> new CapabilityValue(true, 1L, null, null));
      bad = new HashMap<>(good);
      bad.remove("limit");
      assertTrue(failure(caps, bad).contains("missing"));
      bad = new HashMap<>(good);
      bad.put("tags", new CapabilityValue(null, null, null, java.util.Arrays.asList("a", null)));
      failure(caps, bad);
      failure(caps, null);
    }
  }
}
