package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.DiscoverFailedException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** EO-D50 point 2: a discover that raises DiscoverFailed fails the call that lists the candidates. */
class DiscoverFailedTest {

  /** A shim whose discover raises DiscoverFailed. */
  static class FailingDiscoverShim extends FakeShim {
    FailingDiscoverShim(String prefix) {
      super(prefix);
    }

    @Override
    public DiscoverResult discover(String seed) {
      calls.add("discover");
      // FakeShim.discover declares no checked error, so the error is thrown without the declaration
      DiscoverFailedTest.<RuntimeException>sneaky(new DiscoverFailedException("the folder cannot be read"));
      return null;
    }
  }

  @SuppressWarnings("unchecked")
  private static <E extends Throwable> void sneaky(Throwable e) throws E {
    throw (E) e;
  }

  private static Tengri host(FakeShim first, FakeShim second) {
    return TengriImpl.builder().shimForTest("first", first, new ShimConfig(Map.of()))
      .shimForTest("second", second, new ShimConfig(Map.of())).build();
  }

  private static void check(TengriException e) {
    assertTrue(e.getMessage().contains("first"), e.getMessage());
    assertInstanceOf(DiscoverFailedException.class, e.getCause());
    assertEquals("the folder cannot be read", ((DiscoverFailedException) e.getCause()).reason());
  }

  @Test
  void eo_d50_a_failed_discover_fails_acquire_and_the_next_shim_is_not_asked() {
    FailingDiscoverShim first = new FailingDiscoverShim("a");
    FakeShim second = new FakeShim("b");
    second.component("p1", "com.diamondq.tengri.test.Greeter", Map.of("x", new CapabilityValue(true, null, null, null)));
    Tengri host = host(first, second);
    for (StartPolicy policy : new StartPolicy[] {StartPolicy.ALWAYS, StartPolicy.IF_NONE}) {
      check(assertThrows(TengriException.class, () -> host.finder(Greeter.class).acquire("", policy)));
    }
    assertTrue(second.calls.stream().noneMatch(call -> "discover".equals(call) || "describe".equals(call)
      || "start".equals(call)));
  }

  @Test
  void eo_d50_a_failed_discover_fails_acquire_with_a_config() {
    FailingDiscoverShim first = new FailingDiscoverShim("a");
    FakeShim second = new FakeShim("b");
    Tengri host = host(first, second);
    check(assertThrows(TengriException.class, () -> host.finder(Greeter.class).acquire("", StartPolicy.ALWAYS,
      new ComponentConfig(Map.of()))));
    assertTrue(second.calls.stream().noneMatch("discover"::equals));
  }

  @Test
  void eo_d50_find_lists_running_instances_and_does_not_discover() {
    FailingDiscoverShim first = new FailingDiscoverShim("a");
    FakeShim second = new FakeShim("b");
    Tengri host = host(first, second);
    assertTrue(host.finder(Greeter.class).find("").isEmpty());
    assertTrue(first.calls.stream().noneMatch("discover"::equals));
  }
}
