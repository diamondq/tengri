package com.diamondq.tengri.shim.embedded;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** JH-D35 point 2: the embedded shim checks the tag of an any in a call, also for an interface that is not marked. */
class EmbeddedPluginShimAnyTest {

  /** An interface that is not marked with {@code @TengriReturnsPlugin} and has an any. */
  @TengriInterface("AnyApi")
  public interface AnyApi {

    Object echo(Object value);

    List<Object> many(List<Object> values);
  }

  /** An interface with no any. */
  @TengriInterface("NoAnyApi")
  public interface NoAnyApi {

    String name(String value);
  }

  private static EmbeddedPluginShim configured(EmbeddedPlugin plugin) throws Exception {
    EmbeddedPluginShim shim = new EmbeddedPluginShim();
    shim.register(plugin);
    shim.configShim(new PluginShimConfig(Map.of()));
    return shim;
  }

  private static Object resolve(EmbeddedPluginShim shim, String id, String interfaceId) throws Exception {
    PluginInstance instance = shim.start(new PluginRef(id, interfaceId), new PluginConfig(Map.of()));
    return shim.resolve(instance);
  }

  /** The object of the plugin returns what it is given, except for the model "bad", which it answers with an Integer. */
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
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("a", AnyApi.class, null, null, false, false,
      c -> new Echo()));
    AnyApi api = (AnyApi) resolve(shim, "a", "AnyApi");
    assertTrue(Proxy.isProxyClass(api.getClass()));
    assertThrows(TengriInvalidCallException.class, () -> api.echo(new Object()));
    assertThrows(TengriInvalidCallException.class, () -> api.echo(Integer.valueOf(1)));
    assertThrows(TengriInvalidCallException.class, () -> api.many(List.of("a", new Object())));
  }

  @Test
  void jh_d35_a_bad_any_result_raises_the_invalid_call_error() throws Exception {
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("a", AnyApi.class, null, null, false, false,
      c -> new Echo()));
    AnyApi api = (AnyApi) resolve(shim, "a", "AnyApi");
    assertThrows(TengriInvalidCallException.class, () -> api.echo("bad"));
  }

  @Test
  void jh_d35_a_good_any_goes_through() throws Exception {
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("a", AnyApi.class, null, null, false, false,
      c -> new Echo()));
    AnyApi api = (AnyApi) resolve(shim, "a", "AnyApi");
    assertEquals(5L, api.echo(5L));
    assertEquals("x", api.echo("x"));
    assertDoesNotThrow(() -> api.many(List.of("a", 2L, List.of(true))));
    assertEquals(List.of("a", 2L), api.many(List.of("a", 2L)));
  }

  @Test
  void jh_d41_a_plugin_with_no_any_gets_the_stable_proxy_which_checks_nothing() throws Exception {
    NoAnyApi real = value -> value;
    EmbeddedPluginShim shim = configured(EmbeddedPlugin.of("n", NoAnyApi.class, null, null, false, false,
      c -> real));
    Object object = resolve(shim, "n", "NoAnyApi");
    assertTrue(Proxy.isProxyClass(object.getClass()));
    assertSame(real, TengriProxy.unwrap(object));
    assertEquals("x", ((NoAnyApi) object).name("x"));
  }
}
