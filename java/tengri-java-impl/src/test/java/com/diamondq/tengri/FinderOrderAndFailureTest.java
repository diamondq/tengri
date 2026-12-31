package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** EO-D39 and JH-D54, JH-D59: the order of the finder, a failed start that goes on, and the listener. */
class FinderOrderAndFailureTest {

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

  /** A shim whose start fails for the components that it is told to fail. */
  static class SomeFailShim extends FakeShim {
    final Set<String> failing;

    SomeFailShim(String prefix, String... failing) {
      super(prefix);
      this.failing = Set.of(failing);
    }

    @Override
    public InstanceRef start(ComponentRef component, ComponentConfig config) throws ComponentFailedException {
      if (failing.contains(component.componentId())) {
        calls.add("start " + component.componentId());
        throw new ComponentFailedException(component.componentId(), "boom " + component.componentId());
      }
      return super.start(component, config);
    }
  }

  /** A listener that records what it hears. */
  static class Recorder implements TengriListener {
    final List<String> failed = new ArrayList<>();
    final List<Throwable> errors = new ArrayList<>();

    @Override
    public void startFailed(String componentId, Throwable error) {
      failed.add(componentId);
      errors.add(error);
    }
  }

  private static Tengri host(Recorder recorder, Object... namesAndShims) {
    TengriImpl.Builder builder = TengriImpl.builder();
    for (int i = 0; i < namesAndShims.length; i += 2) {
      builder.shimForTest((String) namesAndShims[i], (FakeShim) namesAndShims[i + 1], new ShimConfig(Map.of()));
    }
    if (recorder != null) {
      builder.listener(recorder);
    }
    return builder.build();
  }

  @Test
  void eo_d39_the_first_match_follows_the_shims_in_their_order() {
    FakeShim first = new FakeShim("a");
    FakeShim second = new FakeShim("b");
    first.component("z", GREETER, Map.of());
    second.component("a", GREETER, Map.of());
    Optional<InstanceEntry<Greeter>> found =
      host(null, "one", first, "two", second).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    assertEquals("z", found.orElseThrow().ref().component().componentId());
    assertTrue(found.get().ref().instanceId().startsWith("one:"));
  }

  @Test
  void eo_d39_the_components_of_a_shim_follow_the_order_of_their_ids() {
    FakeShim shim = new FakeShim("a");
    shim.component("c", GREETER, Map.of());
    shim.component("a", GREETER, Map.of());
    shim.component("b", GREETER, Map.of());
    Optional<InstanceEntry<Greeter>> found =
      host(null, "one", shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    assertEquals("a", found.orElseThrow().ref().component().componentId());
  }

  @Test
  void eo_d39_a_running_instance_of_the_first_shim_comes_before_one_of_the_second() {
    FakeShim first = new FakeShim("a");
    FakeShim second = new FakeShim("b");
    second.running("x", GREETER, Map.of(), "second");
    first.running("y", GREETER, Map.of(), "first");
    Optional<InstanceEntry<Greeter>> found =
      host(null, "one", first, "two", second).finder(Greeter.class).acquire(null, StartPolicy.NEVER);
    assertEquals("first", found.orElseThrow().instance().greet());
  }

  @Test
  void eo_d39_jh_d54_a_first_candidate_that_fails_goes_on_and_the_failure_is_reported() {
    SomeFailShim shim = new SomeFailShim("a", "a1");
    shim.component("a1", GREETER, Map.of());
    shim.component("a2", GREETER, Map.of());
    Recorder recorder = new Recorder();
    Optional<InstanceEntry<Greeter>> found =
      host(recorder, "one", shim).finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    assertEquals("a2", found.orElseThrow().ref().component().componentId());
    assertEquals(List.of("a1"), recorder.failed);
    assertInstanceOf(ComponentFailedException.class, recorder.errors.get(0).getCause());
  }

  @Test
  void eo_d39_a_failure_in_the_first_shim_goes_on_to_the_second_shim() {
    SomeFailShim first = new SomeFailShim("a", "a1");
    FakeShim second = new FakeShim("b");
    first.component("a1", GREETER, Map.of());
    second.component("b1", GREETER, Map.of());
    Recorder recorder = new Recorder();
    Optional<InstanceEntry<Greeter>> found =
      host(recorder, "one", first, "two", second).finder(Greeter.class).acquire(null, StartPolicy.IF_NONE);
    assertTrue(found.orElseThrow().ref().instanceId().startsWith("two:"));
    assertEquals(List.of("a1"), recorder.failed);
  }

  @Test
  void eo_d39_when_no_candidate_starts_one_error_has_the_first_failure_as_cause_and_the_others_suppressed() {
    SomeFailShim shim = new SomeFailShim("a", "a1", "a2", "a3");
    shim.component("a1", GREETER, Map.of());
    shim.component("a2", GREETER, Map.of());
    shim.component("a3", GREETER, Map.of());
    Recorder recorder = new Recorder();
    ComponentFinder<Greeter> finder = host(recorder, "one", shim).finder(Greeter.class);
    TengriException error = assertThrows(TengriException.class, () -> finder.acquire(null, StartPolicy.ALWAYS));
    assertNotNull(error.getCause());
    assertTrue(error.getCause().getMessage().contains("a1"));
    assertEquals(2, error.getSuppressed().length);
    assertTrue(error.getSuppressed()[0].getMessage().contains("a2"));
    assertTrue(error.getSuppressed()[1].getMessage().contains("a3"));
    assertEquals(3, shim.calls.stream().filter(call -> call.startsWith("start")).count());
    assertTrue(recorder.failed.isEmpty(), "nothing started, so nothing is reported to the listener");
  }

  @Test
  void eo_d39_a_candidate_that_does_not_match_the_filter_is_not_a_failure() {
    SomeFailShim shim = new SomeFailShim("a", "a1");
    shim.component("a1", GREETER, Map.of());
    assertTrue(host(null, "one", shim).finder(Greeter.class).acquire("(nothing=true)", StartPolicy.ALWAYS).isEmpty());
  }

  @Test
  void eo_d39_a_config_invalid_for_the_config_of_the_caller_is_raised_at_once() {
    FakeShim shim = new FakeShim("a");
    shim.componentEntries.add(new ConfigEntryDescription("needed", "a needed entry", ConfigEntryKind.text, true, false, null, null, null, null));
    shim.component("a1", GREETER, Map.of());
    shim.component("a2", GREETER, Map.of());
    Recorder recorder = new Recorder();
    ComponentFinder<Greeter> finder = host(recorder, "one", shim).finder(Greeter.class);
    TengriException error = assertThrows(TengriException.class, () -> finder.acquire(null, StartPolicy.ALWAYS));
    assertInstanceOf(com.diamondq.tengri.shim.ConfigInvalidException.class, error.getCause());
    assertEquals(0, shim.calls.stream().filter(call -> call.startsWith("start")).count());
    assertEquals(1, shim.calls.stream().filter("describe"::equals).count());
    assertTrue(recorder.failed.isEmpty());
  }

  @Test
  void jh_d59_a_null_listener_is_an_invalid_call() {
    assertThrows(TengriInvalidCallException.class, () -> TengriImpl.builder().listener(null));
  }

  @Test
  void jh_d59_the_host_gives_a_shim_its_listener_and_the_logging_one_when_none_was_set() {
    Recorder recorder = new Recorder();
    Tengri withListener = host(recorder, "one", new FakeShim("a"));
    withListener.listener().startFailed("x", new RuntimeException("e"));
    assertEquals(List.of("x"), recorder.failed);
    Tengri without = host(null, "one", new FakeShim("a"));
    assertNotNull(without.listener());
    // the logging listener reports with no error
    without.listener().startFailed("x", new RuntimeException("e"));
    without.listener().unreadable("some.jar", new RuntimeException("e"));
  }

  @Test
  void jh_d59_an_error_that_the_listener_throws_does_not_change_the_call() {
    TengriListener throwing = new TengriListener() {
      @Override
      public void startFailed(String componentId, Throwable error) {
        throw new IllegalStateException("listener broke");
      }

      @Override
      public void unreadable(String source, Throwable error) {
        throw new IllegalStateException("listener broke");
      }
    };
    SomeFailShim shim = new SomeFailShim("a", "a1");
    shim.component("a1", GREETER, Map.of());
    shim.component("a2", GREETER, Map.of());
    Tengri host = TengriImpl.builder().shimForTest("one", shim, new ShimConfig(Map.of())).listener(throwing).build();
    Optional<InstanceEntry<Greeter>> found = host.finder(Greeter.class).acquire(null, StartPolicy.ALWAYS);
    assertEquals("a2", found.orElseThrow().ref().component().componentId());
    host.listener().unreadable("some.jar", new RuntimeException("e"));
    assertSame(host.listener(), host.listener());
  }

  @Test
  void jh_d54_the_default_methods_of_the_listener_do_nothing() {
    TengriListener nothing = new TengriListener() {
    };
    nothing.startFailed("x", new RuntimeException());
    nothing.unreadable("y", new RuntimeException());
  }
}
