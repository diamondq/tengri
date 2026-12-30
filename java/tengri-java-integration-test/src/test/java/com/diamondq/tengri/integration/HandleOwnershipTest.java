package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriInvalidCallException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Rows 6 and 7 of the matrix of P-C23 ("Direction on the tests") for the imperative way of use, in the four pairs of
 * shims: a creator stops what it made, a component stops only what its handle started, a hand-over, and the handle after
 * the {@code close()} of its object (EO-D41, JH-D51). Each pair is the shim of the maker first and then the shim of the
 * greeter that it makes.
 */
class HandleOwnershipTest {

  static Stream<Arguments> pairs() {
    return Stream.of(Arguments.of("jar", "jar"), Arguments.of("embedded", "jar"), Arguments.of("jar", "embedded"),
      Arguments.of("embedded", "embedded"));
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d41_a_creator_that_acquires_with_always_stops_what_it_made_in_its_close(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (Rig rig = new Rig(folder)) {
      InstanceEntry<Maker> made = rig.newMaker(maker);
      Greeter greeting = made.instance().make(Rig.greeterOf(greeter));
      assertTrue(greeting.greet().startsWith("from the"));
      assertEquals(1, rig.greeters().find(Rig.greeterOf(greeter)).size());
      rig.makers().stop(made);
      assertTrue(rig.greeters().find(Rig.greeterOf(greeter)).isEmpty(), "its close() stopped the greeter that it made");
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d41_stop_and_reconfigure_of_an_instance_that_another_handle_started_are_invalid(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (Rig rig = new Rig(folder)) {
      Maker first = rig.newMaker(maker).instance();
      Maker second = rig.newMaker(maker).instance();
      Greeter made = first.make(Rig.greeterOf(greeter));
      assertThrows(TengriInvalidCallException.class, () -> second.stop(made));
      assertThrows(TengriInvalidCallException.class, () -> second.reconfigure(made));
      assertEquals(1, rig.greeters().find(Rig.greeterOf(greeter)).size(), "the instance still runs");
      // the creator itself may stop and reconfigure it (EO-D41 point 1)
      first.reconfigure(made);
      first.stop(made);
      assertTrue(rig.greeters().find(Rig.greeterOf(greeter)).isEmpty());
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d41_an_instance_that_the_host_started_is_stopped_by_the_host_only(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (Rig rig = new Rig(folder)) {
      Maker component = rig.newMaker(maker).instance();
      InstanceEntry<Greeter> started = rig.greeters().acquire(Rig.greeterOf(greeter), StartPolicy.ALWAYS).orElseThrow();
      assertThrows(TengriInvalidCallException.class, () -> component.stop(started.instance()));
      assertThrows(TengriInvalidCallException.class, () -> component.reconfigure(started.instance()));
      assertEquals(1, rig.greeters().find(Rig.greeterOf(greeter)).size());
      rig.greeters().stop(started);
      assertTrue(rig.greeters().find(Rig.greeterOf(greeter)).isEmpty());
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d41_a_hand_over_lets_a_holder_stop_and_reconfigure_the_instance(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (Rig rig = new Rig(folder)) {
      Maker creator = rig.newMaker(maker).instance();
      Maker holder = rig.newMaker(maker).instance();
      Greeter handed = creator.makeAndHandOver(Rig.greeterOf(greeter));
      holder.reconfigure(handed);
      assertEquals(1, rig.greeters().find(Rig.greeterOf(greeter)).size());
      holder.stop(handed);
      assertTrue(rig.greeters().find(Rig.greeterOf(greeter)).isEmpty(), "the holder stopped it");
      // a hand-over after the fact: the creator keeps it until it hands it over
      Greeter kept = creator.make(Rig.greeterOf(greeter));
      assertThrows(TengriInvalidCallException.class, () -> holder.stop(kept));
      creator.handOver(kept);
      holder.stop(kept);
      assertTrue(rig.greeters().find(Rig.greeterOf(greeter)).isEmpty());
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void eo_d41_only_an_instance_that_the_handle_started_may_be_handed_over(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (Rig rig = new Rig(folder)) {
      Maker first = rig.newMaker(maker).instance();
      Maker second = rig.newMaker(maker).instance();
      Greeter made = first.make(Rig.greeterOf(greeter));
      InstanceEntry<Greeter> started = rig.greeters().acquire(Rig.greeterOf(greeter), StartPolicy.ALWAYS).orElseThrow();
      assertThrows(TengriInvalidCallException.class, () -> second.handOver(made));
      assertThrows(TengriInvalidCallException.class, () -> first.handOver(started.instance()));
      assertThrows(TengriInvalidCallException.class, () -> first.handOverObject(new Object()));
      // the refused hand-over changed nothing
      assertThrows(TengriInvalidCallException.class, () -> second.stop(made));
    }
  }

  @ParameterizedTest
  @MethodSource("pairs")
  void jh_d51_the_handle_raises_illegal_state_once_the_close_of_its_object_has_returned(String maker, String greeter,
    @TempDir Path folder) throws IOException {
    try (Rig rig = new Rig(folder)) {
      InstanceEntry<Maker> made = rig.newMaker(maker);
      assertEquals(1, MakerImpl.HANDLES.size());
      TengriHandle handle = MakerImpl.HANDLES.get(0);
      var finder = handle.finder(Greeter.class);
      assertTrue(finder.find("").isEmpty(), "the handle works while the instance runs");
      rig.makers().stop(made);
      assertThrows(IllegalStateException.class, () -> handle.finder(Greeter.class));
      assertThrows(IllegalStateException.class, () -> handle.handOver(new Object()));
      assertThrows(IllegalStateException.class, () -> finder.find(""));
      assertThrows(IllegalStateException.class, () -> finder.acquire("", StartPolicy.NEVER));
    }
  }
}
