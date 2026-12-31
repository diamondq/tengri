package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * JH-D41 and JH-D42 in the embedded shim: the instance is one stable proxy, {@code restart} and {@code reconfigure}
 * swap the object behind it, and an object with {@code TengriReconfigurable} takes the config in place.
 */
class EmbeddedShimSwapTest {

  @Contract("com.diamondq.tengri.test.Greeter")
  public interface Greeter {

    String greet();
  }

  /** The events of the objects, in the order they happened. */
  private final List<String> events = Collections.synchronizedList(new ArrayList<>());

  /** An object that says its name and logs its close. */
  private class Named
    implements Greeter, AutoCloseable {

    final String name;

    Named(String name) {
      this.name = name;
    }

    @Override
    public String greet() {
      return name;
    }

    @Override
    public void close() {
      events.add("close " + name);
    }
  }

  /** An object that takes its config in place. */
  private final class InPlace
    implements Greeter, TengriReconfigurable, AutoCloseable {

    String name;

    InPlace(String name) {
      this.name = name;
    }

    @Override
    public String greet() {
      return name;
    }

    @Override
    public void reconfigure(ComponentConfig config) throws Exception {
      if ("bad".equals(config.settings().get("name"))) throw new IllegalStateException("bad name");
      name = config.settings().get("name");
      events.add("reconfigure " + name);
    }

    @Override
    public void close() {
      events.add("close " + name);
    }
  }

  private static EmbeddedShim shim(EmbeddedComponent component) throws Exception {
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(component);
    shim.configShim(new ShimConfig(Map.of()));
    return shim;
  }

  private static ComponentRef ref() {
    return new ComponentRef("a", "com.diamondq.tengri.test.Greeter");
  }

  private static ComponentConfig config(String name) {
    return new ComponentConfig(Map.of("name", name));
  }

  private EmbeddedComponent named(List<String> made) {
    return EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      String name = c.settings().get("name");
      made.add(name);
      events.add("make " + name);
      return new Named(name);
    });
  }

  @Test
  void jh_d41_an_contract_with_no_mark_and_no_any_gets_the_stable_proxy() throws Exception {
    List<String> made = new ArrayList<>();
    EmbeddedShim shim = shim(named(made));
    InstanceRef instance = shim.start(ref(), config("one"));
    Object object = shim.resolve(instance);
    assertTrue(Proxy.isProxyClass(object.getClass()));
    assertTrue(TengriProxy.handle(object).isPresent());
    assertEquals("one", ((Greeter) object).greet());
    assertEquals("Named", TengriProxy.unwrap(object).getClass().getSimpleName());
  }

  @Test
  void jh_d41_the_object_is_the_same_after_a_restart_and_a_reconfigure() throws Exception {
    List<String> made = new ArrayList<>();
    EmbeddedShim shim = shim(named(made));
    InstanceRef instance = shim.start(ref(), config("one"));
    Greeter object = (Greeter) shim.resolve(instance);
    Object first = TengriProxy.unwrap(object);
    shim.restart(instance);
    assertSame(object, shim.resolve(instance));
    assertNotSame(first, TengriProxy.unwrap(object));
    assertEquals("one", object.greet());
    shim.reconfigure(instance, config("two"));
    assertSame(object, shim.resolve(instance));
    assertEquals("two", object.greet());
    assertEquals(1, shim.running().size());
    assertEquals(instance.instanceId(), shim.running().get(0).instanceId());
  }

  @Test
  void jh_d41_a_call_that_has_begun_finishes_on_the_old_object_which_closes_after_it() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    boolean[] first = { true };
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      if (!first[0]) return new Named("new");
      first[0] = false;
      return new Slow(entered, release);
    }));
    InstanceRef instance = shim.start(ref(), config("x"));
    Greeter object = (Greeter) shim.resolve(instance);
    String[] result = new String[1];
    Thread caller = new Thread(() -> result[0] = object.greet());
    caller.start();
    assertTrue(entered.await(5, TimeUnit.SECONDS));
    Thread swapper = new Thread(() -> {
      try {
        shim.reconfigure(instance, config("y"));
      }
      catch (Exception e) {
        events.add("failed " + e);
      }
    });
    swapper.start();
    release.countDown();
    caller.join(10_000);
    swapper.join(10_000);
    assertEquals("slow", result[0]);
    assertEquals(List.of("slow end", "close slow"), events);
    assertEquals("new", object.greet());
  }

  /** An object whose call waits until it is released. */
  private final class Slow
    implements Greeter, AutoCloseable {

    private final CountDownLatch entered;

    private final CountDownLatch release;

    Slow(CountDownLatch entered, CountDownLatch release) {
      this.entered = entered;
      this.release = release;
    }

    @Override
    public String greet() {
      entered.countDown();
      try {
        release.await();
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      events.add("slow end");
      return "slow";
    }

    @Override
    public void close() {
      events.add("close slow");
    }
  }

  @Test
  void jh_d41_a_call_on_a_stopped_instance_raises_at_once() throws Exception {
    EmbeddedShim shim = shim(named(new ArrayList<>()));
    InstanceRef instance = shim.start(ref(), config("one"));
    Greeter object = (Greeter) shim.resolve(instance);
    shim.stop(instance);
    assertThrows(IllegalStateException.class, object::greet);
    assertThrows(InstanceNotFoundException.class, () -> shim.resolve(instance));
  }

  @Test
  void jh_d42_a_restart_closes_the_old_object_before_it_makes_the_new_one() throws Exception {
    EmbeddedShim shim = shim(named(new ArrayList<>()));
    InstanceRef instance = shim.start(ref(), config("one"));
    events.clear();
    shim.restart(instance);
    assertEquals(List.of("close one", "make one"), events);
  }

  @Test
  void jh_d69_a_failed_restart_removes_the_instance() throws Exception {
    int[] calls = new int[1];
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      if (++calls[0] > 1) throw new IllegalStateException("no object");
      return new Named("one");
    }));
    InstanceRef instance = shim.start(ref(), config("one"));
    Greeter object = (Greeter) shim.resolve(instance);
    assertThrows(ComponentFailedException.class, () -> shim.restart(instance));
    assertEquals(List.of("close one"), events);
    assertGone(shim, instance, object);
    // the way back is a new instance
    calls[0] = 0;
    InstanceRef fresh = shim.start(ref(), config("one"));
    assertEquals("one", ((Greeter) shim.resolve(fresh)).greet());
    assertEquals(1, shim.running().size());
  }

  /** The instance is not in running, its proxy raises, restart and reconfigure find no instance, and stop raises nothing. */
  private static void assertGone(EmbeddedShim shim, InstanceRef instance, Greeter object) throws Exception {
    assertTrue(shim.running().isEmpty());
    assertThrows(IllegalStateException.class, object::greet);
    assertThrows(InstanceNotFoundException.class, () -> shim.resolve(instance));
    assertThrows(InstanceNotFoundException.class, () -> shim.restart(instance));
    assertThrows(InstanceNotFoundException.class, () -> shim.reconfigure(instance, config("x")));
    shim.stop(instance);
  }

  @Test
  void jh_d69_a_factory_that_returns_no_object_at_restart_removes_the_instance() throws Exception {
    boolean[] none = new boolean[1];
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true,
      c -> none[0] ? null : new Named("one")));
    InstanceRef instance = shim.start(ref(), config("one"));
    Greeter object = (Greeter) shim.resolve(instance);
    none[0] = true;
    assertThrows(ComponentFailedException.class, () -> shim.restart(instance));
    assertGone(shim, instance, object);
    none[0] = false;
    assertEquals("one", ((Greeter) shim.resolve(shim.start(ref(), config("one")))).greet());
  }

  @Test
  void jh_d69_an_object_that_another_instance_holds_at_restart_removes_the_instance() throws Exception {
    Greeter shared = () -> "shared";
    Greeter own = () -> "own";
    boolean[] share = new boolean[1];
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(EmbeddedComponent.of("a", Greeter.class, null, null, false, false, c -> shared));
    shim.register(EmbeddedComponent.of("b", Greeter.class, null, null, false, false,
      c -> share[0] ? shared : own));
    shim.configShim(new ShimConfig(Map.of()));
    InstanceRef first = shim.start(new ComponentRef("a", "com.diamondq.tengri.test.Greeter"), null);
    InstanceRef other = shim.start(new ComponentRef("b", "com.diamondq.tengri.test.Greeter"), null);
    Greeter object = (Greeter) shim.resolve(other);
    share[0] = true;
    assertThrows(ComponentFailedException.class, () -> shim.restart(other));
    assertThrows(InstanceNotFoundException.class, () -> shim.resolve(other));
    assertThrows(IllegalStateException.class, object::greet);
    shim.stop(other);
    // the instance that holds the object is untouched
    assertEquals(1, shim.running().size());
    assertEquals("shared", ((Greeter) shim.resolve(first)).greet());
  }

  /** An object that needs a handle, which the shim has no Tengri object to make. */
  private final class NeedsHandle
    extends Named
    implements com.diamondq.tengri.TengriHandleAware {

    NeedsHandle() {
      super("handle");
    }

    @Override
    public void attach(com.diamondq.tengri.TengriHandle handle) {
    }
  }

  @Test
  void jh_d69_a_handle_that_fails_at_restart_removes_the_instance() throws Exception {
    boolean[] aware = new boolean[1];
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true,
      c -> aware[0] ? new NeedsHandle() : new Named("one")));
    InstanceRef instance = shim.start(ref(), config("one"));
    Greeter object = (Greeter) shim.resolve(instance);
    aware[0] = true;
    assertThrows(ComponentFailedException.class, () -> shim.restart(instance));
    // the new object is closed too
    assertEquals(List.of("close one", "close handle"), events);
    assertGone(shim, instance, object);
  }

  @Test
  void eo_d44_a_restart_with_a_call_stuck_in_the_old_object_succeeds() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    boolean[] first = { true };
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      if (!first[0]) return new Named("new");
      first[0] = false;
      return new Slow(entered, release);
    }));
    InstanceRef instance = shim.start(ref(), config("x"));
    Greeter object = (Greeter) shim.resolve(instance);
    // the wait limit is long: a restart that waited would not return in time
    TengriProxy.handle(object).orElseThrow().waitLimit(java.time.Duration.ofSeconds(60));
    String[] result = new String[1];
    Thread caller = new Thread(() -> result[0] = object.greet());
    caller.start();
    assertTrue(entered.await(5, TimeUnit.SECONDS));
    long begin = System.nanoTime();
    shim.restart(instance);
    assertTrue(System.nanoTime() - begin < TimeUnit.SECONDS.toNanos(20));
    // the old object closed with its call still running (EO-D44 point 1)
    assertEquals(List.of("close slow"), events);
    assertEquals(1, shim.running().size());
    assertEquals("new", object.greet());
    // the call that had begun stays on the old object (EO-D44 point 2)
    release.countDown();
    caller.join(10_000);
    assertEquals("slow", result[0]);
    assertEquals(List.of("close slow", "slow end"), events);
  }

  @Test
  void jh_d42_a_failed_restart_then_stop_closes_nothing_more() throws Exception {
    boolean[] fail = new boolean[1];
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      if (fail[0]) throw new IllegalStateException("no object");
      return new Named("one");
    }));
    InstanceRef instance = shim.start(ref(), config("one"));
    fail[0] = true;
    assertThrows(ComponentFailedException.class, () -> shim.restart(instance));
    shim.stop(instance);
    assertEquals(List.of("close one"), events);
    assertTrue(shim.running().isEmpty());
  }

  @Test
  void jh_d42_an_object_with_reconfigurable_takes_the_config_in_place() throws Exception {
    int[] made = new int[1];
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      made[0]++;
      return new InPlace(c.settings().get("name"));
    }));
    InstanceRef instance = shim.start(ref(), config("one"));
    Greeter object = (Greeter) shim.resolve(instance);
    Object real = TengriProxy.unwrap(object);
    shim.reconfigure(instance, config("two"));
    assertEquals(1, made[0]);
    assertSame(real, TengriProxy.unwrap(object));
    assertEquals("two", object.greet());
    assertEquals(List.of("reconfigure two"), events);
    // a restart makes a new object with the config that the reconfigure gave
    shim.restart(instance);
    assertEquals(2, made[0]);
    assertEquals("two", object.greet());
  }

  @Test
  void jh_d42_a_failed_in_place_reconfigure_raises_component_failed_and_keeps_the_config() throws Exception {
    List<String> seen = new ArrayList<>();
    EmbeddedShim shim = shim(EmbeddedComponent.of("a", Greeter.class, null, null, false, true, c -> {
      seen.add(c.settings().get("name"));
      return new InPlace(c.settings().get("name"));
    }));
    InstanceRef instance = shim.start(ref(), config("one"));
    assertThrows(ComponentFailedException.class, () -> shim.reconfigure(instance, config("bad")));
    shim.restart(instance);
    assertEquals(List.of("one", "one"), seen);
  }
}
