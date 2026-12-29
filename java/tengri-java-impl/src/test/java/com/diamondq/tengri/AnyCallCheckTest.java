package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * JH-D35 point 2: the tag check of the any parameters and results of a call, from the declared types of the method.
 */
class AnyCallCheckTest {

  /** A record that the contract declares, with an any. */
  record Box(Object content, List<Object> more) {
  }

  /** A record that the contract does not declare (another package would be needed), so only its any is checked. */
  interface Component {
    Object plain(Object a);

    @Nullable
    Object maybe(@Nullable Object a);

    List<Object> list(List<Object> a);

    Map<String, Object> map(Map<String, Object> a);

    Optional<Object> optional(Optional<Object> a);

    Box box(Box a);

    Map<String, List<Optional<Box>>> deep(Map<String, List<Optional<Box>>> a);

    void none();

    String text(String a);
  }

  private static Method method(String name) throws Exception {
    for (Method method : Component.class.getMethods())
      if (method.getName().equals(name))
        return method;
    throw new IllegalArgumentException(name);
  }

  private static void args(String name, Object value) throws Exception {
    AnyCallCheck.arguments(method(name), new Object[] {value});
  }

  @Test
  void jh_d35_a_bad_any_argument_is_refused() throws Exception {
    assertDoesNotThrow(() -> args("plain", 1L));
    assertDoesNotThrow(() -> args("plain", List.of("a", 2L)));
    assertThrows(TengriInvalidCallException.class, () -> args("plain", 1));
    assertThrows(TengriInvalidCallException.class, () -> args("plain", new Object()));
    assertThrows(TengriInvalidCallException.class, () -> args("plain", null));
    assertDoesNotThrow(() -> args("maybe", null));
    assertThrows(TengriInvalidCallException.class, () -> args("maybe", 1.5f));
    assertDoesNotThrow(() -> AnyCallCheck.arguments(method("none"), null));
    assertDoesNotThrow(() -> args("text", "anything"));
  }

  @Test
  void jh_d35_a_bad_any_result_is_refused() throws Exception {
    assertDoesNotThrow(() -> AnyCallCheck.result(method("plain"), "x"));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.result(method("plain"), 7));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.result(method("plain"), null));
    assertDoesNotThrow(() -> AnyCallCheck.result(method("maybe"), null));
    assertDoesNotThrow(() -> AnyCallCheck.result(method("none"), null));
    TengriInvalidCallException e = assertThrows(TengriInvalidCallException.class,
      () -> AnyCallCheck.result(method("plain"), 7));
    assertTrue(e.getMessage().contains("result of plain"), e.getMessage());
  }

  @Test
  void jh_d35_a_result_read_from_the_envelope_only_refuses_a_missing_any() throws Exception {
    assertDoesNotThrow(() -> AnyCallCheck.resultRead(method("plain"), 7));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.resultRead(method("plain"), null));
    assertDoesNotThrow(() -> AnyCallCheck.resultRead(method("maybe"), null));
    assertDoesNotThrow(() -> AnyCallCheck.resultRead(method("none"), null));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.resultRead(method("list"),
      new java.util.ArrayList<>(java.util.Arrays.asList(1L, null))));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.resultRead(method("box"), new Box(null, List.of())));
  }

  @Test
  void jh_d35_a_bad_any_inside_a_list_a_map_and_an_optional_is_refused() throws Exception {
    assertDoesNotThrow(() -> args("list", List.of(1L, "a")));
    assertThrows(TengriInvalidCallException.class, () -> args("list", List.of(1L, 2)));
    assertDoesNotThrow(() -> args("map", Map.of("k", 1L)));
    assertThrows(TengriInvalidCallException.class, () -> args("map", Map.of("k", 1)));
    assertDoesNotThrow(() -> args("optional", Optional.empty()));
    assertDoesNotThrow(() -> args("optional", Optional.of(1L)));
    assertThrows(TengriInvalidCallException.class, () -> args("optional", Optional.of(1)));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.result(method("list"), List.of(1)));
  }

  @Test
  void jh_d35_a_bad_any_inside_a_record_is_refused() throws Exception {
    assertDoesNotThrow(() -> args("box", new Box(1L, List.of("a"))));
    assertDoesNotThrow(() -> args("box", new Box(new Box(1L, List.of()), List.of())));
    assertThrows(TengriInvalidCallException.class, () -> args("box", new Box(1, List.of())));
    assertThrows(TengriInvalidCallException.class, () -> args("box", new Box(1L, List.of(2))));
    assertDoesNotThrow(() -> args("deep", Map.of("k", List.of(Optional.of(new Box(1L, List.of()))))));
    assertThrows(TengriInvalidCallException.class,
      () -> args("deep", Map.of("k", List.of(Optional.of(new Box("a", List.of(3)))))));
    assertThrows(TengriInvalidCallException.class, () -> AnyCallCheck.result(method("box"), new Box(1, List.of())));
  }
}
