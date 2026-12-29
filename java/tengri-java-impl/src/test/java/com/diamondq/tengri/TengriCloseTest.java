package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.ComponentReturnHostTest.ChildShim;
import com.diamondq.tengri.ComponentReturnHostTest.Medialy;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * JH-D34: the close of the host, with the fake in-JVM shim of {@link ComponentReturnHostTest}.
 */
class TengriCloseTest {

  /** A shim that counts its closes and fails to stop the instances it is told to. */
  static class CloseShim
    extends ChildShim {

    final Set<String> failing = new HashSet<>();

    int closes;

    @Override
    public void stop(InstanceRef instance) {
      if (failing.contains(instance.instanceId())) {
        throw new IllegalStateException("cannot stop " + instance.instanceId());
      }
      super.stop(instance);
    }

    @Override
    public void close() {
      closes++;
      super.close();
    }
  }

  private static Tengri host(CloseShim shim) {
    return TengriImpl.builder().shimForTest("fake", shim, new ShimConfig(Map.of())).build();
  }

  private static InstanceEntry<Medialy> start(Tengri tengri) {
    return tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
  }

  @Test
  void jh_d34_close_stops_a_parent_with_its_children_and_the_children_first() {
    CloseShim shim = new CloseShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy child = parent.instance().withModel("child");
    Medialy grandchild = child.withModel("grandchild");
    tengri.close();
    assertEquals(3, shim.events.size());
    assertTrue(shim.events.indexOf("close grandchild") < shim.events.indexOf("close child"));
    assertTrue(shim.events.indexOf("close child") < shim.events.indexOf("close parent1"));
    assertTrue(shim.running().isEmpty());
    assertThrows(IllegalStateException.class, grandchild::name);
    assertThrows(IllegalStateException.class, child::name);
  }

  @Test
  void jh_d34_a_failing_stop_does_not_prevent_the_others_and_is_raised_at_the_end() {
    CloseShim shim = new CloseShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> first = start(tengri);
    InstanceEntry<Medialy> second = tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    InstanceEntry<Medialy> third = tengri.finder(Medialy.class).acquire("(x=true)", StartPolicy.ALWAYS).orElseThrow();
    shim.failing.add(first.ref().instanceId().substring("fake:".length()));
    shim.failing.add(second.ref().instanceId().substring("fake:".length()));
    TengriException e = assertThrows(TengriException.class, tengri::close);
    assertInstanceOf(IllegalStateException.class, e.getCause().getCause());
    assertEquals(1, e.getSuppressed().length);
    assertTrue(shim.events.contains("close parent3"));
    assertEquals(third.ref().instanceId(), "fake:i3");
    // the shim is closed all the same
    assertEquals(1, shim.closes);
  }

  @Test
  void jh_d34_close_closes_the_shims_that_are_auto_closeable() {
    CloseShim shim = new CloseShim();
    Tengri tengri = host(shim);
    tengri.close();
    assertEquals(1, shim.closes);
  }

  @Test
  void jh_d34_a_second_close_does_nothing() {
    CloseShim shim = new CloseShim();
    Tengri tengri = host(shim);
    start(tengri);
    tengri.close();
    tengri.close();
    assertEquals(1, shim.closes);
    assertEquals(1, shim.events.size());
  }

  @Test
  void jh_d34_a_call_on_a_stopped_instance_raises_illegal_state() {
    CloseShim shim = new CloseShim();
    Tengri tengri = host(shim);
    InstanceEntry<Medialy> parent = start(tengri);
    Medialy child = parent.instance().withModel("child");
    assertTrue(tengri.knownInstance(child).isPresent());
    tengri.finder(Medialy.class).stop(parent);
    assertThrows(IllegalStateException.class, child::name);
    assertThrows(IllegalStateException.class, () -> parent.instance().name());
    assertTrue(tengri.knownInstance(child).isEmpty());
  }
}
