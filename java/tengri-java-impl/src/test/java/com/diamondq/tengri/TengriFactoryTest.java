package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.PluginReturnHostTest.ChildShim;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JH-D37 points 3 and 4: {@code Tengri.builder()} finds the {@link TengriFactory} of the implementation with a
 * {@code ServiceLoader}, each {@code build()} makes a new object, and no factory or two factories is a
 * {@link TengriException}.
 */
class TengriFactoryTest {

  private static final String SERVICE = "META-INF/services/" + TengriFactory.class.getName();

  /** A factory for the tests of a class path with two factories. */
  public static final class FirstFactory
    implements TengriFactory {

    @Override
    public Tengri.Builder newBuilder() {
      return TengriImpl.builder();
    }
  }

  /** A second factory, so that the class path is ambiguous. */
  public static final class SecondFactory
    implements TengriFactory {

    @Override
    public Tengri.Builder newBuilder() {
      return TengriImpl.builder();
    }
  }

  /**
   * A class loader that sees the classes of the tests but only the service files that the test gives it, so that the
   * factory of the implementation is not found.
   */
  private static final class ServicesLoader
    extends ClassLoader {

    private final List<URL> services;

    ServicesLoader(List<URL> services) {
      super(TengriFactoryTest.class.getClassLoader());
      this.services = services;
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
      return SERVICE.equals(name) ? Collections.enumeration(services) : Collections.emptyEnumeration();
    }
  }

  private static ClassLoader loaderWith(Path folder, String... lines) throws IOException {
    Path file = Files.createTempFile(folder, "services", ".txt");
    Files.writeString(file, String.join("\n", lines) + "\n");
    return new ServicesLoader(List.of(file.toUri().toURL()));
  }

  @Test
  void jh_d37_the_factory_of_the_implementation_is_found() {
    TengriFactory factory = TengriFactories.find(null);
    assertInstanceOf(TengriFactoryImpl.class, factory);
    Tengri.Builder builder = Tengri.builder();
    assertNotNull(builder);
    assertInstanceOf(TengriImpl.Builder.class, builder);
  }

  @Test
  void jh_d37_each_build_makes_a_new_object() {
    TengriImpl.Builder builder =
      (TengriImpl.Builder) Tengri.builder().configurationLookup(false);
    builder.shimForTest("fake", new ChildShim(), new PluginShimConfig(Map.of()));
    Tengri first = builder.build();
    Tengri second = builder.build();
    assertNotSame(first, second);
    assertInstanceOf(TengriImpl.class, first);
    first.close();
    second.close();
  }

  @Test
  void jh_d37_each_call_of_builder_makes_a_new_builder() {
    assertNotSame(Tengri.builder(), Tengri.builder());
  }

  @Test
  void jh_d37_no_factory_is_a_tengri_exception_that_names_the_module(@TempDir Path folder) throws IOException {
    ClassLoader loader = loaderWith(folder);
    TengriException e = assertThrows(TengriException.class, () -> TengriFactories.find(loader, loader));
    assertTrue(e.getMessage().contains("tengri-java-impl"), e.getMessage());
  }

  @Test
  void jh_d37_two_factories_are_a_tengri_exception_that_names_both(@TempDir Path folder) throws IOException {
    ClassLoader loader = loaderWith(folder, FirstFactory.class.getName(), SecondFactory.class.getName());
    TengriException e = assertThrows(TengriException.class, () -> TengriFactories.find(loader, loader));
    assertTrue(e.getMessage().contains(FirstFactory.class.getName()), e.getMessage());
    assertTrue(e.getMessage().contains(SecondFactory.class.getName()), e.getMessage());
  }

  @Test
  void jh_d37_one_registered_factory_is_chosen(@TempDir Path folder) throws IOException {
    ClassLoader loader = loaderWith(folder, SecondFactory.class.getName());
    assertEquals(SecondFactory.class, TengriFactories.find(loader, loader).getClass());
  }

  @Test
  void jh_d37_a_factory_that_cannot_be_made_is_a_tengri_exception(@TempDir Path folder) throws IOException {
    ClassLoader loader = loaderWith(folder, "com.diamondq.tengri.NoSuchFactory");
    assertThrows(TengriException.class, () -> TengriFactories.find(loader, loader));
  }

  @Test
  void jh_d39_the_api_loader_is_used_when_the_context_loader_has_none(@TempDir Path folder) throws IOException {
    ClassLoader empty = loaderWith(folder);
    assertInstanceOf(TengriFactoryImpl.class, TengriFactories.find(empty));
    ClassLoader second = loaderWith(folder, SecondFactory.class.getName());
    assertEquals(SecondFactory.class, TengriFactories.find(empty, second).getClass());
  }

  @Test
  void jh_d39_the_context_loader_wins_when_it_has_a_factory(@TempDir Path folder) throws IOException {
    ClassLoader context = loaderWith(folder, FirstFactory.class.getName());
    ClassLoader api = loaderWith(folder, SecondFactory.class.getName());
    assertEquals(FirstFactory.class, TengriFactories.find(context, api).getClass());
  }

  @Test
  void jh_d39_a_factory_that_both_loaders_see_is_one_factory(@TempDir Path folder) throws IOException {
    ClassLoader both = loaderWith(folder, SecondFactory.class.getName());
    assertEquals(SecondFactory.class, TengriFactories.find(both, both).getClass());
    assertEquals(SecondFactory.class, TengriFactories.find(both, loaderWith(folder, SecondFactory.class.getName()))
      .getClass());
  }

  @Test
  void jh_d39_a_null_context_loader_uses_the_api_loader() {
    assertInstanceOf(TengriFactoryImpl.class, TengriFactories.find(null));
  }
}
