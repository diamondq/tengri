package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.diamondq.tengri.shim.PluginShimConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Tests of {@link TengriAware} (JH-D24). */
class TengriAwareTest {

  /** A shim that keeps the object that it is given and notes where in its calls that happened. */
  static final class AwareShim extends TengriHostApiTest.FakeShim
    implements TengriAware {

    Tengri attached;

    int attachedAfterCalls = -1;

    AwareShim(String prefix) {
      super(prefix);
    }

    @Override
    public void attach(Tengri tengri) {
      attached = tengri;
      attachedAfterCalls = calls.size();
    }
  }

  @Test
  void jh_d24_a_shim_that_is_tengri_aware_gets_the_object_before_configShim() {
    AwareShim shim = new AwareShim("a");
    Tengri tengri = TengriImpl.builder().shimForTest("aware", shim, new PluginShimConfig(Map.of())).build();
    assertSame(tengri, shim.attached);
    assertEquals(0, shim.attachedAfterCalls, "attach is called before describeShim and configShim");
    assertEquals(List.of("describeShim", "configShim"), shim.calls);
  }

  @Test
  void jh_d24_the_attached_object_gives_a_provider() {
    AwareShim shim = new AwareShim("a");
    TengriImpl.builder().shimForTest("aware", shim, new PluginShimConfig(Map.of())).build();
    assertNotNull(shim.attached.provider(TengriHostApiTest.Greeter.class));
  }

  @Test
  void jh_d24_the_host_adds_the_plugin_id_as_a_capability_of_a_running_instance() {
    TengriHostApiTest.FakeShim shim = new TengriHostApiTest.FakeShim("a");
    shim.running("one", "Greeter", Map.of(), "hello");
    shim.running("two", "Greeter", Map.of(), "world");
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
    TengriProvider<TengriHostApiTest.Greeter> provider = tengri.provider(TengriHostApiTest.Greeter.class);
    List<TengriInstance<TengriHostApiTest.Greeter>> found = provider.find("(pluginId=two)");
    assertEquals(1, found.size());
    assertEquals("world", found.get(0).plugin().greet());
    assertEquals(0, provider.find("(pluginId=three)").size());
  }

  @Test
  void jh_d24_get_with_the_plugin_id_starts_that_plugin() {
    TengriHostApiTest.FakeShim shim = new TengriHostApiTest.FakeShim("a");
    shim.plugin("one", "Greeter", Map.of());
    shim.plugin("two", "Greeter", Map.of());
    Tengri tengri = TengriImpl.builder().shimForTest("fake", shim, new PluginShimConfig(Map.of())).build();
    TengriProvider<TengriHostApiTest.Greeter> provider = tengri.provider(TengriHostApiTest.Greeter.class);
    assertEquals(true, provider.get("(pluginId=two)", StartPolicy.ALWAYS).isPresent());
    assertEquals(1, shim.instances.size());
    assertEquals("two", shim.instances.values().iterator().next().plugin().pluginId());
  }

  @Test
  void jh_d24_a_shim_that_is_not_tengri_aware_is_not_touched() {
    TengriHostApiTest.FakeShim plain = new TengriHostApiTest.FakeShim("p");
    AwareShim aware = new AwareShim("a");
    TengriImpl.builder().shimForTest("plain", plain, new PluginShimConfig(Map.of()))
      .shimForTest("aware", aware, new PluginShimConfig(Map.of())).build();
    assertEquals(List.of("describeShim", "configShim"), plain.calls);
  }
}
