package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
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
 * ES-D18 and JH-D29: the instanceCapabilities flag, the capabilities(described) method and the values of the typed
 * record.
 */
class InstanceCapabilitiesTest {

  private static final String YAML = """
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
    instanceCapabilities: true
    methods:
      speak:
        params: [{name: text, type: text}]
        returns: text
    """;

  private static String file(List<GeneratedFile> files, String name) {
    return files.stream().filter(f -> f.path().endsWith("/" + name)).findFirst().orElseThrow().content();
  }

  private static SchemaException refused(String yaml) {
    return assertThrows(SchemaException.class, () -> JavaGenerator.generate(SchemaReader.read(yaml), "com.acme"));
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
  void es_d18_flag_is_read() {
    assertTrue(SchemaReader.read(YAML).instanceCapabilities());
    assertFalse(SchemaReader.read(YAML.replace("instanceCapabilities: true", "instanceCapabilities: false"))
      .instanceCapabilities());
    assertFalse(SchemaReader.read(YAML.replace("instanceCapabilities: true\n", "")).instanceCapabilities());
  }

  @Test
  void es_d18_flag_without_capabilities_or_not_a_boolean_is_refused() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("contract: A\ninstanceCapabilities: true\n"));
    assertTrue(e.getMessage().contains("ES-D18"), e.getMessage());
    assertEquals(2, e.position().line());
    assertThrows(SchemaException.class,
      () -> SchemaReader.read("contract: A\ncapabilities:\n  a: bool\ninstanceCapabilities: yes please\n"));
  }

  @Test
  void es_d18_the_name_capabilities_is_reserved() {
    for (String method : List.of("  capabilities: {}\n", "  other:\n    as: capabilities\n")) {
      int line = method.contains("as:") ? 7 : 6;
      SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader
        .read("contract: A\ncapabilities:\n  a: bool\ninstanceCapabilities: true\nmethods:\n" + method), method);
      assertTrue(e.getMessage().contains("ES-D18"), e.getMessage());
      assertEquals(line, e.position().line(), method);
    }
    // reserved with or without the flag
    assertThrows(SchemaException.class, () -> SchemaReader.read("contract: A\nmethods:\n  capabilities: {}\n"));
  }

  @Test
  void jh_d29_default_method_answers_null_and_carries_the_name() {
    String source = file(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech"), "Speech.java");
    assertTrue(source.contains("@com.diamondq.tengri.ContractMethod(\"capabilities\")\n  default "
      + "@org.jspecify.annotations.Nullable SpeechCapabilities capabilities(SpeechCapabilities described) {\n    return null;"),
      source);
  }

  @Test
  void jh_d29_default_method_with_the_optional_style_answers_empty() {
    String source = file(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech",
      new GeneratorOptions(OptionalStyle.OPTIONAL, GeneratorOptions.PackageInfo.AUTO)), "Speech.java");
    assertTrue(source.contains("default java.util.Optional<SpeechCapabilities> capabilities(SpeechCapabilities "
      + "described) {\n    return java.util.Optional.empty();"), source);
  }

  @Test
  void jh_d29_without_the_flag_there_is_no_method() {
    String source = file(JavaGenerator.generate(SchemaReader.read(YAML.replace("instanceCapabilities: true\n", "")),
      "com.acme.speech"), "Speech.java");
    assertFalse(source.contains("capabilities("), source);
  }

  @Test
  void jh_d29_contract_with_the_flag_and_no_method_is_generated() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader
      .read("contract: A\ncapabilities:\n  a: bool\ninstanceCapabilities: true\n"), "com.acme");
    assertTrue(file(files, "A.java").contains("default"));
  }

  @Test
  void jh_d29_component_that_leaves_the_method_alone_answers_null_and_one_can_override(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = compile(JavaGenerator.generate(SchemaReader.read(YAML), "com.acme.speech"), out)) {
      Class<?> speech = loader.loadClass("com.acme.speech.Speech");
      Class<?> caps = loader.loadClass("com.acme.speech.SpeechCapabilities");
      Object described = described(loader);
      // a proxy implements only speak, and the default method answers null
      Object component = Proxy.newProxyInstance(loader, new Class<?>[] {speech}, (proxy, method, args) -> {
        if (method.isDefault())
          return java.lang.invoke.MethodHandles.privateLookupIn(speech, java.lang.invoke.MethodHandles.lookup())
            .unreflectSpecial(method, speech).bindTo(proxy).invokeWithArguments(args);
        return "spoken";
      });
      assertNull(speech.getMethod("capabilities", caps).invoke(component, described));
      assertEquals("capabilities", speech.getMethod("capabilities", caps)
        .getAnnotation(com.diamondq.tengri.ContractMethod.class).value());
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
  void jh_d29_round_trip_of_to_values_and_from_values(@TempDir Path out) throws Exception {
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
  void jh_d29_types_maps_a_name_to_its_type(@TempDir Path out) throws Exception {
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
  void jh_d29_a_wrong_value_raises_the_invalid_call_error(@TempDir Path out) throws Exception {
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

  @Test
  void es_d18_flag_without_capabilities_in_a_built_model_is_refused() {
    com.diamondq.tengri.schema.generator.model.Schema built = new com.diamondq.tengri.schema.generator.model.Schema("A",
      List.of(), List.of(), List.of(), List.of(), true, new com.diamondq.tengri.schema.generator.model.Position(1, 1));
    SchemaException e = assertThrows(SchemaException.class, () -> JavaGenerator.generate(built, "com.acme"));
    assertTrue(e.getMessage().contains("ES-D18"), e.getMessage());
    assertTrue(refused("contract: A\nmethods:\n  m:\n    as: capabilities\n").getMessage().contains("ES-D18"));
  }
}
