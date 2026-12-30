package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** JH-D26: with the optional style, a <code>T?</code> is a <code>java.util.Optional</code>. */
class OptionalStyleTest {

  private static final GeneratorOptions OPTIONAL = new GeneratorOptions(OptionalStyle.OPTIONAL, PackageInfo.AUTO);

  /** A schema in the style of the speech engine of medialy, with an optional in every place. */
  private static final String SPEECH = """
    namespace: com.acme
    contract: Speech
    types:
      Voice:
        record:
          id: text
          pitch: int?
          tags: "[text?]"
          extras: "{text: float?}"
          alias: "[text]?"
    errors:
      VoiceBusy:
        checked: true
        message: busy
        fields: {voice: text, retryAfter: "int?"}
    methods:
      render:
        params:
          - {name: text, type: text}
          - {name: limit, type: int, optional: true}
          - {name: voices, type: "[text?]", optional: true}
          - {name: seed, type: "text?"}
        returns: "Voice?"
        errors: [VoiceBusy]
      count:
        returns: "int?"
      ping: {}
    """;

  /** A schema in the style of the component registry of medialy, with a map of optionals. */
  private static final String REGISTRY = """
    namespace: com.acme
    contract: Registry
    types:
      Entry:
        record:
          name: text
          score: "float?"
          flags: "{text: bool?}"
    methods:
      find:
        params:
          - {name: name, type: text}
        returns: "Entry?"
    """;

  /** A schema in the style of the repeatability settings of medialy, with no optional at all. */
  private static final String PLAIN = """
    namespace: com.acme
    contract: Settings
    types:
      Repeatability: {enum: [single, repeated]}
      Setting:
        record:
          name: text
          mode: Repeatability
    methods:
      get:
        params:
          - {name: name, type: text}
        returns: Setting
    """;

  private static String file(List<GeneratedFile> files, String name) {
    return files.stream().filter(f -> f.path().endsWith("/" + name + ".java")).findFirst().orElseThrow().content();
  }

  private static List<GeneratedFile> generate(String yaml, GeneratorOptions options) {
    return JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.store", options);
  }

  private static void compile(List<GeneratedFile> files, Path out) {
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-d", out.toString()), null, units).call(),
      "the generated source compiles");
  }

  @Test
  void jh_d26_record_component_is_an_optional_with_a_boxed_inner_type() {
    String voice = file(generate(SPEECH, OPTIONAL), "Voice");
    assertTrue(voice.contains("java.util.Optional<java.lang.Long> pitch"), voice);
    assertTrue(voice.contains("java.util.Optional<java.util.List<java.lang.String>> alias"), voice);
  }

  @Test
  void jh_d26_optional_element_of_a_list_or_map_is_an_optional() {
    String voice = file(generate(SPEECH, OPTIONAL), "Voice");
    assertTrue(voice.contains("java.util.List<java.util.Optional<java.lang.String>> tags"), voice);
    assertTrue(voice.contains("java.util.Map<java.lang.String, java.util.Optional<java.lang.Double>> extras"), voice);
  }

  @Test
  void jh_d26_error_field_is_an_optional() {
    String error = file(generate(SPEECH, OPTIONAL), "VoiceBusyException");
    assertTrue(error.contains("private final java.util.Optional<java.lang.Long> retryAfter;"), error);
    assertTrue(error.contains("public java.util.Optional<java.lang.Long> retryAfter()"), error);
    assertTrue(error.contains("java.lang.String voice, java.util.Optional<java.lang.Long> retryAfter)"), error);
  }

  @Test
  void jh_d26_method_result_is_an_optional() {
    String store = file(generate(SPEECH, OPTIONAL), "Speech");
    assertTrue(store.contains("java.util.Optional<Voice> render("), store);
    assertTrue(store.contains("java.util.Optional<java.lang.Long> count();"), store);
  }

  @Test
  void jh_d26_optional_int_is_an_optional_of_long() {
    assertTrue(file(generate(SPEECH, OPTIONAL), "Speech").contains("Optional<java.lang.Long> count()"));
  }

  @Test
  void jh_d26_optional_parameter_stays_nullable_in_both_modes() {
    for (GeneratorOptions options : List.of(GeneratorOptions.DEFAULTS, OPTIONAL)) {
      String store = file(generate(SPEECH, options), "Speech");
      assertTrue(store.contains("java.lang.String text, java.lang.@org.jspecify.annotations.Nullable Long limit, "), store);
      // the top level is never an Optional; the element of the list follows the style
      assertFalse(store.contains("Optional<java.lang.Long> limit"), store);
      assertFalse(store.contains("Optional<java.lang.String> seed"), store);
      assertTrue(store.contains(" java.lang.@org.jspecify.annotations.Nullable String seed)"), store);
    }
    assertTrue(file(generate(SPEECH, OPTIONAL), "Speech").contains(
      "java.util.@org.jspecify.annotations.Nullable List<java.util.Optional<java.lang.String>> voices"));
    assertTrue(file(generate(SPEECH, GeneratorOptions.DEFAULTS), "Speech").contains(
      "java.util.@org.jspecify.annotations.Nullable List<java.lang.@org.jspecify.annotations.Nullable String> voices"));
  }

  @Test
  void jh_d26_null_style_is_unchanged_and_has_no_optional() {
    for (String name : List.of("Voice", "VoiceBusyException", "Speech"))
      assertFalse(file(generate(SPEECH, GeneratorOptions.DEFAULTS), name).contains("java.util.Optional"), name);
    String voice = file(generate(SPEECH, GeneratorOptions.DEFAULTS), "Voice");
    assertTrue(voice.contains("java.lang.@org.jspecify.annotations.Nullable Long pitch"), voice);
  }

  @Test
  void jh_d26_javadoc_says_may_be_null_or_empty_when_absent() {
    List<GeneratedFile> nulls = generate(SPEECH, GeneratorOptions.DEFAULTS);
    assertTrue(file(nulls, "Voice").contains("@param pitch optional, may be null"));
    assertTrue(file(nulls, "VoiceBusyException").contains("@param retryAfter the field of the same name, may be null"));
    assertTrue(file(nulls, "VoiceBusyException").contains("@return the field retryAfter, may be null"));
    assertTrue(file(nulls, "Speech").contains("@param seed optional, may be null"));
    assertTrue(file(nulls, "Speech").contains("@param limit optional, may be null"));
    assertTrue(file(nulls, "Speech").contains("@return the result, may be null"));
    List<GeneratedFile> optionals = generate(SPEECH, OPTIONAL);
    assertTrue(file(optionals, "Voice").contains("@param pitch optional, empty when absent"));
    assertTrue(file(optionals, "VoiceBusyException").contains("@return the field retryAfter, empty when absent"));
    assertTrue(file(optionals, "Speech").contains("@return the result, empty when absent"));
    // a parameter stays nullable in both modes, so its note is the same
    assertTrue(file(optionals, "Speech").contains("@param limit optional, may be null"));
  }

  @Test
  void jh_d26_schemas_compile_in_both_modes(@TempDir Path out) {
    int n = 0;
    for (String yaml : List.of(SPEECH, REGISTRY, PLAIN))
      for (GeneratorOptions options : List.of(GeneratorOptions.DEFAULTS, OPTIONAL))
        compile(generate(yaml, options), out.resolve("out" + n++));
  }
}
