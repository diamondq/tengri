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
 * ES-D10, EO-D16: the shim contract is written in the schema, generated in Java, and the written mappings to
 * OpenAPI and Protobuf name every method, type and error of it. The ComponentFinder is a host API and has no schema.
 */
class FirstVersionProofTest {

  private static final String PACKAGE = "com.acme.proof";

  private static Schema read(String name) throws IOException {
    return TengriSchemas.read(name);
  }

  @Test
  void es_d10_shim_is_read_and_generated() throws IOException {
    Schema schema = read("Shim");
    assertEquals(List.of("describeShim", "configShim", "discover", "describe", "start", "stop", "restart",
      "reconfigure", "running"), schema.methods().stream().map(MethodDecl::name).toList());
    assertTrue(schema.capabilities().isEmpty(), "the shim contract has no capabilities (EO-D15)");
    List<String> paths = TengriSchemas.generate("Shim", PACKAGE).stream().map(GeneratedFile::path).toList();
    assertTrue(paths.contains("com/acme/proof/Shim.java"), paths.toString());
    assertTrue(paths.contains("com/acme/proof/ComponentRef.java"), paths.toString());
    assertTrue(paths.contains("com/acme/proof/AuthenticationFailedException.java"), paths.toString());
    assertTrue(paths.stream().noneMatch(p -> p.endsWith("Capabilities.java")), paths.toString());
  }

  @Test
  void eo_d14_the_shim_works_on_components_and_instances() throws IOException {
    Schema schema = read("Shim");
    List<String> methods = schema.methods().stream().map(MethodDecl::name).toList();
    assertTrue(!methods.contains("handOver") && !methods.contains("isReady"), methods.toString());
    assertEquals(List.of("componentId", "contractId"), fields(schema, "ComponentRef"));
    assertEquals(List.of("instanceId", "component", "capabilities", "parentInstanceId"), fields(schema, "InstanceRef"));
    MethodDecl start = method(schema, "start");
    assertEquals(List.of("component", "config"), start.parameters().stream().map(p -> p.name()).toList());
    assertTrue(start.parameters().stream().noneMatch(p -> p.optional()), "the config of start is required");
    for (String name : List.of("stop", "restart", "reconfigure"))
      assertEquals("instance", method(schema, name).parameters().get(0).name());
    assertTrue(!method(schema, "stop").errors().contains("InstanceNotFound"), "stop of a gone instance is no error");
    assertTrue(method(schema, "restart").errors().contains("InstanceNotFound"));
    assertTrue(method(schema, "running").parameters().isEmpty());
    for (String error : List.of("ComponentNotFound", "InstanceNotFound", "ComponentFailed", "AuthenticationFailed"))
      assertTrue(errorNames(schema).contains(error), error);
  }

  @Test
  void eo_d17_an_instance_has_its_own_capability_values() throws IOException {
    Schema schema = read("Shim");
    assertEquals(List.of("instanceId", "component", "capabilities", "parentInstanceId"), fields(schema, "InstanceRef"));
    for (TypeDecl t : schema.types())
      if (t.name().equals("InstanceRef"))
        assertEquals("{text: CapabilityValue}",
          ((com.diamondq.tengri.schema.generator.model.RecordDecl) t).fields().get(2).type());
  }

  @Test
  void eo_d15_the_shim_discovers_and_configures() throws IOException {
    Schema schema = read("Shim");
    assertEquals(List.of("seed", "components", "removed", "full"), fields(schema, "DiscoverResult"));
    // JH-D46: the entry type is one of the Common contract, which the shim imports and does not declare.
    assertEquals(List.of("name", "description", "kind", "required", "secret", "defaultValue"),
      fields(read("Common"), "ConfigEntryDescription"));
    assertTrue(schema.types().stream().noneMatch(t -> t.name().equals("ConfigEntryDescription")
      || t.name().equals("ConfigEntryKind")));
    assertEquals(List.of("settings"), fields(schema, "ComponentConfig"));
    assertEquals(List.of("settings"), fields(schema, "ShimConfig"));
    assertEquals(List.of("entries"), fields(schema, "ShimConfigDescription"));
    assertEquals(List.of("component", "entries", "capabilities"), fields(schema, "ComponentDescription"));
    assertTrue(method(schema, "discover").parameters().get(0).optional(), "the seed is optional");
    assertTrue(method(schema, "configShim").errors().contains("ConfigInvalid"));
    assertTrue(method(schema, "describeShim").parameters().isEmpty());
    assertTrue(errorNames(schema).containsAll(List.of("ShimNotConfigured", "ConfigInvalid")));
    assertTrue(schema.capabilities().isEmpty(), "the shim contract has no capabilities");
    // Every method but the two of configuration needs the shim to be configured.
    for (MethodDecl m : schema.methods())
      if (!List.of("describeShim", "configShim").contains(m.name()))
        assertTrue(m.errors().contains("ShimNotConfigured"), m.name());
    // A bad value names its entry.
    ErrorDecl invalid = schema.errors().stream().filter(e -> e.name().equals("ConfigInvalid")).findFirst().orElseThrow();
    assertTrue(invalid.fields().stream().anyMatch(f -> f.name().equals("entry")));
  }

  @Test
  void es_d13_capability_values_travel_as_a_record() throws IOException {
    Schema schema = read("Shim");
    assertEquals(List.of("flag", "number", "text", "texts"), fields(schema, "CapabilityValue"));
    for (TypeDecl type : schema.types())
      if (type.name().equals("CapabilityValue"))
        for (var field : ((com.diamondq.tengri.schema.generator.model.RecordDecl) type).fields())
          assertTrue(field.type().endsWith("?"), "optional: " + field.name());
    assertTrue(((com.diamondq.tengri.schema.generator.model.RecordDecl) schema.types().stream()
      .filter(t -> t.name().equals("ComponentDescription")).findFirst().orElseThrow()).fields().stream()
        .anyMatch(f -> f.name().equals("capabilities") && f.type().contains("CapabilityValue")));
  }

  private static MethodDecl method(Schema schema, String name) {
    return schema.methods().stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
  }

  private static List<String> errorNames(Schema schema) {
    return schema.errors().stream().map(ErrorDecl::name).toList();
  }

  private static List<String> fields(Schema schema, String type) {
    for (TypeDecl t : schema.types())
      if (t.name().equals(type))
        return ((com.diamondq.tengri.schema.generator.model.RecordDecl) t).fields().stream()
          .map(com.diamondq.tengri.schema.generator.model.FieldDecl::name).toList();
    throw new AssertionError("no type " + type);
  }

  @Test
  void es_d10_an_contract_with_capabilities_generates_them() throws IOException {
    Schema schema;
    try (InputStream in = FirstVersionProofTest.class.getResourceAsStream("/fixtures/CapabilityProbe.yaml")) {
      assertTrue(in != null, "missing the fixture CapabilityProbe");
      schema = SchemaReader.read(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
    List<String> paths = JavaGenerator.generate(schema, PACKAGE).stream().map(GeneratedFile::path).toList();
    assertTrue(paths.contains("com/acme/proof/CapabilityProbeCapabilities.java"), paths.toString());
  }

  @Test
  void jh_d15_the_contract_schemas_are_resources_of_the_tengri_schemas_module() throws IOException {
    for (String name : List.of("Shim", "ConfigSource", "Service")) {
      assertEquals(name, read(name).name(), "the schema " + name + " is in tengri-schemas (JH-D15)");
    }
  }

  @Test
  void eo_d16_the_tengri_provider_is_not_a_schema() {
    assertTrue(FirstVersionProofTest.class.getResource("/schemas/ComponentFinder.yaml") == null,
      "the ComponentFinder is a host API and not a schema in tengri-schemas (EO-D16)");
  }

  @Test
  void ex_d4_the_service_contract_has_one_method_endpoints() throws IOException {
    Schema schema = read("Service");
    assertEquals("Service", schema.name());
    assertEquals(List.of("endpoints"), schema.methods().stream().map(MethodDecl::name).toList());
    MethodDecl endpoints = method(schema, "endpoints");
    assertTrue(endpoints.parameters().isEmpty());
    assertEquals(new com.diamondq.tengri.schema.generator.model.MethodOutput.SingleOutput("{text: text}"), endpoints.output());
    assertTrue(schema.types().isEmpty() && schema.errors().isEmpty() && schema.capabilities().isEmpty());
  }

  @Test
  void ex_d4_the_service_generates_compiling_java(@TempDir Path classes) throws IOException {
    List<GeneratedFile> files = TengriSchemas.generate("Service", PACKAGE);
    assertTrue(files.stream().anyMatch(f -> f.path().equals("com/acme/proof/Service.java")), files.toString());
    List<String> errors = compile(files, classes);
    assertTrue(errors.isEmpty(), String.join("\n", errors));
    assertTrue(Files.exists(classes.resolve("com/acme/proof/Service.class")));
  }

  @Test
  void es_d12_no_method_is_named_select_or_delegate() throws IOException {
    List<String> methods = read("Shim").methods().stream().map(MethodDecl::name).toList();
    assertTrue(!methods.contains("select") && !methods.contains("delegate"), methods.toString());
  }

  @Test
  void es_d12_no_configuration_method_is_named_select_or_delegate() throws IOException {
    List<String> methods = read("ConfigSource").methods().stream().map(MethodDecl::name).toList();
    assertTrue(!methods.contains("select") && !methods.contains("delegate"), methods.toString());
  }

  @Test
  void es_d14_the_configuration_has_one_method_lookup_and_the_priority_capability() throws IOException {
    Schema schema = read("ConfigSource");
    assertEquals("ConfigSource", schema.name());
    assertEquals(List.of("lookup"), schema.methods().stream().map(MethodDecl::name).toList());
    MethodDecl lookup = method(schema, "lookup");
    assertEquals(List.of("requester", "entries"), lookup.parameters().stream().map(p -> p.name()).toList());
    assertEquals(new com.diamondq.tengri.schema.generator.model.MethodOutput.SingleOutput("{text: text}"),
      lookup.output());
    assertEquals(List.of("priority"), schema.capabilities().stream().map(CapabilityDecl::name).toList());
    assertTrue(schema.errors().isEmpty(), "an unknown entry is absent from the values and is not an error");
    assertEquals(List.of("kind", "id"), fields(schema, "Requester"));
  }

  @Test
  void es_d14_the_configuration_generates_compiling_java(@TempDir Path classes) throws IOException {
    List<GeneratedFile> files = TengriSchemas.generate("ConfigSource", PACKAGE);
    List<String> paths = files.stream().map(GeneratedFile::path).toList();
    assertTrue(paths.contains("com/acme/proof/ConfigSource.java"), paths.toString());
    assertTrue(paths.contains("com/acme/proof/ConfigSourceCapabilities.java"), paths.toString());
    List<String> errors = compile(files, classes);
    assertTrue(errors.isEmpty(), String.join("\n", errors));
    assertTrue(Files.exists(classes.resolve("com/acme/proof/ConfigSource.class")));
  }

  @Test
  void es_d10_the_shim_generates_compiling_java(@TempDir Path classes) throws IOException {
    List<String> errors = compile(TengriSchemas.generate("Shim", PACKAGE), classes);
    assertTrue(errors.isEmpty(), String.join("\n", errors));
    assertTrue(Files.exists(classes.resolve("com/acme/proof/Shim.class")));
  }

  @Test
  void es_d10_the_mappings_cover_every_method_type_and_error() throws IOException {
    String manual = Files.readString(manualPage(), StandardCharsets.UTF_8);
    String[] sections = manual.split("(?m)^## ");
    for (String name : List.of("Shim", "ConfigSource")) {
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

  @Test
  void es_d35_an_error_has_its_full_id_and_an_imported_type_is_written_into_each_document() throws IOException {
    String manual = Files.readString(manualPage(), StandardCharsets.UTF_8);
    Schema shim = read("Shim");
    for (ErrorDecl error : shim.errors()) {
      String id = shim.idOf(error.name());
      assertEquals("com.diamondq.tengri.shim." + error.name(), id);
    }
    assertTrue(manual.contains(shim.idOf("ComponentNotFound")), "the manual gives the full id of an error");
    Schema source = read("ConfigSource");
    assertTrue(source.types().stream().noneMatch(t -> t.name().equals("ConfigEntryDescription")),
      "ConfigSource imports ConfigEntryDescription");
    assertTrue(source.imports().stream().anyMatch(i -> i.toString().contains("com.diamondq.tengri.common.Common")),
      "ConfigSource imports Common");
    String[] sections = manual.split("(?m)^## ");
    String imported = null;
    for (String candidate : sections)
      if (candidate.startsWith("Imported types and the id of an error"))
        imported = candidate;
    assertTrue(imported != null, "the manual has a section on imported types");
    assertTrue(imported.contains("written into the document of each contract"), imported);
    assertTrue(imported.contains("package com.diamondq.tengri.configsource;"), "the Protobuf package");
    assertTrue(imported.contains("`ConfigEntryDescription`") && imported.contains("`Common`"), imported);
  }

  /** The manual page, found by walking up from the working directory of the test. */
  private static Path manualPage() {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null) {
      Path page = dir.resolve("manual").resolve("contract-schema-mappings.md");
      if (Files.exists(page))
        return page;
      dir = dir.getParent();
    }
    throw new AssertionError("manual/contract-schema-mappings.md not found");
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
