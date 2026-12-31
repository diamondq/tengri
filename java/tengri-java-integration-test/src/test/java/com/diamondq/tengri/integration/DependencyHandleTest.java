package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.test.ComponentJars;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JH-D68: a consumer of the JAR shim and one of the embedded shim read the proxy of their declared dependency from their
 * handle in {@code attach}, and again later.
 */
class DependencyHandleTest {

  private static final String GREETER_ID = "com.diamondq.tengri.test.Greeter";

  private static final String CONSUMER_ID = "com.diamondq.tengri.test.Consumer";

  private static EmbeddedComponent greeter(String id, String greeting) {
    return EmbeddedComponent.of(id, Greeter.class, null, null, false, true, config -> (Greeter) () -> greeting);
  }

  private static EmbeddedComponent consumer(String id, Class<? extends ProxyConsumer> type, String filter) {
    ConfigEntryDescription entry = new ConfigEntryDescription("dep", "The provider", ConfigEntryKind.instance, true, false,
      null, GREETER_ID, filter, null);
    return EmbeddedComponent.of(id, Consumer.class, null, List.of(entry), false, true, config -> {
      try {
        return type.getConstructor(ComponentConfig.class).newInstance(config);
      }
      catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  private static Tengri tengri(Path folder) throws IOException {
    Map<String, String> sources = new LinkedHashMap<>();
    Map<String, String> headers = new LinkedHashMap<>();
    sources.put("p.JarConsumer", "package p; import com.diamondq.tengri.shim.ComponentConfig;"
      + " public class JarConsumer extends com.diamondq.tengri.integration.ProxyConsumer {"
      + " public JarConsumer(ComponentConfig c) { super(c); } }");
    String prefix = "Tengri-Component-jar-cons-";
    headers.put("Tengri-Components", "jar-cons");
    headers.put(prefix + "Interface", Consumer.class.getName());
    headers.put(prefix + "ContractId", CONSUMER_ID);
    headers.put(prefix + "Class", "p.JarConsumer");
    headers.put(prefix + "Config", "dep");
    headers.put(prefix + "Config-dep-Kind", "instance");
    headers.put(prefix + "Config-dep-Description", "The provider");
    headers.put(prefix + "Config-dep-ContractId", GREETER_ID);
    headers.put(prefix + "Config-dep-Interface", Greeter.class.getName());
    headers.put(prefix + "Config-dep-Filter", "(componentId=one)");
    ComponentJars.build(folder.resolve("proxy.jar"), sources, headers, Greeter.class, Consumer.class, ProxyConsumer.class);
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())));
    builder.embeddedComponent(greeter("one", "one"));
    builder.embeddedComponent(greeter("two", "two"));
    builder.embeddedComponent(consumer("replaced", ProxyConsumer.class, "(componentId=one)"));
    builder.embeddedComponent(consumer("in-place", InPlaceProxyConsumer.class, "(componentId=one)"));
    return builder.build();
  }

  private static InstanceEntry<Consumer> start(Tengri tengri, String id, ComponentConfig config) {
    return tengri.finder(Consumer.class).acquire("(componentId=" + id + ")", StartPolicy.ALWAYS, config).orElseThrow();
  }

  private static InstanceEntry<Greeter> greeterEntry(Tengri tengri, String id) {
    return tengri.finder(Greeter.class).acquire("(componentId=" + id + ")", StartPolicy.IF_NONE).orElseThrow();
  }

  @Test
  void jh_d68_an_embedded_consumer_reads_the_filled_value_in_attach(@TempDir Path folder) throws IOException {
    try (Tengri tengri = tengri(folder)) {
      assertEquals("attached one, now one", start(tengri, "replaced", new ComponentConfig(Map.of())).instance().use());
    }
  }

  @Test
  void jh_d68_an_embedded_consumer_reads_the_value_of_the_caller_in_attach(@TempDir Path folder) throws IOException {
    try (Tengri tengri = tengri(folder)) {
      String two = greeterEntry(tengri, "two").ref().instanceId();
      InstanceEntry<Consumer> consumer = start(tengri, "replaced", new ComponentConfig(Map.of("dep", two)));
      assertEquals("attached two, now two", consumer.instance().use());
      assertEquals(two, consumer.instance().dependencyId(), "the value in the config stays the instance id");
    }
  }

  @Test
  void jh_d68_a_jar_consumer_reads_the_filled_value_and_the_value_of_the_caller_in_attach(@TempDir Path folder)
    throws IOException {
    try (Tengri tengri = tengri(folder)) {
      InstanceEntry<Consumer> filled = start(tengri, "jar-cons", new ComponentConfig(Map.of()));
      assertEquals("attached one, now one", filled.instance().use());
      String two = greeterEntry(tengri, "two").ref().instanceId();
      InstanceEntry<Consumer> given = start(tengri, "jar-cons", new ComponentConfig(Map.of("dep", two)));
      assertEquals("attached two, now two", given.instance().use());
    }
  }

  @Test
  void jh_d68_a_reconfigure_that_makes_a_new_object_gives_the_proxy_of_the_new_value_in_attach(@TempDir Path folder)
    throws IOException {
    try (Tengri tengri = tengri(folder)) {
      InstanceEntry<Consumer> consumer = start(tengri, "replaced", new ComponentConfig(Map.of()));
      String two = greeterEntry(tengri, "two").ref().instanceId();
      tengri.finder(Consumer.class).reconfigure(consumer, new ComponentConfig(Map.of("dep", two)));
      assertEquals("attached two, now two", consumer.instance().use());
    }
  }

  @Test
  void jh_d68_a_reconfigure_in_place_gives_the_proxy_of_the_new_value_to_the_next_call(@TempDir Path folder)
    throws IOException {
    try (Tengri tengri = tengri(folder)) {
      InstanceEntry<Consumer> consumer = start(tengri, "in-place", new ComponentConfig(Map.of()));
      String two = greeterEntry(tengri, "two").ref().instanceId();
      tengri.finder(Consumer.class).reconfigure(consumer, new ComponentConfig(Map.of("dep", two)));
      assertEquals("attached one, now two", consumer.instance().use());
    }
  }

  @Test
  void jh_d68_a_stopped_provider_raises_the_error_of_an_instance_that_is_gone_on_the_next_call(@TempDir Path folder)
    throws IOException {
    try (Tengri tengri = tengri(folder)) {
      InstanceEntry<Consumer> consumer = start(tengri, "replaced", new ComponentConfig(Map.of()));
      tengri.finder(Greeter.class).stop(greeterEntry(tengri, "one"));
      assertThrows(IllegalStateException.class, () -> consumer.instance().use());
    }
  }
}
