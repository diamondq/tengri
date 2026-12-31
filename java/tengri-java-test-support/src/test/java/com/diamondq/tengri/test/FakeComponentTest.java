package com.diamondq.tengri.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** Tests of {@link FakeComponent}. */
class FakeComponentTest {

  /** A contract with a value, a void, a component and an object result. */
  public interface Greeter {

    String greet(String name);

    void ping();

    Greeter child();

    Object any();

    int count();
  }

  @Test
  void jh_d67_value() {
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class).returns("greet", "hi").returns("count", 3);
    assertEquals("hi", fake.proxy().greet("x"));
    assertEquals(3, fake.proxy().count());
  }

  @Test
  void jh_d67_error() {
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class).throwing("ping", new IllegalStateException("boom"));
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> fake.proxy().ping());
    assertEquals("boom", e.getMessage());
  }

  @Test
  void jh_d67_blockAndRelease() throws Exception {
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class);
    FakeComponent.Block block = fake.blocking("greet", "late");
    CompletableFuture<String> result = CompletableFuture.supplyAsync(() -> fake.proxy().greet("a"));
    assertTrue(block.awaitEntered(5000));
    assertFalse(result.isDone());
    block.release();
    assertEquals("late", result.get(5, java.util.concurrent.TimeUnit.SECONDS));
  }

  @Test
  void jh_d67_recordedCalls() {
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class).returns("greet", "hi").returns("ping", null);
    fake.proxy().greet("a");
    fake.proxy().ping();
    fake.proxy().greet("b");
    assertEquals(3, fake.calls().size());
    assertEquals(List.of(new FakeComponent.Call("greet", List.of("a")), new FakeComponent.Call("greet", List.of("b"))),
      fake.calls("greet"));
    assertEquals(List.of(), fake.calls("ping").get(0).args());
  }

  @Test
  void jh_d67_unscriptedMethodFailsWithItsName() {
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class);
    AssertionError e = assertThrows(AssertionError.class, () -> fake.proxy().greet("a"));
    assertTrue(e.getMessage().contains("greet"));
    assertEquals(1, fake.calls("greet").size());
  }

  @Test
  void jh_d67_componentAndAnyResultsAreTheScriptedValues() {
    FakeComponent<Greeter> inner = FakeComponent.of(Greeter.class);
    Object any = new Object();
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class).returns("child", inner.proxy()).returns("any", any);
    assertSame(inner.proxy(), fake.proxy().child());
    assertSame(any, fake.proxy().any());
    assertEquals(0, inner.calls().size());
  }

  @Test
  void jh_d67_badScripts() {
    FakeComponent<Greeter> fake = FakeComponent.of(Greeter.class);
    assertThrows(IllegalArgumentException.class, () -> fake.returns("nothing", 1));
    fake.returns("count", "text");
    assertThrows(AssertionError.class, () -> fake.proxy().count());
    fake.returns("count", null);
    assertThrows(AssertionError.class, () -> fake.proxy().count());
  }
}
