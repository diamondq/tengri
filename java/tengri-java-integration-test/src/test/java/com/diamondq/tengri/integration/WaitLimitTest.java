package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriProxy;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The builder method {@code waitLimit(Duration)} (JH-D57): a null or negative limit is refused, the default is 5 seconds,
 * and the host gives the limit to the handle of each proxy that a shim makes.
 */
class WaitLimitTest {

  @Test
  void jh_d57_a_null_or_negative_limit_is_an_invalid_call() {
    Tengri.Builder builder = Tengri.builder();
    assertThrows(TengriInvalidCallException.class, () -> builder.waitLimit(null));
    assertThrows(TengriInvalidCallException.class, () -> builder.waitLimit(Duration.ofMillis(-1)));
    builder.waitLimit(Duration.ZERO);
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jh_d57_the_host_gives_the_limit_to_the_proxy_of_each_instance(String shim, @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, Duration.ofMillis(1234))) {
      Gate.release.countDown();
      InstanceEntry<Greeter> entry =
        rig.greeters().acquire(ReservationRig.filterOf("slow-" + shim), StartPolicy.ALWAYS).orElseThrow();
      assertEquals(Duration.ofMillis(1234), TengriProxy.handle(entry.instance()).orElseThrow().waitLimit());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void jh_d57_the_limit_is_5_seconds_unless_set(String shim, @TempDir Path folder) throws Exception {
    try (ReservationRig rig = new ReservationRig(folder, null)) {
      Gate.release.countDown();
      InstanceEntry<Greeter> entry =
        rig.greeters().acquire(ReservationRig.filterOf("slow-" + shim), StartPolicy.ALWAYS).orElseThrow();
      assertEquals(Duration.ofSeconds(5), TengriProxy.handle(entry.instance()).orElseThrow().waitLimit());
    }
  }
}
