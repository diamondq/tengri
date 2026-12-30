package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.descriptor.Descriptor;
import com.diamondq.tengri.schema.generator.descriptor.DescriptorFile;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import org.junit.jupiter.api.Test;

/**
 * ES-D27: the words of the schema language are contract, component and instance. The old keys and the old type are
 * not read, and there is no alias.
 */
class SchemaLanguageTest {

  private static final Position POS = new Position(1, 1);

  @Test
  void es_d27_a_schema_starts_with_the_key_contract() {
    assertEquals("Store", SchemaReader.read("namespace: com.acme\ncontract: Store\n").name());
  }

  @Test
  void es_d27_a_schema_with_the_old_key_interface_is_refused() {
    SchemaException e = assertThrows(SchemaException.class, () -> SchemaReader.read("interface: Store\n"));
    assertTrue(e.getMessage().contains("interface"), e.getMessage());
  }

  @Test
  void es_d27_a_descriptor_has_the_keys_component_and_contract() {
    Descriptor d = DescriptorFile.read("component: p\ncontract: com.acme.store.Store\ncapabilities: {}\n");
    assertEquals("p", d.componentId());
    assertEquals("com.acme.store.Store", d.contractId());
    String written = DescriptorFile.write(d);
    assertTrue(written.startsWith("component: "), written);
    assertTrue(written.contains("\ncontract: "), written);
  }

  @Test
  void es_d27_a_descriptor_with_the_old_keys_is_refused() {
    assertThrows(SchemaException.class, () -> DescriptorFile.read("plugin: p\ninterface: Store\ncapabilities: {}\n"));
    assertThrows(SchemaException.class, () -> DescriptorFile.read("component: p\ninterface: Store\n"));
    assertThrows(SchemaException.class, () -> DescriptorFile.read("plugin: p\ncontract: Store\n"));
  }

  @Test
  void es_d27_the_result_type_is_instance_of_a_contract() {
    assertEquals(new TypeExpr.Instance("Store"), TypeParser.parse("instance(Store)", POS));
  }

  @Test
  void es_d27_the_old_result_type_plugin_is_not_read() {
    assertThrows(SchemaException.class, () -> TypeParser.parse("plugin(Store)", POS));
  }
}
