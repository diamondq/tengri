package com.diamondq.tengri.schema.generator.errors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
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
 * ES-D16 (an error may extend another), ES-D17 (an error carries a message of its own) and JH-D28 (the Java side: the
 * family, the two constructors, the safe cause and <code>MESSAGE</code>).
 */
class ErrorFamilyTest {

  /** The family of the speech engine errors of medialy: a base, a member and a member of that member. */
  private static final String FAMILY = """
    namespace: com.acme
    contract: Speech
    errors:
      SpeechEngine:
        checked: true
        message: The speech engine failed
        fields: {engine: text}
      VoiceNotFound:
        extends: SpeechEngine
        message: The voice was not found
        fields: {voice: text, tags: "[text]"}
      VoiceNotInstalled:
        extends: VoiceNotFound
        checked: true
        message: The voice is not installed
        fields: {path: "text?"}
      Unrelated:
        checked: false
        message: unrelated
    methods:
      speak:
        params: [{name: text, type: text}]
        errors: [SpeechEngine]
      pick:
        errors: [VoiceNotInstalled, Unrelated]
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

  private static void compile(List<GeneratedFile> files, Path out) {
    List<JavaFileObject> units = new ArrayList<>();
    files.forEach(f -> units.add(unit(f.path(), f.content())));
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString()), null, units).call(),
      "the generated source compiles");
  }

  private static URLClassLoader generated(String yaml, Path out) throws Exception {
    compile(JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.speech"), out);
    return new URLClassLoader(new URL[] {out.toUri().toURL()});
  }

  // ---- the reader: ES-D16 ----

  @Test
  void es_d16_a_derived_error_has_the_checked_of_its_base() {
    Schema schema = SchemaReader.read(FAMILY);
    ErrorDecl voice = schema.errors().stream().filter(e -> e.name().equals("VoiceNotFound")).findFirst().orElseThrow();
    assertEquals("SpeechEngine", voice.extendsName());
    assertTrue(voice.checked(), "left out, so inherited");
    assertNull(schema.errors().get(0).extendsName());
  }

  @Test
  void es_d16_a_stated_checked_that_does_not_match_is_refused() {
    String yaml = "namespace: com.acme\ncontract: S\nerrors:\n  A: {checked: true, message: a}\n  B: {extends: A, checked: false, message: b}\n";
    SchemaException e = refused(yaml);
    assertTrue(e.getMessage().contains("ES-D16") && e.getMessage().contains("checked"), e.getMessage());
    assertEquals(5, e.position().line());
  }

  @Test
  void es_d16_a_mismatch_is_found_on_a_member_deeper_in_the_family() {
    String yaml = "namespace: com.acme\ncontract: S\nerrors:\n  A: {checked: false, message: a}\n  B: {extends: A, message: b}\n"
      + "  C: {extends: B, checked: true, message: c}\n";
    assertTrue(refused(yaml).getMessage().contains("'C'"));
  }

  @Test
  void es_d16_a_cycle_is_refused() {
    String yaml = "namespace: com.acme\ncontract: S\nerrors:\n  A: {extends: B, message: a}\n  B: {extends: A, message: b}\n";
    assertTrue(refused(yaml).getMessage().contains("cycle"));
    assertTrue(refused("namespace: com.acme\ncontract: S\nerrors:\n  A: {extends: A, message: a}\n").getMessage().contains("cycle"));
  }

  @Test
  void es_d16_a_base_must_be_a_declared_error() {
    SchemaException e = refused("namespace: com.acme\ncontract: S\nerrors:\n  A: {extends: Missing, checked: true, message: a}\n");
    assertTrue(e.getMessage().contains("Missing") && e.getMessage().contains("ES-D16"), e.getMessage());
    assertTrue(refused("namespace: com.acme\ncontract: S\nerrors:\n  A: {extends: TengriError, checked: false, message: a}\n")
      .getMessage().contains("TengriError"));
  }

  @Test
  void es_d16_a_base_with_no_checked_anywhere_is_refused() {
    assertTrue(refused("namespace: com.acme\ncontract: S\nerrors:\n  A: {message: a}\n").getMessage().contains("checked"));
  }

  @Test
  void es_d16_a_derived_error_does_not_repeat_a_field_of_its_base() {
    String yaml = "namespace: com.acme\ncontract: S\nerrors:\n  A: {checked: true, message: a, fields: {id: text}}\n"
      + "  B: {extends: A, message: b, fields: {id: text}}\n";
    SchemaException e = refused(yaml);
    assertTrue(e.getMessage().contains("'id'") && e.getMessage().contains("base"), e.getMessage());
  }

  @Test
  void es_d16_the_fields_of_the_base_come_first() {
    Schema schema = SchemaReader.read(FAMILY);
    ErrorDecl leaf = schema.errors().stream().filter(e -> e.name().equals("VoiceNotInstalled")).findFirst()
      .orElseThrow();
    assertEquals(List.of("engine", "voice", "tags", "path"),
      Errors.allFields(schema, leaf).stream().map(f -> f.name()).toList());
  }

  // ---- ES-D17 and JH-D28 point 5: the refused names ----

  @Test
  void es_d17_a_field_named_message_is_refused() {
    SchemaException e = refused("namespace: com.acme\ncontract: S\nerrors:\n  A: {checked: true, message: a, fields: {message: text}}\n");
    assertTrue(e.getMessage().contains("'message'"), e.getMessage());
  }

  @Test
  void jh_d28_a_field_named_cause_is_refused_by_the_reader() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: S\nerrors:\n  A: {checked: true, message: a, fields: {cause: text}}\n"));
    assertTrue(e.getMessage().contains("'cause'"), e.getMessage());
    assertEquals(4, e.position().line());
  }

  @Test
  void jh_d28_the_names_of_throwable_and_object_methods_stay_refused() {
    assertTrue(refused("namespace: com.acme\ncontract: S\nerrors:\n  A: {checked: true, message: a, fields: {getMessage: text}}\n")
      .getMessage().contains("Throwable"));
  }

  // ---- the generated classes ----

  @Test
  void jh_d47_a_generated_error_class_is_never_final_and_extends_its_base(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = generated(FAMILY, out)) {
      Class<?> base = loader.loadClass("com.acme.speech.SpeechEngineException");
      Class<?> mid = loader.loadClass("com.acme.speech.VoiceNotFoundException");
      Class<?> leaf = loader.loadClass("com.acme.speech.VoiceNotInstalledException");
      Class<?> unrelated = loader.loadClass("com.acme.speech.UnrelatedException");
      assertEquals(Exception.class, base.getSuperclass());
      assertFalse(Modifier.isFinal(base.getModifiers()));
      assertEquals(base, mid.getSuperclass());
      assertFalse(Modifier.isFinal(mid.getModifiers()));
      assertEquals(mid, leaf.getSuperclass());
      assertFalse(Modifier.isFinal(leaf.getModifiers()));
      assertEquals(RuntimeException.class, unrelated.getSuperclass());
      assertFalse(Modifier.isFinal(unrelated.getModifiers()));
    }
  }

  @Test
  void jh_d28_there_are_two_public_constructors_and_a_protected_one(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = generated(FAMILY, out)) {
      Class<?> leaf = loader.loadClass("com.acme.speech.VoiceNotInstalledException");
      List<Class<?>[]> publics = new ArrayList<>();
      for (Constructor<?> c : leaf.getConstructors())
        publics.add(c.getParameterTypes());
      assertEquals(2, publics.size());
      assertTrue(publics.stream().anyMatch(p -> p.length == 4));
      Class<?>[] full = publics.stream().filter(p -> p.length == 6).findFirst().orElseThrow();
      assertEquals(Throwable.class, full[5]);
      assertEquals(String.class, full[4]);
      Constructor<?> passing = leaf.getDeclaredConstructor(Throwable.class, String.class, String.class, String.class,
        List.class, String.class);
      assertTrue(Modifier.isProtected(passing.getModifiers()));
    }
  }

  @Test
  void jh_d28_the_message_and_the_cause_parameters_are_nullable() {
    for (OptionalStyle style : OptionalStyle.values()) {
      List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(FAMILY), "com.acme.speech",
        new GeneratorOptions(style, GeneratorOptions.PackageInfo.NEVER));
      String source = files.stream().filter(f -> f.path().endsWith("VoiceNotFoundException.java")).findFirst()
        .orElseThrow().content();
      assertTrue(source.contains("java.lang.@org.jspecify.annotations.Nullable String message, "
        + "java.lang.@org.jspecify.annotations.Nullable Throwable cause)"), source);
      assertTrue(source.contains("java.lang.@org.jspecify.annotations.Nullable Throwable cause, String message,"),
        source);
    }
  }

  @Test
  void jh_d28_a_null_message_gives_the_declared_one_and_a_given_message_is_used(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = generated(FAMILY, out)) {
      Class<?> leaf = loader.loadClass("com.acme.speech.VoiceNotInstalledException");
      Constructor<?> declared = leaf.getConstructor(String.class, String.class, List.class, String.class);
      Throwable e = (Throwable) declared.newInstance("e", "v", List.of("t"), null);
      assertEquals("The voice is not installed", e.getMessage());
      assertNull(e.getCause());
      Constructor<?> full = leaf.getConstructor(String.class, String.class, List.class, String.class, String.class,
        Throwable.class);
      Throwable nullMessage = (Throwable) full.newInstance("e", "v", List.of("t"), "p", null, null);
      assertEquals("The voice is not installed", nullMessage.getMessage());
      Throwable own = (Throwable) full.newInstance("e", "v", List.of("t"), "p", "this time", null);
      assertEquals("this time", own.getMessage());
    }
  }

  @Test
  void jh_d28_the_inherited_fields_are_set_in_the_order_of_the_family(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = generated(FAMILY, out)) {
      Class<?> leaf = loader.loadClass("com.acme.speech.VoiceNotInstalledException");
      Object e = leaf.getConstructor(String.class, String.class, List.class, String.class).newInstance("eng", "vox",
        List.of("a", "b"), "/p");
      assertEquals("eng", loader.loadClass("com.acme.speech.SpeechEngineException").getMethod("engine").invoke(e));
      assertEquals("vox", leaf.getMethod("voice").invoke(e));
      assertEquals(List.of("a", "b"), leaf.getMethod("tags").invoke(e));
      assertEquals("/p", leaf.getMethod("path").invoke(e));
    }
  }

  @Test
  void jh_d28_the_cause_is_set_once_and_a_missing_cause_leaves_it_unset(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = generated(FAMILY, out)) {
      Class<?> leaf = loader.loadClass("com.acme.speech.VoiceNotInstalledException");
      Constructor<?> full = leaf.getConstructor(String.class, String.class, List.class, String.class, String.class,
        Throwable.class);
      Throwable cause = new IllegalStateException("root");
      Throwable withCause = (Throwable) full.newInstance("e", "v", List.of(), null, null, cause);
      assertSame(cause, withCause.getCause());
      assertThrows(IllegalStateException.class, () -> withCause.initCause(new RuntimeException()));
      // No cause: super(message, null) would count as a cause, so a later initCause would fail. It does not.
      Throwable none = (Throwable) full.newInstance("e", "v", List.of(), null, null, null);
      assertNull(none.getCause());
      Throwable later = new RuntimeException("later");
      none.initCause(later);
      assertSame(later, none.getCause());
      Throwable plain = (Throwable) leaf.getConstructor(String.class, String.class, List.class, String.class)
        .newInstance("e", "v", List.of(), null);
      plain.initCause(later);
      assertSame(later, plain.getCause());
      // A base class on its own, with a cause.
      Class<?> base = loader.loadClass("com.acme.speech.SpeechEngineException");
      Throwable b = (Throwable) base.getConstructor(String.class, String.class, Throwable.class).newInstance("e", "m",
        cause);
      assertEquals("m", b.getMessage());
      assertSame(cause, b.getCause());
    }
  }

  @Test
  void jh_d28_message_holds_the_declared_message_of_each_class(@TempDir Path out) throws Exception {
    try (URLClassLoader loader = generated(FAMILY, out)) {
      assertEquals("The speech engine failed",
        loader.loadClass("com.acme.speech.SpeechEngineException").getField("MESSAGE").get(null));
      assertEquals("The voice was not found",
        loader.loadClass("com.acme.speech.VoiceNotFoundException").getDeclaredField("MESSAGE").get(null));
      assertEquals("The voice is not installed",
        loader.loadClass("com.acme.speech.VoiceNotInstalledException").getField("MESSAGE").get(null));
    }
  }

  @Test
  void jh_d28_a_fieldless_error_has_the_two_constructors_too(@TempDir Path out) throws Exception {
    String yaml = "namespace: com.acme\ncontract: S\nerrors:\n  Busy: {checked: false, message: busy}\n  VeryBusy: {extends: Busy, message: very}\n";
    compile(JavaGenerator.generate(SchemaReader.read(yaml), "com.acme.speech"), out);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Class<?> type = loader.loadClass("com.acme.speech.VeryBusyException");
      Throwable cause = new RuntimeException();
      Throwable e = (Throwable) type.getConstructor(String.class, Throwable.class).newInstance(null, cause);
      assertEquals("very", e.getMessage());
      assertSame(cause, e.getCause());
      assertEquals("very", ((Throwable) type.getConstructor().newInstance()).getMessage());
      assertTrue(RuntimeException.class.isAssignableFrom(type));
    }
  }

  @Test
  void es_d16_a_method_that_lists_a_base_throws_it_and_can_throw_a_member(@TempDir Path out) throws Exception {
    Schema schema = SchemaReader.read(FAMILY);
    assertEquals(" throws com.acme.speech.SpeechEngineException",
      Errors.throwsClause(schema, schema.methods().get(0), "com.acme.speech"));
    String implementation = """
      package com.acme.speech;

      public class Impl implements Speech {
        public void speak(java.lang.String text) throws SpeechEngineException {
          throw new VoiceNotInstalledException("e", "v", java.util.List.of(), null);
        }

        public void pick() throws VoiceNotInstalledException {
          throw new VoiceNotInstalledException("e", "v", java.util.List.of(), "/p");
        }
      }
      """;
    List<JavaFileObject> units = new ArrayList<>();
    JavaGenerator.generate(schema, "com.acme.speech").forEach(f -> units.add(unit(f.path(), f.content())));
    units.add(unit("com/acme/speech/Impl.java", implementation));
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-parameters", "-d", out.toString()), null,
      units).call(), "the implementation compiles and a member is caught by its base");
    try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()})) {
      Object impl = loader.loadClass("com.acme.speech.Impl").getConstructor().newInstance();
      Method speak = loader.loadClass("com.acme.speech.Speech").getMethod("speak", String.class);
      Class<?> base = loader.loadClass("com.acme.speech.SpeechEngineException");
      Throwable thrown = assertThrows(Throwable.class, () -> {
        try {
          speak.invoke(impl, "hello");
        }
        catch (java.lang.reflect.InvocationTargetException e) {
          throw e.getCause();
        }
      });
      assertTrue(base.isInstance(thrown), "caught by the base: " + thrown);
      assertEquals("VoiceNotInstalledException", thrown.getClass().getSimpleName());
    }
  }
}
