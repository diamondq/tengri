package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ComponentReturnHostTest.Medialy;
import com.diamondq.tengri.ComponentReturnHostTest.ProxyShim;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ConfigInvalidException;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * EO-D43 point 1 and ES-D38: the host checks every config value against the kind of its entry, for every shim.
 */
class ConfigKindCheckTest {

  private static ConfigEntryDescription entry(ConfigEntryKind kind) {
    return new ConfigEntryDescription("value", "A value", kind, false, false, null, null, null, null);
  }

  private static ConfigInvalidException invalid(ConfigEntryKind kind, String value) {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(kind));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    TengriException e = assertThrows(TengriException.class, () -> tengri.finder(Medialy.class)
      .acquire("(x=true)", StartPolicy.ALWAYS, new ComponentConfig(Map.of("value", value))));
    ConfigInvalidException cause = assertInstanceOf(ConfigInvalidException.class, e.getCause());
    assertTrue(shim.starts.isEmpty(), "the shim is not called");
    return cause;
  }

  private static void accepted(ConfigEntryKind kind, String value) {
    ProxyShim shim = new ProxyShim();
    shim.entries.add(entry(kind));
    Tengri tengri = ComponentReturnHostTest.host(shim);
    tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS, new ComponentConfig(Map.of("value", value)))
      .orElseThrow();
    assertEquals(value, shim.starts.get(0).settings().get("value"));
  }

  @Test
  void es_d38_the_kind_decimal_is_in_the_config_entry_kind() {
    assertEquals(ConfigEntryKind.decimal, ConfigEntryKind.fromName("decimal"));
  }

  @Test
  void eo_d43_a_bad_flag_is_config_invalid_and_names_the_entry() {
    assertEquals("value", invalid(ConfigEntryKind.flag, "yes").entry());
    assertEquals("value", invalid(ConfigEntryKind.flag, "TRUE").entry());
    accepted(ConfigEntryKind.flag, "true");
    accepted(ConfigEntryKind.flag, "false");
  }

  @Test
  void eo_d43_a_bad_number_is_config_invalid_and_names_the_entry() {
    assertEquals("value", invalid(ConfigEntryKind.number, "abc").entry());
    assertEquals("value", invalid(ConfigEntryKind.number, "1.5").entry());
    accepted(ConfigEntryKind.number, "-42");
  }

  @Test
  void es_d38_a_bad_decimal_is_config_invalid_and_names_the_entry() {
    for (String bad : new String[] {"NaN", "Infinity", "-Infinity", "1e5", "1E-3", "", "1,5", "1 000", ".", "+", "1.2.3",
      "abc", "0x10"}) {
      assertEquals("value", invalid(ConfigEntryKind.decimal, bad).entry(), bad);
    }
  }

  @Test
  void es_d38_a_decimal_with_a_sign_and_a_point_is_accepted() {
    for (String good : new String[] {"0", "12", "-12", "+12", "1.5", "-0.25", ".5", "5.", "123456789012345678901234567890.1"}) {
      accepted(ConfigEntryKind.decimal, good);
    }
  }

  @Test
  void eo_d43_a_bad_texts_value_is_config_invalid_and_names_the_entry() {
    assertEquals("value", invalid(ConfigEntryKind.texts, "C:\\folder\n").entry());
    assertEquals("value", invalid(ConfigEntryKind.texts, "a\\").entry());
    accepted(ConfigEntryKind.texts, "a\nb\n");
    accepted(ConfigEntryKind.texts, "C:\\\\folder\n");
    accepted(ConfigEntryKind.texts, "");
  }

  @Test
  void eo_d43_a_text_value_is_not_checked() {
    accepted(ConfigEntryKind.text, "C:\\folder\\x");
  }
}
