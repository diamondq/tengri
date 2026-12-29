package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.Shim;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * JH-D17: the Java-only contract that resolves an instance to its instance, run by a fake shim.
 */
class JavaShimTest {

  /** A fake instance. */
  record Greeter(String name) {
  }

  /** A fake shim that keeps one instance per started instance. */
  static final class FakeShim implements JavaShim {
    final Map<String, Object> objects = new LinkedHashMap<>();
    int counter;

    @Override
    public ShimConfigDescription describeShim() {
      return new ShimConfigDescription(List.of());
    }

    @Override
    public void configShim(ShimConfig config) throws ConfigInvalidException {
    }

    @Override
    public DiscoverResult discover(String seed) {
      return new DiscoverResult("s", List.of(), List.of(), true);
    }

    @Override
    public ComponentDescription describe(ComponentRef component) {
      return new ComponentDescription(component, List.of(), Map.of());
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) {
      InstanceRef made = new InstanceRef("i" + (++counter), component, Map.of(), null);
      objects.put(made.instanceId(), new Greeter(config.settings().get("name")));
      return made;
    }

    @Override
    public void stop(InstanceRef instance) {
      objects.remove(instance.instanceId());
    }

    @Override
    public void restart(InstanceRef instance) {
    }

    @Override
    public void reconfigure(InstanceRef instance, ComponentConfig config) {
    }

    @Override
    public List<InstanceRef> running() {
      return new ArrayList<>();
    }

    @Override
    public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
      Object found = objects.get(instance.instanceId());
      if (found == null)
        throw new InstanceNotFoundException(instance.instanceId());
      return found;
    }
  }

  private static final ComponentRef PLUGIN = new ComponentRef("p1", "fake.Greeter");

  private static ComponentConfig config(String name) {
    return new ComponentConfig(Map.of("name", name));
  }

  @Test
  void jh_d17_theInterfaceExtendsTheShimAndAddsResolve() throws Exception {
    assertTrue(Shim.class.isAssignableFrom(JavaShim.class));
    assertEquals(Object.class, JavaShim.class.getMethod("resolve", InstanceRef.class).getReturnType());
    assertEquals("com.diamondq.tengri", JavaShim.class.getPackageName());
  }

  @Test
  void jh_d17_aStartedInstanceResolvesToItsInstance() throws Exception {
    FakeShim shim = new FakeShim();
    InstanceRef instance = shim.start(PLUGIN, config("a"));
    assertEquals(new Greeter("a"), shim.resolve(instance));
    assertSame(shim.resolve(instance), shim.resolve(instance));
  }

  @Test
  void jh_d17_twoInstancesOfOneComponentResolveToTwoObjects() throws Exception {
    FakeShim shim = new FakeShim();
    InstanceRef first = shim.start(PLUGIN, config("a"));
    InstanceRef second = shim.start(PLUGIN, config("b"));
    assertNotSame(shim.resolve(first), shim.resolve(second));
    assertEquals(new Greeter("b"), shim.resolve(second));
  }

  @Test
  void jh_d17_aStoppedOrNeverMadeInstanceIsNotFound() throws Exception {
    FakeShim shim = new FakeShim();
    InstanceRef instance = shim.start(PLUGIN, config("a"));
    shim.stop(instance);
    InstanceNotFoundException stopped =
      assertThrows(InstanceNotFoundException.class, () -> shim.resolve(instance));
    assertEquals(instance.instanceId(), stopped.instanceId());
    InstanceNotFoundException never = assertThrows(InstanceNotFoundException.class,
      () -> shim.resolve(new InstanceRef("never", PLUGIN, Map.of(), null)));
    assertEquals("never", never.instanceId());
  }
}
