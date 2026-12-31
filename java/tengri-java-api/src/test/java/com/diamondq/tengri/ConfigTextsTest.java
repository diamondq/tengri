package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * EO-D43 point 2 and JH-D66 point 1: the encoding of a list in the value of a texts entry.
 */
class ConfigTextsTest {

  private static void roundTrip(List<String> items) {
    assertEquals(items, ConfigTexts.decode(ConfigTexts.encode(items)));
  }

  @Test
  void jh_d66_the_api_has_encode_and_decode_and_eo_d43_a_list_is_one_item_on_each_line() {
    assertEquals("a\nb\n", ConfigTexts.encode(List.of("a", "b")));
    roundTrip(List.of("a", "b"));
  }

  @Test
  void eo_d43_the_escapes_round_trip() {
    assertEquals("a\\nb\\rc\\\\d\n", ConfigTexts.encode(List.of("a\nb\rc\\d")));
    roundTrip(List.of("a\nb\rc\\d", "\\n", "C:\\folder\\x"));
  }

  @Test
  void eo_d43_the_empty_list_is_the_empty_text() {
    assertEquals("", ConfigTexts.encode(List.of()));
    assertEquals(List.of(), ConfigTexts.decode(""));
  }

  @Test
  void eo_d43_a_list_of_one_empty_item_is_a_single_newline() {
    assertEquals("\n", ConfigTexts.encode(List.of("")));
    assertEquals(List.of(""), ConfigTexts.decode("\n"));
    roundTrip(List.of("", "a", ""));
  }

  @Test
  void eo_d43_a_reader_accepts_crlf_and_cr_as_a_line_end() {
    assertEquals(List.of("a", "b", "c"), ConfigTexts.decode("a\r\nb\rc\n"));
    assertEquals(List.of("a", "", "b"), ConfigTexts.decode("a\r\n\r\nb"));
  }

  @Test
  void eo_d43_a_last_item_with_no_newline_is_read_and_a_final_newline_is_no_extra_item() {
    assertEquals(List.of("a", "b"), ConfigTexts.decode("a\nb"));
    assertEquals(List.of("a", "b"), ConfigTexts.decode("a\nb\n"));
  }

  @Test
  void eo_d43_a_bad_escape_is_an_error() {
    assertThrows(TengriInvalidCallException.class, () -> ConfigTexts.decode("a\\x\n"));
    assertThrows(TengriInvalidCallException.class, () -> ConfigTexts.decode("C:\\folder\n"));
    assertThrows(TengriInvalidCallException.class, () -> ConfigTexts.decode("a\\"));
  }
}
