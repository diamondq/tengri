package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginDescription;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginInstanceNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShim;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.PluginShimConfigDescription;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * JH-D17: the Java-only interface that resolves an instance to its plugin object, run by a fake shim.
 */
class JavaPluginShimTest {

  /** A fake plugin object. */
  record Greeter(String name) {
  }

  /** A fake shim that keeps one plugin object per started instance. */
  static final class FakeShim implements JavaPluginShim {
    final Map<String, Object> objects = new LinkedHashMap<>();
    int counter;

    @Override
    public PluginShimConfigDescription describeShim() {
      return new PluginShimConfigDescription(List.of());
    }

    @Override
    public void configShim(PluginShimConfig config) throws ConfigInvalidException {
    }

    @Override
    public DiscoverResult discover(String seed) {
      return new DiscoverResult("s", List.of(), List.of(), true);
    }

    @Override
    public PluginDescription describe(PluginRef plugin) {
      return new PluginDescription(plugin, List.of(), Map.of());
    }

    @Override
    public PluginInstance start(PluginRef plugin, PluginConfig config) {
      PluginInstance made = new PluginInstance("i" + (++counter), plugin, Map.of(), null);
      objects.put(made.instanceId(), new Greeter(config.settings().get("name")));
      return made;
    }

    @Override
    public void stop(PluginInstance instance) {
      objects.remove(instance.instanceId());
    }

    @Override
    public void restart(PluginInstance instance) {
    }

    @Override
    public void reconfigure(PluginInstance instance, PluginConfig config) {
    }

    @Override
    public List<PluginInstance> running() {
      return new ArrayList<>();
    }

    @Override
    public Object resolve(PluginInstance instance) throws PluginInstanceNotFoundException {
      Object found = objects.get(instance.instanceId());
      if (found == null)
        throw new PluginInstanceNotFoundException(instance.instanceId());
      return found;
    }
  }

  private static final PluginRef PLUGIN = new PluginRef("p1", "fake.Greeter");

  private static PluginConfig config(String name) {
    return new PluginConfig(Map.of("name", name));
  }

  @Test
  void jh_d17_theInterfaceExtendsThePluginShimAndAddsResolve() throws Exception {
    assertTrue(PluginShim.class.isAssignableFrom(JavaPluginShim.class));
    assertEquals(Object.class, JavaPluginShim.class.getMethod("resolve", PluginInstance.class).getReturnType());
    assertEquals("com.diamondq.tengri", JavaPluginShim.class.getPackageName());
  }

  @Test
  void jh_d17_aStartedInstanceResolvesToItsPluginObject() throws Exception {
    FakeShim shim = new FakeShim();
    PluginInstance instance = shim.start(PLUGIN, config("a"));
    assertEquals(new Greeter("a"), shim.resolve(instance));
    assertSame(shim.resolve(instance), shim.resolve(instance));
  }

  @Test
  void jh_d17_twoInstancesOfOnePluginResolveToTwoObjects() throws Exception {
    FakeShim shim = new FakeShim();
    PluginInstance first = shim.start(PLUGIN, config("a"));
    PluginInstance second = shim.start(PLUGIN, config("b"));
    assertNotSame(shim.resolve(first), shim.resolve(second));
    assertEquals(new Greeter("b"), shim.resolve(second));
  }

  @Test
  void jh_d17_aStoppedOrNeverMadeInstanceIsNotFound() throws Exception {
    FakeShim shim = new FakeShim();
    PluginInstance instance = shim.start(PLUGIN, config("a"));
    shim.stop(instance);
    PluginInstanceNotFoundException stopped =
      assertThrows(PluginInstanceNotFoundException.class, () -> shim.resolve(instance));
    assertEquals(instance.instanceId(), stopped.instanceId());
    PluginInstanceNotFoundException never = assertThrows(PluginInstanceNotFoundException.class,
      () -> shim.resolve(new PluginInstance("never", PLUGIN, Map.of(), null)));
    assertEquals("never", never.instanceId());
  }
}
