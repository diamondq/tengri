package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.cli.Main;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** JH-D27: the generated code is marked for null with JSpecify, and the package is <code>@NullMarked</code>. */
class NullMarkedTest {

  private static final String N = "@org.jspecify.annotations.Nullable";

  private static final GeneratorOptions OPTIONAL = new GeneratorOptions(OptionalStyle.OPTIONAL, PackageInfo.AUTO);

  private static final GeneratorOptions NEVER = new GeneratorOptions(OptionalStyle.NULL, PackageInfo.NEVER);

  /** A schema with an optional in every position, and a bytes and a reference among them. */
  private static final String SPEECH = """
    namespace: com.acme
    contract: Speech
    types:
      Mode: {enum: [fast, slow]}
      Voice:
        record:
          id: text
          pitch: int?
          raw: bytes?
          mode: Mode?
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
          - {name: data, type: bytes, optional: true}
          - {name: voices, type: "[text?]", optional: true}
          - {name: seed, type: "text?"}
        returns: "Voice?"
        errors: [VoiceBusy]
      count:
        returns: "int?"
      name:
        returns: text
      ping: {}
    """;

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

  private static final String SETTINGS = """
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

  private static List<GeneratedFile> generate(String yaml, GeneratorOptions options) {
    return JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.store", options);
  }

  private static String file(List<GeneratedFile> files, String name) {
    return files.stream().filter(f -> f.path().endsWith("/" + name + ".java")).findFirst().orElseThrow().content();
  }

  private static void compile(List<JavaFileObject> units, Path out) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-d", out.toString()), null, units).call(),
      "the generated source compiles with JSpecify on the class path");
  }

  private static JavaFileObject unit(String path, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }

  private static void compileFiles(List<GeneratedFile> files, Path out) {
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(unit(file.path(), file.content()));
    compile(units, out);
  }

  private static int run(String... args) {
    return Main.run(args, new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));
  }

  @Test
  void jh_d27_null_style_marks_every_optional_position() {
    List<GeneratedFile> files = generate(SPEECH, GeneratorOptions.DEFAULTS);
    String voice = file(files, "Voice");
    assertTrue(voice.contains("java.lang." + N + " Long pitch"), voice);
    assertTrue(voice.contains("byte " + N + " [] raw"), voice);
    assertTrue(voice.contains(N + " Mode mode"), voice);
    assertTrue(voice.contains("java.util.List<java.lang." + N + " String> tags"), voice);
    assertTrue(voice.contains("java.util.Map<java.lang.String, java.lang." + N + " Double> extras"), voice);
    assertTrue(voice.contains("java.util." + N + " List<java.lang.String> alias"), voice);
    assertTrue(voice.contains("java.lang.String id"), voice);
    String error = file(files, "VoiceBusyException");
    assertTrue(error.contains("private final java.lang." + N + " Long retryAfter;"), error);
    assertTrue(error.contains("public java.lang." + N + " Long retryAfter()"), error);
    assertTrue(error.contains("java.lang.String voice, java.lang." + N + " Long retryAfter)"), error);
    String speech = file(files, "Speech");
    assertTrue(speech.contains(N + " Voice render("), speech);
    assertTrue(speech.contains("java.lang." + N + " Long count();"), speech);
    assertTrue(speech.contains("java.lang." + N + " Long limit"), speech);
    assertTrue(speech.contains("byte " + N + " [] data"), speech);
    assertTrue(speech.contains("java.util." + N + " List<java.lang." + N + " String> voices"), speech);
    assertTrue(speech.contains("java.lang." + N + " String seed)"), speech);
    assertTrue(speech.contains("java.lang.String text,"), speech);
    assertTrue(speech.contains("java.lang.String name();"), speech);
  }

  @Test
  void jh_d27_optional_style_marks_only_the_optional_parameters() {
    List<GeneratedFile> files = generate(SPEECH, OPTIONAL);
    assertFalse(file(files, "Voice").contains("Nullable"), "Voice");
    // JH-D28: the message and the cause of an error are nullable in both modes, and nothing else of it is.
    String busy = file(files, "VoiceBusyException");
    assertEquals(3, busy.split("Nullable", -1).length - 1, busy);
    assertTrue(busy.contains(N + " String message, java.lang." + N + " Throwable cause)"), busy);
    String speech = file(files, "Speech");
    assertTrue(speech.contains("java.util.Optional<Voice> render("), speech);
    assertTrue(speech.contains("java.lang." + N + " Long limit"), speech);
    assertTrue(speech.contains("byte " + N + " [] data"), speech);
    assertTrue(speech.contains("java.util." + N + " List<java.util.Optional<java.lang.String>> voices"), speech);
    assertTrue(speech.contains("java.lang." + N + " String seed)"), speech);
    assertEquals(4, speech.split("Nullable", -1).length - 1, speech);
  }

  @Test
  void jh_d27_a_required_value_is_never_marked() {
    for (GeneratorOptions options : List.of(GeneratorOptions.DEFAULTS, OPTIONAL))
      for (GeneratedFile file : generate(SETTINGS, options))
        if (!file.path().endsWith("package-info.java"))
          assertFalse(file.content().contains("Nullable"), file.path());
  }

  @Test
  void jh_d27_output_compiles_with_jspecify(@TempDir Path out) {
    int n = 0;
    for (String yaml : List.of(SPEECH, REGISTRY, SETTINGS))
      for (GeneratorOptions options : List.of(GeneratorOptions.DEFAULTS, OPTIONAL, NEVER))
        compileFiles(generate(yaml, options), out.resolve("out" + n++));
  }

  @Test
  void jh_d27_generate_returns_a_null_marked_package_info() {
    List<GeneratedFile> files = generate(SETTINGS, GeneratorOptions.DEFAULTS);
    GeneratedFile info = files.stream().filter(f -> f.path().equals("com/acme/store/package-info.java")).findFirst()
      .orElseThrow();
    assertTrue(info.content().contains("@org.jspecify.annotations.NullMarked\npackage com.acme.store;\n"),
      info.content());
    assertEquals(1, files.stream().filter(f -> f.path().endsWith("package-info.java")).count());
  }

  @Test
  void jh_d27_never_leaves_the_package_info_out() {
    assertTrue(generate(SPEECH, NEVER).stream().noneMatch(f -> f.path().endsWith("package-info.java")));
  }

  @Test
  void jh_d27_cli_writes_the_package_info_once_and_leaves_an_existing_one_alone(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/settings/Settings.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, SETTINGS);
    Path root = dir.resolve("src");
    assertEquals(0, run(schema.toString(), root.toString(), "com.acme.store"));
    Path info = root.resolve("com/acme/store/package-info.java");
    assertTrue(Files.readString(info).contains("@org.jspecify.annotations.NullMarked"));
    Files.writeString(info, "/** mine */\npackage com.acme.store;\n");
    assertEquals(0, run(schema.toString(), root.toString(), "com.acme.store"));
    assertEquals("/** mine */\npackage com.acme.store;\n", Files.readString(info));
  }

  @Test
  void jh_d27_cli_never_writes_no_package_info(@TempDir Path dir) throws IOException {
    Path schema = dir.resolve("com/acme/settings/Settings.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, SETTINGS);
    Path root = dir.resolve("src");
    assertEquals(0, run("--package-info=never", schema.toString(), root.toString(), "com.acme.store"));
    assertFalse(Files.exists(root.resolve("com/acme/store/package-info.java")));
    assertTrue(Files.exists(root.resolve("com/acme/store/Setting.java")));
  }

  @Test
  void jh_d27_three_schemas_in_one_package_compile_with_one_package_info(@TempDir Path dir) throws IOException {
    Path root = dir.resolve("src");
    for (String yaml : List.of(SPEECH, REGISTRY, SETTINGS)) {
      Path schema = dir.resolve(SchemaReader.read(yaml).path());
      Files.createDirectories(schema.getParent());
      Files.writeString(schema, yaml);
      assertEquals(0, run(schema.toString(), root.toString(), "com.acme.store"));
    }
    List<JavaFileObject> units = new ArrayList<>();
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : paths.filter(p -> p.toString().endsWith(".java")).toList())
        units.add(unit(root.relativize(path).toString().replace('\\', '/'), Files.readString(path)));
    }
    assertEquals(1, units.stream().filter(u -> u.getName().endsWith("package-info.java")).count());
    compile(units, dir.resolve("classes"));
  }
}
