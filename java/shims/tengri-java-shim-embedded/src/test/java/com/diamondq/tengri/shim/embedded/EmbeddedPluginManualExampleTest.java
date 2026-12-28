package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInstance;
import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriProvider;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JE-D1, JE-D2, JE-D3: the worked example of {@code manual/embedded-plugins.md}. Keep the two in step.
 */
class EmbeddedPluginManualExampleTest {

  @TengriInterface("Greeter")
  public interface Greeter {

    String greet();
  }

  /** The plugin author's class: it has a config entry, and it is closed when its instance stops. */
  static final class FriendlyGreeter
    implements Greeter, AutoCloseable {

    static int closes;

    private final String name;

    FriendlyGreeter(PluginConfig config) {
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
  void je_d1_the_worked_example_of_the_manual(@TempDir Path pluginFolder) {
    EmbeddedPlugin friendly = EmbeddedPlugin.of("friendly", Greeter.class,
      Map.of("language", new CapabilityValue(null, null, "en", null)),
      List.of(new ConfigEntryDescription("name", "Who to greet", ConfigEntryKind.text, false, false, "world")), false,
      true, FriendlyGreeter::new);

    Tengri tengri = Tengri.builder()
      .jarShimConfig(new PluginShimConfig(Map.of("folder", pluginFolder.toString())))
      .embeddedPlugin(friendly)
      .build();

    TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
    Optional<TengriInstance<Greeter>> got = provider.get("(language=en)", StartPolicy.IF_NONE,
      new PluginConfig(Map.of("name", "Tengri")));
    assertEquals("Hello, Tengri", got.orElseThrow().plugin().greet());

    // the same id again is refused
    assertThrows(TengriException.class, () -> tengri.embeddedPlugin(friendly));

    // a later registration, with auto start
    tengri.embeddedPlugin(EmbeddedPlugin.of("german", Greeter.class,
      Map.of("language", new CapabilityValue(null, null, "de", null)), null, true, false,
      config -> (Greeter) () -> "Hallo"));
    assertEquals(1, provider.find("(language=de)").size());

    // stopping closes the owned object
    int before = FriendlyGreeter.closes;
    tengri.stop(got.get().instance());
    assertEquals(before + 1, FriendlyGreeter.closes);

    // removing stops the running instances of the plugin first
    tengri.removeEmbeddedPlugin("german");
    assertTrue(provider.find("(language=de)").isEmpty());
  }
}
