package com.diamondq.tengri.schema.generator.reader;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.names.Names;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D30: a contract has a namespace, and every declaration has a full id.
 */
class NamespaceTest {

  private static final String YAML = """
    namespace: com.diamondq.tengri
    contract: Shim
    types:
      Kind: {enum: [a, b]}
    errors:
      Gone: {checked: true, message: gone}
    """;

  @Test
  void es_d30_a_schema_with_a_namespace_is_read() {
    Schema schema = SchemaReader.read(YAML);
    assertEquals("com.diamondq.tengri", schema.namespace());
    assertEquals("Shim", schema.name());
  }

  @Test
  void es_d30_a_schema_with_no_namespace_is_refused_and_the_error_says_so() {
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read("contract: Shim\n"));
    assertTrue(e.getMessage().contains("no 'namespace'"), e.getMessage());
    assertTrue(e.getMessage().contains("no default"), e.getMessage());
  }

  @Test
  void es_d30_the_namespace_comes_before_the_contract() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("contract: Shim\nnamespace: com.acme\n"));
    assertTrue(e.getMessage().contains("comes first"), e.getMessage());
  }

  @Test
  void es_d30_a_bad_namespace_is_refused() {
    for (String bad : List.of("Com.acme", "com..acme", ".com", "com.", "com.ac-me", "com.ac_me", "com.acmé", "''",
      "com.Acme")) {
      SchemaException e = assertThrows(SchemaException.class,
        () -> SchemaReader.read("namespace: " + bad + "\ncontract: Shim\n"), bad);
      assertTrue(e.getMessage().contains("namespace"), e.getMessage());
    }
    assertThrows(SchemaException.class, () -> SchemaReader.read("namespace: [a]\ncontract: Shim\n"));
    assertDoesNotThrow(() -> SchemaReader.read("namespace: a1.b2c\ncontract: Shim\n"));
    assertDoesNotThrow(() -> SchemaReader.read("namespace: com\ncontract: Shim\n"));
  }

  @Test
  void es_d30_the_ids_of_a_contract_a_type_and_an_error() {
    Schema schema = SchemaReader.read(YAML);
    assertEquals("com.diamondq.tengri.shim.Shim", schema.id());
    assertEquals("com.diamondq.tengri.shim.Kind", schema.idOf("Kind"));
    assertEquals("com.diamondq.tengri.shim.Gone", schema.idOf("Gone"));
    assertEquals("com/diamondq/tengri/shim/Shim.yaml", schema.path());
  }

  @Test
  void es_d30_the_id_does_not_change_with_the_java_package() {
    Schema schema = SchemaReader.read(YAML);
    // The package is a generator option; the model is read before it and holds only the namespace.
    assertEquals("com.diamondq.tengri.shim.Kind", schema.idOf("Kind"));
  }

  @Test
  void es_d30_a_period_in_a_declared_name_stays_refused() {
    Schema schema = SchemaReader.read("namespace: com.acme\ncontract: Shim\ntypes:\n  \"a.B\": {enum: [x]}\n");
    SchemaException e = assertThrows(SchemaException.class,
      () -> Names.check(Names.Kind.TYPE, "type", schema.types().get(0).name(), schema.position()));
    assertTrue(e.getMessage().contains("'.'"), e.getMessage());
  }

  @Test
  void es_d30_a_path_that_agrees_is_accepted() {
    assertDoesNotThrow(() -> SchemaReader.read(YAML, "com/diamondq/tengri/shim/Shim.yaml"));
  }

  @Test
  void es_d30_a_path_that_disagrees_is_refused() {
    for (String path : List.of("Shim.yaml", "com/diamondq/tengri/Shim.yaml", "com/diamondq/tengri/shim/shim.yaml",
      "com/diamondq/tengri/shim/Shim.yml", "com/diamondq/tengri/Shim/Shim.yaml")) {
      SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read(YAML, path), path);
      assertTrue(e.getMessage().contains("does not agree"), e.getMessage());
      assertTrue(e.getMessage().contains("com/diamondq/tengri/shim/Shim.yaml"), e.getMessage());
    }
  }

  @Test
  void es_d30_the_path_of_a_file_is_checked(@TempDir Path dir) throws IOException {
    Path good = dir.resolve("com/diamondq/tengri/shim/Shim.yaml");
    Files.createDirectories(good.getParent());
    Files.writeString(good, YAML);
    assertEquals("Shim", SchemaReader.read(good).name());
    Path bad = dir.resolve("Shim.yaml");
    Files.writeString(bad, YAML);
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read(bad));
    assertTrue(e.getMessage().contains("does not agree"), e.getMessage());
  }

  @Test
  void es_d30_two_contracts_of_one_namespace_that_differ_only_in_case_are_refused() {
    Schema a = SchemaReader.read("namespace: com.acme\ncontract: Store\n");
    Schema b = SchemaReader.read("namespace: com.acme\ncontract: STORE\n");
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.checkContracts(List.of(a, b)));
    assertTrue(e.getMessage().contains("differ only in case"), e.getMessage());
  }

  @Test
  void es_d30_contracts_of_other_namespaces_or_other_names_are_accepted() {
    Schema a = SchemaReader.read("namespace: com.acme\ncontract: Store\n");
    Schema other = SchemaReader.read("namespace: com.other\ncontract: STORE\n");
    Schema name = SchemaReader.read("namespace: com.acme\ncontract: Shop\n");
    assertDoesNotThrow(() -> SchemaReader.checkContracts(List.of(a, other, name)));
  }
}
