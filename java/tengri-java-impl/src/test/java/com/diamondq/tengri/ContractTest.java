package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.diamondq.tengri.shim.PluginShim;
import org.junit.jupiter.api.Test;

/**
 * JH-D20: a generated plugin interface carries the annotation with the interface id of its schema.
 */
class ContractTest {

  @Test
  void jh_d20_the_generated_plugin_shim_interface_carries_its_schema_id() {
    Contract annotation = PluginShim.class.getAnnotation(Contract.class);
    assertEquals("PluginShim", annotation.value());
  }

  @Test
  void jh_d20_a_class_without_the_annotation_has_no_interface_id() {
    assertNull(String.class.getAnnotation(Contract.class));
  }
}
