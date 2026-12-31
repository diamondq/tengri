package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JE-D1, JE-D2, JE-D3: the worked example of {@code manual/embedded-components.md}. Keep the two in step.
 */
class EmbeddedComponentManualExampleTest {

  @Contract("com.diamondq.tengri.test.Greeter")
  public interface Greeter {

    String greet();
  }

  /** The component author's class: it has a config entry, and it is closed when its instance stops. */
  static final class FriendlyGreeter
    implements Greeter, AutoCloseable {

    static int closes;

    private final String name;

    FriendlyGreeter(ComponentConfig config) {
      this.name = config.settings().getOrDefault("name", "world");
    }

    @Override
    public String greet() {
      return "Hello, " + name;
    }

    @Override
    public void close() {
      closes++;
    }
  }

  @Test
  void je_d1_the_worked_example_of_the_manual(@TempDir Path componentsFolder) {
    EmbeddedComponent friendly = EmbeddedComponent.of("friendly", Greeter.class,
      Map.of("language", new CapabilityValue(null, null, "en", null)),
      List.of(new ConfigEntryDescription("name", "Who to greet", ConfigEntryKind.text, false, false, "world", null, null, null)), false,
      true, FriendlyGreeter::new);

    Tengri tengri = Tengri.builder()
      .jarShimConfig(new ShimConfig(Map.of("folder", componentsFolder.toString())))
      .embeddedComponent(friendly)
      .build();

    ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
    Optional<InstanceEntry<Greeter>> got = finder.acquire("(language=en)", StartPolicy.IF_NONE,
      new ComponentConfig(Map.of("name", "Tengri")));
    assertEquals("Hello, Tengri", got.orElseThrow().instance().greet());

    // the same id again is refused
    assertThrows(TengriException.class, () -> tengri.embeddedComponent(friendly));

    // a later registration, with auto start
    tengri.embeddedComponent(EmbeddedComponent.of("german", Greeter.class,
      Map.of("language", new CapabilityValue(null, null, "de", null)), null, true, false,
      config -> (Greeter) () -> "Hallo"));
    assertEquals(1, finder.find("(language=de)").size());

    // stopping closes the owned object
    int before = FriendlyGreeter.closes;
    finder.stop(got.get());
    assertEquals(before + 1, FriendlyGreeter.closes);

    // removing stops the running instances of the component first
    tengri.removeEmbeddedComponent("german");
    assertTrue(finder.find("(language=de)").isEmpty());
  }
}
