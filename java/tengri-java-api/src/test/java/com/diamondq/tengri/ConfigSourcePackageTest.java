package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.diamondq.tengri.configsource.ConfigSource;
import org.junit.jupiter.api.Test;

/**
 * JH-D48: the Java package of ConfigSource is the default package of its id.
 */
class ConfigSourcePackageTest {

  @Test
  void jh_d48_config_source_is_in_the_package_configsource_with_its_id() {
    assertEquals("com.diamondq.tengri.configsource", ConfigSource.class.getPackageName());
    Contract contract = ConfigSource.class.getAnnotation(Contract.class);
    assertEquals("com.diamondq.tengri.configsource.ConfigSource", contract.value());
  }
}
