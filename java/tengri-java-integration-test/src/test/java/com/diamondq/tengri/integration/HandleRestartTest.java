package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.embedded.EmbeddedShim;
import com.diamondq.tengri.shim.jar.JarShim;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JH-D51 point 3 in the two shims: one instance has one handle for its life, a {@code restart} makes a new object and
 * gives it the same handle, and a reconfigure in place calls nothing. The shims are driven directly, because the host has
 * no restart.
 */
class HandleRestartTest {

  /** A maker that takes its config in place. */
  public static final class InPlaceMaker
    extends MakerImpl
    implements TengriReconfigurable {

    /**
     * @param config the config
     */
    public InPlaceMaker(ComponentConfig config) {
      super(config);
    }

    @Override
    public void reconfigure(ComponentConfig config) {
    }
  }

  @Test
  void jh_d51_a_restart_in_the_embedded_shim_attaches_the_same_handle_again(@TempDir Path folder) throws Exception {
    try (Rig rig = new Rig(folder); EmbeddedShim shim = new EmbeddedShim()) {
      shim.attach(rig.tengri);
      shim.register(EmbeddedComponent.of("plain", Maker.class, null, null, false, true, MakerImpl::new));
      shim.register(EmbeddedComponent.of("in-place", Maker.class, null, null, false, true, InPlaceMaker::new));
      shim.configShim(new ShimConfig(Map.of()));
      MakerImpl.reset();
      InstanceRef plain = shim.start(new ComponentRef("plain", "com.diamondq.tengri.test.Maker"), empty());
      assertEquals(1, MakerImpl.HANDLES.size(), "attach is called before start returns");
      shim.restart(plain);
      assertEquals(2, MakerImpl.HANDLES.size());
      assertSame(MakerImpl.HANDLES.get(0), MakerImpl.HANDLES.get(1));
      shim.reconfigure(plain, empty());
      assertEquals(3, MakerImpl.HANDLES.size(), "a reconfigure that makes a new object attaches the same handle");
      assertSame(MakerImpl.HANDLES.get(0), MakerImpl.HANDLES.get(2));

      MakerImpl.reset();
      InstanceRef inPlace = shim.start(new ComponentRef("in-place", "com.diamondq.tengri.test.Maker"), empty());
      shim.reconfigure(inPlace, empty());
      assertEquals(1, MakerImpl.HANDLES.size(), "a reconfigure in place calls nothing");
      var handle = MakerImpl.HANDLES.get(0);
      shim.stop(inPlace);
      assertThrows(IllegalStateException.class, () -> handle.handOver(new Object()));
    }
  }

  @Test
  void jh_d51_a_restart_in_the_jar_shim_attaches_the_same_handle_again(@TempDir Path folder) throws Exception {
    try (Rig rig = new Rig(folder); JarShim shim = new JarShim()) {
      shim.attach(rig.tengri);
      shim.configShim(new ShimConfig(Map.of("folder", folder.toString())));
      MakerImpl.reset();
      ComponentRef maker = shim.discover(null).components().stream()
        .filter(c -> c.componentId().equals("jar-maker"))
        .findFirst()
        .orElseThrow();
      InstanceRef instance = shim.start(maker, empty());
      assertEquals(1, MakerImpl.HANDLES.size(), "attach is called before start returns");
      shim.restart(instance);
      assertEquals(2, MakerImpl.HANDLES.size());
      assertSame(MakerImpl.HANDLES.get(0), MakerImpl.HANDLES.get(1));
      var handle = MakerImpl.HANDLES.get(0);
      shim.stop(instance);
      assertThrows(IllegalStateException.class, () -> handle.handOver(new Object()));
    }
  }

  private static ComponentConfig empty() {
    return new ComponentConfig(Map.of());
  }
}
