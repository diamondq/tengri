package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriHostApiTest.FakeShim;
import com.diamondq.tengri.TengriHostApiTest.Greeter;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.DiscoverFailedException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** EO-D46 and JH-D66: the list of the components of the typed finder. */
class ComponentsListTest {

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

  /** A shim whose describe fails for the components that it is told to fail, or whose discover fails. */
  static class DescribeShim extends FakeShim {
    final Set<String> failing;
    boolean failDiscover;

    DescribeShim(String prefix, String... failing) {
      super(prefix);
      this.failing = Set.of(failing);
    }

    @Override
    public DiscoverResult discover(String seed) {
      if (failDiscover) {
        // the checked error of the Shim interface, which the test fake does not declare
        DescribeShim.<RuntimeException>sneaky(new DiscoverFailedException("bad source"));
      }
      return super.discover(seed);
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneaky(Throwable error) throws E {
      throw (E) error;
    }

    @Override
    public ComponentDescription describe(ComponentRef component) {
      if (failing.contains(component.componentId())) {
        calls.add("describe");
        DescribeShim.<RuntimeException>sneaky(new ComponentFailedException(component.componentId(), "cannot describe"));
      }
      return super.describe(component);
    }
  }

  private static CapabilityValue flag(boolean value) {
    return new CapabilityValue(value, null, null, null);
  }

  private static TengriImpl host(FinderOrderAndFailureTest.Recorder recorder, Object... namesAndShims) {
    TengriImpl.Builder builder = TengriImpl.builder();
    for (int i = 0; i < namesAndShims.length; i += 2) {
      builder.shimForTest((String) namesAndShims[i], (FakeShim) namesAndShims[i + 1], new ShimConfig(Map.of()));
    }
    if (recorder != null) {
      builder.listener(recorder);
    }
    return (TengriImpl) builder.build();
  }

  private static List<String> ids(List<ComponentEntry> entries) {
    return entries.stream().map(entry -> entry.ref().componentId()).toList();
  }

  @Test
  void jh_d66_eo_d46_a_blank_or_null_filter_lists_every_component_with_its_description() {
    FakeShim shim = new FakeShim("a");
    shim.component("b", GREETER, Map.of("gpu", flag(true)));
    shim.component("a", GREETER, Map.of());
    shim.component("other", "com.diamondq.tengri.test.Other", Map.of());
    ComponentFinder<Greeter> finder = host(null, "one", shim).finder(Greeter.class);
    for (String filter : new String[] {null, "", "  "}) {
      List<ComponentEntry> list = finder.components(filter);
      assertEquals(List.of("a", "b"), ids(list));
      assertEquals(GREETER, list.get(0).ref().contractId());
      assertEquals(list.get(1).ref(), list.get(1).description().component());
      assertEquals(flag(true), list.get(1).description().capabilities().get("gpu"));
    }
  }

  @Test
  void eo_d46_a_filter_applies_to_the_described_values_of_each_component() {
    FakeShim shim = new FakeShim("a");
    shim.component("a", GREETER, Map.of("gpu", flag(true)));
    shim.component("b", GREETER, Map.of("gpu", flag(false)));
    shim.component("c", GREETER, Map.of());
    ComponentFinder<Greeter> finder = host(null, "one", shim).finder(Greeter.class);
    assertEquals(List.of("a"), ids(finder.components("(gpu=true)")));
    assertEquals(List.of("b"), ids(finder.components("(componentId=b)")));
    assertThrows(TengriInvalidCallException.class, () -> finder.components("(gpu"));
  }

  @Test
  void eo_d46_the_order_is_the_shims_in_order_then_the_components_of_a_shim() {
    FakeShim first = new FakeShim("a");
    FakeShim second = new FakeShim("b");
    first.component("z", GREETER, Map.of());
    first.component("m", GREETER, Map.of());
    second.component("a", GREETER, Map.of());
    List<ComponentEntry> list = host(null, "one", first, "two", second).finder(Greeter.class).components(null);
    assertEquals(List.of("m", "z", "a"), ids(list));
  }

  @Test
  void eo_d46_a_component_that_cannot_be_described_is_left_out_and_reported() {
    DescribeShim shim = new DescribeShim("a", "b");
    shim.component("a", GREETER, Map.of());
    shim.component("b", GREETER, Map.of());
    shim.component("c", GREETER, Map.of());
    FinderOrderAndFailureTest.Recorder recorder = new FinderOrderAndFailureTest.Recorder();
    List<ComponentEntry> list = host(recorder, "one", shim).finder(Greeter.class).components(null);
    assertEquals(List.of("a", "c"), ids(list));
    assertEquals(List.of("b"), recorder.failed);
    assertTrue(recorder.errors.get(0) instanceof TengriException);
  }

  @Test
  void eo_d46_a_failed_discover_fails_the_call() {
    DescribeShim shim = new DescribeShim("a");
    shim.component("a", GREETER, Map.of());
    shim.failDiscover = true;
    ComponentFinder<Greeter> finder = host(null, "one", shim).finder(Greeter.class);
    TengriException error = assertThrows(TengriException.class, () -> finder.components(null));
    assertTrue(error.getMessage().contains("one"), "it names the shim");
    assertInstanceOf(Throwable.class, error.getCause());
  }

  @Test
  void eo_d46_nothing_is_started_and_describe_runs_once_per_component_at_each_call() {
    FakeShim shim = new FakeShim("a");
    shim.component("a", GREETER, Map.of());
    shim.component("b", GREETER, Map.of());
    ComponentFinder<Greeter> finder = host(null, "one", shim).finder(Greeter.class);
    finder.components(null);
    finder.components(null);
    assertEquals(4, shim.calls.stream().filter("describe"::equals).count());
    assertTrue(shim.calls.stream().noneMatch(call -> call.startsWith("start")), "nothing started");
    assertTrue(shim.instances.isEmpty());
    assertTrue(finder.find(null).isEmpty());
  }
}
