package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D10: the plugin shim interface and the TengriProvider are written in the schema, generated in Java, and the
 * written mappings to OpenAPI and Protobuf name every method, type and error of both.
 */
class FirstVersionProofTest {

  private static final String PACKAGE = "com.acme.proof";

  private static Schema read(String name) throws IOException {
    try (InputStream in = FirstVersionProofTest.class.getResourceAsStream("/schemas/" + name + ".yaml")) {
      assertTrue(in != null, "missing schema " + name + " in tengri-interfaces (JH-D15)");
      return SchemaReader.read(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  @Test
  void es_d10_plugin_shim_is_read_and_generated() throws IOException {
    Schema schema = read("PluginShim");
    assertEquals(List.of("start", "stop", "isReady", "restart", "handOver"),
      schema.methods().stream().map(MethodDecl::name).toList());
    List<String> paths = JavaGenerator.generate(schema, PACKAGE).stream().map(GeneratedFile::path).toList();
    assertTrue(paths.contains("com/acme/proof/PluginShim.java"), paths.toString());
    assertTrue(paths.contains("com/acme/proof/PluginRef.java"), paths.toString());
    assertTrue(paths.contains("com/acme/proof/AuthenticationFailedException.java"), paths.toString());
    assertTrue(paths.contains("com/acme/proof/PluginShimCapabilities.java"), paths.toString());
  }

  @Test
  void es_d10_tengri_provider_is_read_and_generated() throws IOException {
    Schema schema = read("TengriProvider");
    assertEquals(List.of("find"), schema.methods().stream().map(MethodDecl::name).toList());
    List<GeneratedFile> files = JavaGenerator.generate(schema, PACKAGE);
    GeneratedFile provider = files.stream().filter(f -> f.path().endsWith("/TengriProvider.java")).findFirst()
      .orElseThrow();
    assertTrue(provider.content().contains("java.util.List<java.lang.String> find(java.lang.String criteria)"),
      provider.content());
  }

  @Test
  void es_d12_no_method_is_named_select_or_delegate() throws IOException {
    for (String name : List.of("PluginShim", "TengriProvider")) {
      List<String> methods = read(name).methods().stream().map(MethodDecl::name).toList();
      assertTrue(!methods.contains("select") && !methods.contains("delegate"), name + ": " + methods);
    }
  }

  @Test
  void es_d10_both_interfaces_generate_compiling_java(@TempDir Path classes) throws IOException {
    // The two interfaces are generated into separate packages, as two modules would be.
    for (String name : List.of("PluginShim", "TengriProvider")) {
      Path out = Files.createDirectories(classes.resolve(name));
      List<String> errors = compile(JavaGenerator.generate(read(name), PACKAGE), out);
      assertTrue(errors.isEmpty(), name + ": " + String.join("\n", errors));
      assertTrue(Files.exists(out.resolve("com/acme/proof/" + name + ".class")));
    }
  }

  @Test
  void es_d10_the_mappings_cover_every_method_type_and_error_of_both() throws IOException {
    String manual = Files.readString(manualPage(), StandardCharsets.UTF_8);
    String[] sections = manual.split("(?m)^## ");
    for (String name : List.of("PluginShim", "TengriProvider")) {
      Schema schema = read(name);
      String section = null;
      for (String candidate : sections)
        if (candidate.startsWith(name))
          section = candidate;
      assertTrue(section != null, "the manual has no section for " + name);
      assertTrue(section.contains("OpenAPI"), name + " has no OpenAPI mapping");
      assertTrue(section.contains("Protobuf"), name + " has no Protobuf mapping");
      List<String> names = new ArrayList<>();
      schema.methods().forEach(m -> names.add(m.name()));
      schema.types().stream().map(TypeDecl::name).forEach(names::add);
      schema.errors().stream().map(ErrorDecl::name).forEach(names::add);
      schema.capabilities().stream().map(CapabilityDecl::name).forEach(names::add);
      for (String element : names)
        assertTrue(section.contains("`" + element + "`"), "the mappings of " + name + " do not name " + element);
    }
  }

  /** The manual page, found by walking up from the working directory of the test. */
  private static Path manualPage() {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null) {
      Path page = dir.resolve("manual").resolve("interface-schema-mappings.md");
      if (Files.exists(page))
        return page;
      dir = dir.getParent();
    }
    throw new AssertionError("manual/interface-schema-mappings.md not found");
  }

  private static List<String> compile(List<GeneratedFile> files, Path classes) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile file : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + file.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return file.content();
        }
      });
    boolean ok = compiler.getTask(null, null, diagnostics, List.of("-proc:none", "-d", classes.toString()), null, units)
      .call();
    List<String> errors = new ArrayList<>();
    for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics())
      if (d.getKind() == Diagnostic.Kind.ERROR)
        errors.add(d.toString());
    if (!ok && errors.isEmpty())
      errors.add("compilation failed");
    return errors;
  }
}
