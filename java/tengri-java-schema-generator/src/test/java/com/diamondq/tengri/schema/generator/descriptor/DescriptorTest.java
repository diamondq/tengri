package com.diamondq.tengri.schema.generator.descriptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D6: the descriptor file of a component names the component id, the contract id and the capabilities.
 */
class DescriptorTest {

  private static final Schema SCHEMA = SchemaReader.read("""
    namespace: com.acme
    contract: Store
    capabilities:
      secure: bool
      maxItems: int
      region: text
      formats: "[text]"
    """);

  private static Map<String, Object> values() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("secure", true);
    values.put("maxItems", 100L);
    values.put("region", "eu \"west\"\n1");
    values.put("formats", List.of("json", "true", "12"));
    return values;
  }

  @Test
  void es_d6_written_and_read_back() throws IOException {
    Descriptor descriptor = new Descriptor("store-eu", "com.acme.store.Store", values());
    Descriptor back = DescriptorFile.read(DescriptorFile.write(descriptor));
    assertEquals(descriptor.componentId(), back.componentId());
    assertEquals(descriptor.contractId(), back.contractId());
    assertEquals(descriptor.capabilities(), back.capabilities());
    assertTrue(DescriptorFile.write(descriptor).indexOf('\r') < 0);
  }

  @Test
  void es_d6_file_is_read_and_checked_without_the_instance(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("store.descriptor.yaml");
    DescriptorFile.write(new Descriptor("store-eu", "com.acme.store.Store", values()), file);
    Descriptor read = DescriptorFile.read(file);
    read.check(SCHEMA);
    assertEquals(100L, read.capabilities().get("maxItems"));
  }

  @Test
  void es_d6_hand_written_descriptor_is_read() {
    Descriptor d = DescriptorFile.read("component: p\ncontract: com.acme.store.Store\ncapabilities:\n  secure: false\n  maxItems: 5\n"
      + "  region: 'true'\n  formats: [a, b]\n");
    d.check(SCHEMA);
    assertEquals("true", d.capabilities().get("region"));
  }

  @Test
  void es_d6_missing_component_id_is_refused() {
    SchemaException e = assertThrows(SchemaException.class, () -> DescriptorFile.read("contract: com.acme.store.Store\n"));
    assertTrue(e.getMessage().contains("no 'component'"), e.getMessage());
  }

  @Test
  void es_d6_missing_contract_id_is_refused() {
    SchemaException e = assertThrows(SchemaException.class, () -> DescriptorFile.read("component: p\n"));
    assertTrue(e.getMessage().contains("no 'contract'"), e.getMessage());
  }

  @Test
  void es_d6_blank_id_is_refused() {
    assertThrows(SchemaException.class, () -> DescriptorFile.read("component: ''\ncontract: com.acme.store.Store\n"));
  }

  @Test
  void es_d6_unknown_key_and_bad_yaml_are_refused() {
    assertThrows(SchemaException.class, () -> DescriptorFile.read("component: p\ncontract: com.acme.store.Store\nextra: 1\n"));
    assertThrows(SchemaException.class, () -> DescriptorFile.read("component: [\n"));
    assertThrows(SchemaException.class, () -> DescriptorFile.read(""));
  }

  @Test
  void es_d6_capability_of_the_wrong_type_is_refused() {
    Map<String, Object> values = values();
    values.put("maxItems", "many");
    Descriptor d = new Descriptor("p", "com.acme.store.Store", values);
    SchemaException e = assertThrows(SchemaException.class, () -> d.check(SCHEMA));
    assertTrue(e.getMessage().contains("maxItems") && e.getMessage().contains("int"), e.getMessage());
    Map<String, Object> list = values();
    list.put("formats", List.of(1L));
    assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.store.Store", list).check(SCHEMA));
  }

  @Test
  void es_d6_capability_of_the_wrong_type_in_a_file_is_refused() {
    Descriptor d = DescriptorFile.read("component: p\ncontract: com.acme.store.Store\ncapabilities:\n  secure: yes please\n  maxItems: 5\n"
      + "  region: x\n  formats: []\n");
    assertThrows(SchemaException.class, () -> d.check(SCHEMA));
  }

  @Test
  void es_d6_unknown_missing_and_other_contract_are_refused() {
    Map<String, Object> extra = values();
    extra.put("other", 1L);
    assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.store.Store", extra).check(SCHEMA));
    Map<String, Object> missing = values();
    missing.remove("region");
    assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.store.Store", missing).check(SCHEMA));
    assertThrows(SchemaException.class, () -> new Descriptor("p", "com.acme.other.Other", values()).check(SCHEMA));
  }

  @Test
  void es_d30_a_short_contract_id_is_refused() {
    SchemaException e = assertThrows(SchemaException.class, () -> new Descriptor("p", "Store", values()).check(SCHEMA));
    assertTrue(e.getMessage().contains("com.acme.store.Store"), e.getMessage());
  }

  @Test
  void es_d6_no_capabilities() {
    Schema none = SchemaReader.read("namespace: com.acme\ncontract: Plain\n");
    Descriptor d = DescriptorFile.read(DescriptorFile.write(new Descriptor("p", "com.acme.plain.Plain", Map.of())));
    d.check(none);
    assertTrue(d.capabilities().isEmpty());
  }
}
