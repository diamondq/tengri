package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.descriptor.Descriptor;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.shim.CapabilityValue;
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
import java.util.Optional;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D25 and ES-D26: the rules on the capabilities and the optional capability, in the reader, the type check and the
 * generated typed record.
 */
class CapabilityRulesTest {

  private static final String YAML = """
    namespace: com.acme
    contract: Voice
    types:
      Kind: {enum: [ipa, sampa]}
    capabilities:
      minAge: int
      maxAge: int
      pronunciationType: "Kind?"
      note: "text?"
      secure: "bool?"
      limit: "int?"
      tags: "[text]"
    capabilityRules:
      - ordered: "minAge <= maxAge"
      - pronunciationNeedsNote: "!has(pronunciationType) || has(note)"
    """;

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
    return new URLClassLoader(new URL[] {out.toUri().toURL()}, CapabilityRulesTest.class.getClassLoader());
  }

  private static Class<?> record(String yaml, OptionalStyle style, Path out) throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(yaml), "com.acme",
      new GeneratorOptions(style, PackageInfo.NEVER));
    return compile(files, out).loadClass("com.acme.VoiceCapabilities");
  }

  private static Map<String, CapabilityValue> values(long min, long max) {
    Map<String, CapabilityValue> values = new HashMap<>();
    values.put("minAge", new CapabilityValue(null, min, null, null));
    values.put("maxAge", new CapabilityValue(null, max, null, null));
    values.put("tags", new CapabilityValue(null, null, null, List.of()));
    return values;
  }

  private static Object fromValues(Class<?> record, Map<String, CapabilityValue> values) throws Exception {
    Method method = record.getMethod("fromValues", Map.class);
    try {
      return method.invoke(null, values);
    }
    catch (InvocationTargetException e) {
      if (e.getCause() instanceof Exception cause)
        throw cause;
      throw e;
    }
  }

  @Test
  void es_d25_the_rules_are_read_and_a_rule_on_two_capabilities_holds() {
    var schema = SchemaReader.read(YAML);
    assertEquals(2, schema.capabilityRules().size());
    assertEquals("ordered", schema.capabilityRules().get(0).name());
    assertEquals("minAge <= maxAge", schema.capabilityRules().get(0).expression());
    JavaGenerator.generate(schema, "com.acme");
  }

  @Test
  void es_d25_a_rule_with_has_on_an_optional_capability_is_accepted_and_has_is_not_needed_for_a_required_one() {
    JavaGenerator.generate(SchemaReader.read(YAML.replace("!has(pronunciationType) || has(note)",
      "!has(limit) || limit > 0")), "com.acme");
  }

  @Test
  void es_d25_an_unknown_name_is_refused_with_its_position() {
    SchemaException e = refused(YAML.replace("minAge <= maxAge", "minAge <= nobody"));
    assertTrue(e.getMessage().contains("ES-D25") && e.getMessage().contains("ordered"), e.getMessage());
    assertEquals(14, e.position().line());
  }

  @Test
  void es_d25_a_result_that_is_not_boolean_is_refused() {
    SchemaException e = refused(YAML.replace("minAge <= maxAge", "minAge + maxAge"));
    assertTrue(e.getMessage().contains("ES-D25"), e.getMessage());
  }

  @Test
  void es_d25_the_key_without_capabilities_is_refused() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\ncapabilityRules:\n  - r: \"true\"\n"));
    assertTrue(e.getMessage().contains("ES-D25"), e.getMessage());
    assertEquals(4, e.position().line());
  }

  @Test
  void es_d25_a_rule_name_used_twice_and_a_key_that_is_not_a_list_are_refused() {
    assertThrows(SchemaException.class, () -> SchemaReader.read(
      "namespace: com.acme\ncontract: A\ncapabilities:\n  a: bool\ncapabilityRules:\n  - r: \"a\"\n  - r: \"!a\"\n"));
    assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\ncapabilities:\n  a: bool\ncapabilityRules: \"a\"\n"));
  }

  @Test
  void es_d25_a_broken_rule_is_the_invalid_call_error_in_the_constructor_and_in_from_values(@TempDir Path out)
    throws Exception {
    Class<?> record = record(YAML, OptionalStyle.NULL, out);
    Object ok = fromValues(record, values(1, 5));
    assertInstanceOf(record, ok);
    TengriInvalidCallException e = assertThrows(TengriInvalidCallException.class, () -> fromValues(record, values(9, 5)));
    assertTrue(e.getMessage().contains("ordered"), e.getMessage());
    Object[] arguments = {9L, 5L, null, null, null, null, List.of()};
    InvocationTargetException wrapped = assertThrows(InvocationTargetException.class,
      () -> record.getConstructors()[0].newInstance(arguments));
    assertInstanceOf(TengriInvalidCallException.class, wrapped.getCause());
    assertTrue(wrapped.getCause().getMessage().contains("ordered"), wrapped.getCause().getMessage());
  }

  @Test
  void es_d25_has_tests_the_absence_of_an_optional_capability(@TempDir Path out) throws Exception {
    Class<?> record = record(YAML, OptionalStyle.NULL, out);
    Map<String, CapabilityValue> values = values(1, 5);
    values.put("pronunciationType", new CapabilityValue(null, null, "ipa", null));
    TengriInvalidCallException e = assertThrows(TengriInvalidCallException.class, () -> fromValues(record, values));
    assertTrue(e.getMessage().contains("pronunciationNeedsNote"), e.getMessage());
    values.put("note", new CapabilityValue(null, null, "x", null));
    fromValues(record, values);
  }

  @Test
  void es_d25_a_descriptor_that_breaks_a_rule_is_refused() {
    var schema = SchemaReader.read(YAML);
    Map<String, Object> good = new HashMap<>();
    good.put("minAge", 1L);
    good.put("maxAge", 5L);
    good.put("tags", List.of());
    new Descriptor("p", "com.acme.voice.Voice", good).check(schema);
    Map<String, Object> bad = new HashMap<>(good);
    bad.put("minAge", 9L);
    SchemaException e = assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.voice.Voice", bad).check(schema));
    assertTrue(e.getMessage().contains("ordered"), e.getMessage());
  }

  @Test
  void es_d25_a_schema_without_rules_has_no_rule_code() {
    String yaml = YAML.substring(0, YAML.indexOf("capabilityRules:"));
    String source = JavaGenerator.generate(SchemaReader.read(yaml), "com.acme").stream()
      .filter(f -> f.path().endsWith("VoiceCapabilities.java")).findFirst().orElseThrow().content();
    assertTrue(!source.contains("TENGRI_RULES"), source);
  }

  @Test
  void es_d26_an_optional_capability_of_each_type_is_read_and_has_a_nullable_component(@TempDir Path out)
    throws Exception {
    Class<?> record = record(YAML, OptionalStyle.NULL, out);
    Object value = fromValues(record, values(1, 5));
    assertNull(record.getMethod("pronunciationType").invoke(value));
    assertNull(record.getMethod("note").invoke(value));
    assertNull(record.getMethod("secure").invoke(value));
    assertNull(record.getMethod("limit").invoke(value));
    assertEquals(Long.class, record.getMethod("limit").getReturnType());
    assertEquals(Boolean.class, record.getMethod("secure").getReturnType());
    assertEquals(String.class, record.getMethod("note").getReturnType());
    assertEquals("Kind", record.getMethod("pronunciationType").getReturnType().getSimpleName());
  }

  @Test
  void es_d26_a_present_optional_value_is_read_and_an_absent_one_is_left_out_of_to_values(@TempDir Path out)
    throws Exception {
    Class<?> record = record(YAML, OptionalStyle.NULL, out);
    Map<String, CapabilityValue> values = values(1, 5);
    values.put("limit", new CapabilityValue(null, 7L, null, null));
    values.put("secure", new CapabilityValue(true, null, null, null));
    values.put("pronunciationType", new CapabilityValue(null, null, "sampa", null));
    values.put("note", new CapabilityValue(null, null, "", null));
    Object value = fromValues(record, values);
    assertEquals(7L, record.getMethod("limit").invoke(value));
    assertEquals(true, record.getMethod("secure").invoke(value));
    assertEquals("", record.getMethod("note").invoke(value));
    assertEquals("sampa", record.getMethod("pronunciationType").invoke(value).toString());
    @SuppressWarnings("unchecked")
    Map<String, CapabilityValue> back = (Map<String, CapabilityValue>) record.getMethod("toValues").invoke(value);
    assertEquals(values, back);
    Object absent = fromValues(record, values(1, 5));
    @SuppressWarnings("unchecked")
    Map<String, CapabilityValue> small = (Map<String, CapabilityValue>) record.getMethod("toValues").invoke(absent);
    assertEquals(values(1, 5), small);
  }

  @Test
  void es_d26_the_optional_style_uses_optional(@TempDir Path out) throws Exception {
    Class<?> record = record(YAML, OptionalStyle.OPTIONAL, out);
    Map<String, CapabilityValue> values = values(1, 5);
    values.put("limit", new CapabilityValue(null, 7L, null, null));
    Object value = fromValues(record, values);
    assertEquals(Optional.of(7L), record.getMethod("limit").invoke(value));
    assertEquals(Optional.empty(), record.getMethod("note").invoke(value));
    @SuppressWarnings("unchecked")
    Map<String, CapabilityValue> back = (Map<String, CapabilityValue>) record.getMethod("toValues").invoke(value);
    assertEquals(values, back);
  }

  @Test
  void es_d26_a_value_that_is_not_optional_must_be_given(@TempDir Path out) throws Exception {
    Class<?> record = record(YAML, OptionalStyle.NULL, out);
    Map<String, CapabilityValue> values = values(1, 5);
    values.remove("maxAge");
    TengriInvalidCallException e = assertThrows(TengriInvalidCallException.class, () -> fromValues(record, values));
    assertTrue(e.getMessage().contains("maxAge") && e.getMessage().contains("missing"), e.getMessage());
    Map<String, CapabilityValue> noList = values(1, 5);
    noList.remove("tags");
    assertThrows(TengriInvalidCallException.class, () -> fromValues(record, noList));
  }

  @Test
  void es_d26_a_present_value_of_the_wrong_type_is_still_refused(@TempDir Path out) throws Exception {
    Class<?> record = record(YAML, OptionalStyle.NULL, out);
    Map<String, CapabilityValue> values = values(1, 5);
    values.put("limit", new CapabilityValue(null, null, "seven", null));
    assertThrows(TengriInvalidCallException.class, () -> fromValues(record, values));
  }

  @Test
  void es_d26_an_optional_list_is_refused() {
    for (String type : List.of("\"[text]?\"", "\"[Kind]?\"")) {
      SchemaException e = refused("namespace: com.acme\ncontract: A\ntypes:\n  Kind: {enum: [a]}\ncapabilities:\n  tags: " + type + "\n");
      assertTrue(e.getMessage().contains("ES-D26"), e.getMessage());
    }
    refused("namespace: com.acme\ncontract: A\ncapabilities:\n  a: \"text??\"\n");
  }

  @Test
  void es_d26_an_optional_enum_must_be_an_enum_of_the_schema() {
    refused("namespace: com.acme\ncontract: A\ncapabilities:\n  a: \"Nope?\"\n");
  }

  @Test
  void es_d26_the_types_map_keeps_the_question_mark() throws Exception {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(YAML), "com.acme");
    String source = files.stream().filter(f -> f.path().endsWith("VoiceCapabilities.java")).findFirst().orElseThrow()
      .content();
    assertTrue(source.contains("\"note\", \"text?\""), source);
  }

  @Test
  void es_d26_a_descriptor_may_leave_out_an_optional_capability_and_not_a_required_one() {
    var schema = SchemaReader.read(YAML.substring(0, YAML.indexOf("capabilityRules:")));
    Map<String, Object> values = new HashMap<>();
    values.put("minAge", 1L);
    values.put("maxAge", 5L);
    values.put("tags", List.of());
    new Descriptor("p", "com.acme.voice.Voice", values).check(schema);
    values.remove("maxAge");
    assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.voice.Voice", values).check(schema));
    values.put("maxAge", 5L);
    values.put("limit", 3L);
    values.put("pronunciationType", "ipa");
    new Descriptor("p", "com.acme.voice.Voice", values).check(schema);
    values.put("pronunciationType", "nope");
    assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.voice.Voice", values).check(schema));
  }
}
