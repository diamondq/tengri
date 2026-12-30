package com.diamondq.tengri.schema.generator.reader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.MethodOutput;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import org.junit.jupiter.api.Test;

/**
 * ES-D1: a schema is YAML in the shape that tengri defines.
 */
class SchemaReaderTest {

  private static final String VALID = """
    namespace: com.acme
    contract: Store
    types:
      Color: {enum: [red, green]}
      Point:
        record:
          x: int
          y: int
    errors:
      NotFound: {checked: true, message: "not found", fields: {id: text}}
    capabilities:
      maxItems: int
    methods:
      find:
        params:
          - {name: id, type: text}
          - {name: color, type: Color, optional: true}
        returns: Point
        errors: [NotFound]
      ping: {}
    """;

  @Test
  void es_d1_valid_schema_is_read_into_the_model() {
    Schema schema = SchemaReader.read(VALID);
    assertEquals("Store", schema.name());
    assertEquals(2, schema.types().size());
    assertEquals(new EnumDecl("Color", java.util.List.of("red", "green"), schema.types().get(0).position()),
      schema.types().get(0));
    RecordDecl point = assertInstanceOf(RecordDecl.class, schema.types().get(1));
    assertEquals("y", point.fields().get(1).name());
    assertEquals("int", point.fields().get(1).type());
    assertTrue(schema.errors().get(0).checked());
    assertEquals("text", schema.errors().get(0).fields().get(0).type());
    assertEquals("maxItems", schema.capabilities().get(0).name());
    MethodDecl find = schema.methods().get(0);
    assertEquals(2, find.parameters().size());
    assertTrue(find.parameters().get(1).optional());
    assertEquals(new MethodOutput.SingleOutput("Point"), find.output());
    assertEquals(java.util.List.of("NotFound"), find.errors());
    assertEquals(new MethodOutput.NoOutput(), schema.methods().get(1).output());
  }

  @Test
  void es_d9_streaming_method_is_refused_with_its_position() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\nmethods:\n  watch:\n    returns: int\n    stream: int\n"));
    assertTrue(e.getMessage().contains("streaming is not in this version"), e.getMessage());
    assertEquals(6, e.position().line());
  }

  @Test
  void es_d9_plain_method_is_read_as_before() {
    Schema schema = SchemaReader.read("namespace: com.acme\ncontract: A\nmethods:\n  get: {returns: int}\n  ping: {}\n");
    assertEquals(new MethodOutput.SingleOutput("int"), schema.methods().get(0).output());
    assertEquals(new MethodOutput.NoOutput(), schema.methods().get(1).output());
  }

  @Test
  void es_d1_text_that_is_not_yaml_is_refused_with_its_line() {
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read("namespace: com.acme\ncontract: A\nmethods: [\n"));
    assertTrue(e.getMessage().contains("not valid YAML"), e.getMessage());
    assertTrue(e.position().line() >= 2, e.getMessage());
  }

  @Test
  void es_d1_unknown_key_is_refused_with_its_line() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\nmethods:\n  go:\n    bogus: 1\n"));
    assertEquals(5, e.position().line());
    assertTrue(e.getMessage().contains("unknown key 'bogus'"), e.getMessage());
  }

  @Test
  void es_d1_missing_contract_wrong_kind_and_empty_are_refused() {
    assertTrue(assertThrows(SchemaException.class, () -> SchemaReader.read("namespace: com.acme\ntypes: {}\n")).getMessage()
      .contains("'contract'"));
    SchemaException wrong = assertThrows(SchemaException.class, () -> SchemaReader.read("namespace: com.acme\ncontract: A\ntypes: [x]\n"));
    assertEquals(3, wrong.position().line());
    assertTrue(assertThrows(SchemaException.class, () -> SchemaReader.read("")).getMessage().contains("empty"));
  }

  @Test
  void es_d1_type_needs_exactly_one_of_enum_and_record() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\ntypes:\n  T: {enum: [a], record: {x: int}}\n"));
    assertEquals(4, e.position().line());
  }

  @Test
  void es_d1_error_must_say_checked_and_duplicate_keys_are_refused() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\nerrors:\n  E: {message: m}\n"));
    assertTrue(e.getMessage().contains("checked"), e.getMessage());
    SchemaException dup = assertThrows(SchemaException.class,
      () -> SchemaReader.read("namespace: com.acme\ncontract: A\nmethods:\n  a: {}\n  a: {}\n"));
    assertEquals(5, dup.position().line());
  }
}
