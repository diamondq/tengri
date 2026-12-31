package com.diamondq.tengri.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.integration.DeclaredRig.Spec;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * JE-D6: the host exports an object it already has in one call, and it is found and used as any embedded component, by an
 * embedded consumer and by a consumer of a component JAR, each through a declared entry (EO-D42) and through
 * {@code acquire} (rows 1 and 6 of the matrix of P-C23). The contract class is the one of the host class path, shared
 * with the JAR consumer (JH-D55).
 */
class ExportTest {

  /** A host object that counts its calls and tells whether it was closed. */
  static final class HostGreeter
    implements Greeter, AutoCloseable {

    final String text;

    final AtomicInteger calls = new AtomicInteger();

    volatile boolean closed;

    HostGreeter(String text) {
      this.text = text;
    }

    @Override
    public String greet() {
      return text + " " + calls.incrementAndGet();
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static Map<String, CapabilityValue> origin(String value) {
    return Map.of("origin", new CapabilityValue(null, null, value, null));
  }

  private static EmbeddedComponent embeddedConsumer(String id, String filter) {
    return EmbeddedComponent.of(id, Consumer.class, null, List.of(new ConfigEntryDescription("dep", "The provider",
      ConfigEntryKind.instance, true, false, null, DeclaredRig.GREETER_ID, filter, null)), false, true,
      config -> new DeclaredConsumer(config));
  }

  // ---- row 1: find and call, by a declared entry ----

  @Test
  void je_d6_eo_d42_row_1_a_jar_consumer_with_a_declared_entry_uses_an_exported_object(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf("exported"), null))) {
      HostGreeter object = new HostGreeter("host");
      rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      InstanceEntry<Consumer> consumer = rig.consumers().acquire(DeclaredRig.componentOf("c1"), StartPolicy.ALWAYS)
        .orElseThrow();
      assertEquals("uses host 1", consumer.instance().use());
      assertEquals(1, object.calls.get(), "the consumer called the exported object itself");
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf("exported")).size(), "the export is started by itself");
    }
  }

  @Test
  void je_d6_eo_d42_row_1_an_embedded_consumer_with_a_declared_entry_uses_an_exported_object(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      HostGreeter object = new HostGreeter("host");
      rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      rig.tengri.embeddedComponent(embeddedConsumer("embedded-consumer", DeclaredRig.originOf("exported")));
      InstanceEntry<Consumer> consumer = rig.consumers()
        .acquire(DeclaredRig.componentOf("embedded-consumer"), StartPolicy.ALWAYS)
        .orElseThrow();
      assertEquals("uses host 1", consumer.instance().use());
      assertEquals(1, object.calls.get());
    }
  }

  // ---- row 1: find and call, by acquire ----

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void je_d6_row_1_a_consumer_that_acquires_finds_an_exported_object(String shim, @TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      HostGreeter object = new HostGreeter("host");
      rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      Maker maker = rig.makers().acquire(DeclaredRig.componentOf(shim + "-maker"), StartPolicy.ALWAYS)
        .orElseThrow()
        .instance();
      Greeter greeter = maker.make(DeclaredRig.originOf("exported"));
      assertEquals("host 1", greeter.greet());
      assertEquals(1, object.calls.get());
      // the maker acquired with ALWAYS, so the second instance over the same object is its own (JE-D6 point 2)
      assertEquals(2, rig.greeters().find(DeclaredRig.originOf("exported")).size());
    }
  }

  @Test
  void je_d6_the_host_finds_and_acquires_an_exported_object_and_the_proxy_is_of_the_shared_contract(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      rig.tengri.export(Greeter.class, new HostGreeter("host"));
      InstanceEntry<Greeter> found = rig.greeters().find(DeclaredRig.componentOf(Greeter.class.getAnnotation(
        com.diamondq.tengri.Contract.class).value())).get(0);
      assertInstanceOf(Greeter.class, found.instance());
      assertEquals("host 1", found.instance().greet());
      assertEquals(found.ref().instanceId(), rig.greeters()
        .acquire(DeclaredRig.componentOf(DeclaredRig.GREETER_ID), StartPolicy.IF_NONE)
        .orElseThrow()
        .ref()
        .instanceId(), "IF_NONE takes the running instance of the export");
    }
  }

  // ---- row 3: two exports of one contract ----

  @Test
  void je_d6_eo_d39_two_exports_of_one_contract_are_told_apart_by_capabilities_and_the_first_wins(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      rig.tengri.export(Greeter.class, new HostGreeter("registered-first"), "z-export", origin("x"));
      rig.tengri.export(Greeter.class, new HostGreeter("registered-second"), "a-export", origin("x"));
      rig.tengri.export(Greeter.class, new HostGreeter("other"), "m-export", origin("y"));
      assertEquals("other 1", rig.greeters().acquire(DeclaredRig.originOf("y"), StartPolicy.NEVER).orElseThrow()
        .instance().greet());
      // within one shim the running instances follow the order in which they started (EO-D39 point 1)
      assertEquals("registered-first 1", rig.greeters().acquire(DeclaredRig.originOf("x"), StartPolicy.NEVER).orElseThrow()
        .instance().greet());
      assertEquals(2, rig.greeters().find(DeclaredRig.originOf("x")).size());
    }
  }

  // ---- row 6: ALWAYS shares one object ----

  @Test
  void je_d6_acquire_always_makes_instances_that_share_one_object_which_the_host_keeps(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      HostGreeter object = new HostGreeter("host");
      rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      InstanceEntry<Greeter> first = rig.greeters().acquire(DeclaredRig.originOf("exported"), StartPolicy.ALWAYS)
        .orElseThrow();
      InstanceEntry<Greeter> second = rig.greeters().acquire(DeclaredRig.originOf("exported"), StartPolicy.ALWAYS)
        .orElseThrow();
      assertNotEquals(first.ref().instanceId(), second.ref().instanceId());
      assertEquals("host 1", first.instance().greet());
      assertEquals("host 2", second.instance().greet(), "both instances call the one object");
      rig.greeters().stop(first);
      rig.greeters().stop(second);
      assertFalse(object.closed, "the host owns the object, so a stop does not close it");
    }
  }

  // ---- the factory form ----

  @Test
  void je_d6_the_factory_form_makes_an_object_for_each_start_and_the_shim_owns_it(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      java.util.List<HostGreeter> made = new java.util.concurrent.CopyOnWriteArrayList<>();
      rig.tengri.export(Greeter.class, config -> {
        HostGreeter made1 = new HostGreeter("made");
        made.add(made1);
        return made1;
      }, null);
      String filter = DeclaredRig.componentOf(DeclaredRig.GREETER_ID);
      assertTrue(rig.greeters().find(filter).isEmpty(), "the factory form is not started by itself");
      InstanceEntry<Greeter> first = rig.greeters().acquire(filter, StartPolicy.ALWAYS).orElseThrow();
      InstanceEntry<Greeter> second = rig.greeters().acquire(filter, StartPolicy.ALWAYS).orElseThrow();
      assertEquals(2, made.size());
      assertEquals("made 1", first.instance().greet());
      assertEquals("made 1", second.instance().greet(), "each instance has its own object");
      rig.greeters().stop(first);
      assertTrue(made.get(0).closed, "the shim owns the object of the factory form");
      assertFalse(made.get(1).closed);
    }
  }

  // ---- the rules of the call ----

  @Test
  void je_d6_a_taken_id_and_a_plain_interface_raise_and_the_builder_form_exports(@TempDir Path folder)
    throws IOException {
    HostGreeter object = new HostGreeter("built");
    ShimConfig jar = new ShimConfig(Map.of("folder", folder.toString()));
    try (Tengri tengri = Tengri.builder().jarShimConfig(jar).export(Greeter.class, object).build()) {
      assertEquals("built 1", tengri.finder(Greeter.class).find("").get(0).instance().greet());
      assertThrows(TengriException.class, () -> tengri.export(Greeter.class, new HostGreeter("again")),
        "the contract id is taken");
      tengri.export(Greeter.class, new HostGreeter("named"), "named", null);
      assertEquals(2, tengri.finder(Greeter.class).find("").size());
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Runnable.class, () -> {
      }));
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Greeter.class, null));
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Greeter.class, new HostGreeter("e"), "", null));
    }
    TengriException twice = assertThrows(TengriException.class,
      () -> Tengri.builder().jarShimConfig(jar).export(Greeter.class, object).export(Greeter.class, object).build());
    assertTrue(twice.getMessage().contains(DeclaredRig.GREETER_ID), twice.getMessage());
  }
}
