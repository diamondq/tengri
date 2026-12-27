package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * JH-D4, JH-D5, JH-D6, JH-D7, JH-D14, EO-D3 and EO-D9: the Java host API.
 */
class TengriHostApiTest {

  /** A fake plugin interface. */
  interface Greeter {
    String greet();
  }

  /** A fake shim: it supplies the plugins, and can change its list. */
  static final class FakeShim implements TengriPluginSource {
    final List<Greeter> available = new ArrayList<>();
    String lastCriteria;

    @Override
    public <T> List<T> find(Class<T> pluginInterface, String criteria) {
      lastCriteria = criteria;
      List<T> result = new ArrayList<>();
      if (pluginInterface == Greeter.class) {
        for (Greeter greeter : available) {
          result.add(pluginInterface.cast(greeter));
        }
      }
      return result;
    }
  }

  @Test
  void jh_d6_jh_d14_provider_comes_from_a_built_object() {
    FakeShim shim = new FakeShim();
    shim.available.add(() -> "hello");
    Tengri tengri = Tengri.builder().source(shim).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    List<Greeter> found = provider.find("(&(gpu=true))");
    assertEquals(1, found.size());
    assertEquals("hello", found.get(0).greet());
    assertEquals("(&(gpu=true))", shim.lastCriteria);
  }

  @Test
  void jh_d6_two_objects_share_no_state() {
    FakeShim first = new FakeShim();
    first.available.add(() -> "one");
    Tengri a = Tengri.builder().source(first).build();
    Tengri b = Tengri.builder().build();
    assertNotSame(a, b);
    assertEquals(1, a.provider(Greeter.class).find("(x=1)").size());
    assertTrue(b.provider(Greeter.class).find("(x=1)").isEmpty());
  }

  @Test
  void eo_d9_second_find_sees_a_changed_list_and_the_first_is_a_snapshot() {
    FakeShim shim = new FakeShim();
    Tengri tengri = Tengri.builder().source(shim).build();
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    List<Greeter> before = provider.find("(x=1)");
    assertTrue(before.isEmpty());
    shim.available.add(() -> "late");
    assertTrue(before.isEmpty(), "the earlier list is a snapshot");
    assertEquals(1, provider.find("(x=1)").size());
  }

  @Test
  void jh_d14_provider_method_is_named_find() {
    boolean hasFind = false;
    for (Method method : TengriProvider.class.getDeclaredMethods()) {
      assertFalse(method.getName().equals("select"), "ES-D12: the method is find");
      hasFind |= method.getName().equals("find");
    }
    assertTrue(hasFind);
    assertEquals(1, TengriProvider.class.getTypeParameters().length);
  }

  @Test
  void jh_d7_invalid_call_raises_an_unchecked_error_at_once() {
    Tengri tengri = Tengri.builder().build();
    assertTrue(RuntimeException.class.isAssignableFrom(TengriException.class));
    assertThrows(TengriInvalidCallException.class, () -> tengri.provider(null));
    assertThrows(TengriInvalidCallException.class, () -> tengri.provider(String.class));
    assertThrows(TengriInvalidCallException.class, () -> Tengri.builder().source(null));
    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    assertThrows(TengriInvalidCallException.class, () -> provider.find(null));
    assertThrows(TengriInvalidCallException.class, () -> provider.find("  "));
  }

  @Test
  void jh_d7_unknown_method_raises_an_unchecked_error_at_once() {
    Tengri.requireMethod(Greeter.class, "greet");
    TengriUnknownMethodException e =
      assertThrows(TengriUnknownMethodException.class, () -> Tengri.requireMethod(Greeter.class, "nope"));
    assertEquals("nope", e.getMethodName());
    assertTrue(e instanceof RuntimeException);
    assertThrows(TengriInvalidCallException.class, () -> Tengri.requireMethod(Greeter.class, null));
  }

  @Test
  void eo_d3_host_api_has_no_way_to_name_a_placement() {
    List<String> names = new ArrayList<>();
    for (Class<?> type : List.of(Tengri.class, Tengri.Builder.class, TengriProvider.class, TengriPluginSource.class)) {
      for (Method method : type.getDeclaredMethods()) {
        names.add(method.getName().toLowerCase());
      }
    }
    for (String name : names) {
      assertFalse(name.contains("placement") || name.contains("embedded") || name.contains("process")
        || name.contains("remote"), "no method names a placement: " + name);
    }
  }

  @Test
  void jh_d4_jh_d5_host_part_names_no_module_system_and_does_not_discover() throws Exception {
    Path folder = Path.of("src/main/java/com/diamondq/tengri");
    assertTrue(Files.isDirectory(folder));
    try (Stream<Path> files = Files.list(folder)) {
      for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
        if (file.getFileName().toString().equals("package-info.java")) {
          continue;
        }
        String code = stripComments(Files.readString(file));
        assertFalse(code.contains("ServiceLoader"), file + " uses ServiceLoader");
        assertFalse(code.contains("java.lang.module"), file + " uses the module system");
        assertFalse(code.contains("org.osgi"), file + " uses OSGi");
        assertFalse(code.contains("ModuleLayer"), file + " uses module layers");
        assertFalse(code.contains("java.class.path"), file + " scans the class path");
        assertFalse(code.contains("URLClassLoader"), file + " makes a class loader");
      }
    }
    assertFalse(Files.exists(Path.of("src/main/java/module-info.java")), "no module-info.java");
  }

  private static String stripComments(String code) {
    return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }
}
