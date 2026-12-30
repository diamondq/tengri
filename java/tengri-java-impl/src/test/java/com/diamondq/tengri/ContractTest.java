package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.diamondq.tengri.shim.Shim;
import org.junit.jupiter.api.Test;

/**
 * JH-D20: a generated contract carries the annotation with the contract id of its schema.
 */
class ContractTest {

  @Test
  void jh_d20_the_generated_shim_contract_carries_its_schema_id() {
    Contract annotation = Shim.class.getAnnotation(Contract.class);
    assertEquals("com.diamondq.tengri.shim.Shim", annotation.value());
  }

  @Test
  void jh_d20_a_class_without_the_annotation_has_no_contract_id() {
    assertNull(String.class.getAnnotation(Contract.class));
  }
}
