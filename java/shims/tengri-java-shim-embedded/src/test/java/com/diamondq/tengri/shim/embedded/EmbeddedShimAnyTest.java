package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** JH-D35 point 2: the embedded shim checks the tag of an any in a call, also for a contract that is not marked. */
class EmbeddedShimAnyTest {

  /** A contract that is not marked with {@code @ReturnsInstance} and has an any. */
  @Contract("com.diamondq.tengri.test.AnyApi")
  public interface AnyApi {

    Object echo(Object value);

    List<Object> many(List<Object> values);
  }

  /** A contract with no any. */
  @Contract("com.diamondq.tengri.test.NoAnyApi")
  public interface NoAnyApi {

    String name(String value);
  }

  private static EmbeddedShim configured(EmbeddedComponent component) throws Exception {
    EmbeddedShim shim = new EmbeddedShim();
    shim.register(component);
    shim.configShim(new ShimConfig(Map.of()));
    return shim;
  }

  private static Object resolve(EmbeddedShim shim, String id, String contractId) throws Exception {
    InstanceRef instance = shim.start(new ComponentRef(id, contractId), new ComponentConfig(Map.of()));
    return shim.resolve(instance);
  }

  /** The object of the component returns what it is given, except for the model "bad", which it answers with an Integer. */
  private static final class Echo
    implements AnyApi {

    @Override
    public Object echo(Object value) {
      return "bad".equals(value) ? Integer.valueOf(7) : value;
    }

    @Override
    public List<Object> many(List<Object> values) {
      return values;
    }
  }

  @Test
  void jh_d35_a_bad_any_argument_raises_the_invalid_call_error() throws Exception {
    EmbeddedShim shim = configured(EmbeddedComponent.of("a", AnyApi.class, null, null, false, false,
      c -> new Echo()));
    AnyApi api = (AnyApi) resolve(shim, "a", "com.diamondq.tengri.test.AnyApi");
    assertTrue(Proxy.isProxyClass(api.getClass()));
    assertThrows(TengriInvalidCallException.class, () -> api.echo(new Object()));
    assertThrows(TengriInvalidCallException.class, () -> api.echo(Integer.valueOf(1)));
    assertThrows(TengriInvalidCallException.class, () -> api.many(List.of("a", new Object())));
  }

  @Test
  void jh_d35_a_bad_any_result_raises_the_invalid_call_error() throws Exception {
    EmbeddedShim shim = configured(EmbeddedComponent.of("a", AnyApi.class, null, null, false, false,
      c -> new Echo()));
    AnyApi api = (AnyApi) resolve(shim, "a", "com.diamondq.tengri.test.AnyApi");
    assertThrows(TengriInvalidCallException.class, () -> api.echo("bad"));
  }

  @Test
  void jh_d35_a_good_any_goes_through() throws Exception {
    EmbeddedShim shim = configured(EmbeddedComponent.of("a", AnyApi.class, null, null, false, false,
      c -> new Echo()));
    AnyApi api = (AnyApi) resolve(shim, "a", "com.diamondq.tengri.test.AnyApi");
    assertEquals(5L, api.echo(5L));
    assertEquals("x", api.echo("x"));
    assertDoesNotThrow(() -> api.many(List.of("a", 2L, List.of(true))));
    assertEquals(List.of("a", 2L), api.many(List.of("a", 2L)));
  }

  @Test
  void jh_d41_a_component_with_no_any_gets_the_stable_proxy_which_checks_nothing() throws Exception {
    NoAnyApi real = value -> value;
    EmbeddedShim shim = configured(EmbeddedComponent.of("n", NoAnyApi.class, null, null, false, false,
      c -> real));
    Object object = resolve(shim, "n", "com.diamondq.tengri.test.NoAnyApi");
    assertTrue(Proxy.isProxyClass(object.getClass()));
    assertSame(real, TengriProxy.unwrap(object));
    assertEquals("x", ((NoAnyApi) object).name("x"));
  }
}
