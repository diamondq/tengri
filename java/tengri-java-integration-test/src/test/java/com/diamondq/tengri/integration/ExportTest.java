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
import com.diamondq.tengri.TengriExport;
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
      // the maker acquires with ALWAYS: the export has one instance (JE-D9 point 3), so a second start is refused
      assertThrows(TengriException.class, () -> maker.make(DeclaredRig.originOf("exported")));
      assertEquals(0, object.calls.get());
      List<InstanceEntry<Greeter>> found = rig.greeters().find(DeclaredRig.originOf("exported"));
      assertEquals(1, found.size());
      assertEquals("host 1", found.get(0).instance().greet());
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
  void je_d10_acquire_always_of_an_exported_object_is_refused_while_it_runs_and_a_stop_ends_the_export(
    @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      HostGreeter object = new HostGreeter("host");
      rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      assertThrows(TengriException.class,
        () -> rig.greeters().acquire(DeclaredRig.originOf("exported"), StartPolicy.ALWAYS));
      InstanceEntry<Greeter> first = rig.greeters().find(DeclaredRig.originOf("exported")).get(0);
      assertEquals("host 1", first.instance().greet());
      rig.greeters().stop(first);
      assertFalse(object.closed, "the host owns the object, so a stop does not close it");
      // JE-D10: the end of the instance ends the export, so nothing is left to acquire
      assertTrue(rig.greeters().find(DeclaredRig.originOf("exported")).isEmpty());
      assertTrue(rig.greeters().acquire(DeclaredRig.originOf("exported"), StartPolicy.ALWAYS).isEmpty());
      // and the same object can be exported afresh, which runs
      rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      InstanceEntry<Greeter> again = rig.greeters().find(DeclaredRig.originOf("exported")).get(0);
      assertNotEquals(first.ref().instanceId(), again.ref().instanceId());
      assertEquals("host 2", again.instance().greet());
    }
  }

  @Test
  void je_d9_an_object_exported_twice_is_refused_at_the_registration_also_on_the_builder(@TempDir Path folder)
    throws IOException {
    HostGreeter object = new HostGreeter("host");
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())));
    builder.export(Greeter.class, object, "one", origin("one"));
    assertThrows(TengriInvalidCallException.class, () -> builder.export(Greeter.class, object, "two", origin("two")));
    try (Tengri tengri = builder.build()) {
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Greeter.class, object, "three", origin("three")));
      assertEquals(1, tengri.finder(Greeter.class).find("").size());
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
    Tengri.Builder builder = Tengri.builder().jarShimConfig(jar);
    builder.export(Greeter.class, object);
    try (Tengri tengri = builder.build()) {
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
    Tengri.Builder twiceBuilder = Tengri.builder().jarShimConfig(jar);
    twiceBuilder.export(Greeter.class, object);
    TengriException twice = assertThrows(TengriInvalidCallException.class,
      () -> twiceBuilder.export(Greeter.class, object));
    assertTrue(twice.getMessage().contains(DeclaredRig.GREETER_ID), twice.getMessage());
  }

  @Test
  void je_d7_the_builder_export_withdraws_before_and_after_the_build(@TempDir Path folder) throws IOException {
    ShimConfig jar = new ShimConfig(Map.of("folder", folder.toString()));
    Tengri.Builder builder = Tengri.builder().jarShimConfig(jar);
    builder.export(Greeter.class, new HostGreeter("kept"), "kept", null);
    TengriExport early = builder.export(Greeter.class, new HostGreeter("early"), "early", null);
    assertEquals("early", early.componentId());
    early.close();
    TengriExport late = builder.export(Greeter.class, new HostGreeter("late"), "late", null);
    try (Tengri tengri = builder.build()) {
      assertEquals(2, tengri.finder(Greeter.class).find("").size(), "the early export was taken out before build");
      late.close();
      assertEquals(1, tengri.finder(Greeter.class).find("").size(), "the late export is withdrawn from the built object");
      late.close();
    }
  }

  // ---- JE-D7: the checks at the call, the withdrawal and the close order ----

  /** A contract class without {@code @Contract}. */
  public interface Plain {
  }

  @Test
  @SuppressWarnings({"rawtypes", "unchecked"})
  void je_d7_a_missing_contract_an_object_that_is_not_an_instance_and_a_duplicate_id_raise_at_the_call(
    @TempDir Path folder) throws IOException {
    ShimConfig jar = new ShimConfig(Map.of("folder", folder.toString()));
    try (Tengri tengri = Tengri.builder().jarShimConfig(jar).build()) {
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Plain.class, new Plain() {
      }), "no @Contract");
      assertThrows(TengriInvalidCallException.class, () -> tengri.export((Class) Greeter.class, "not a greeter"),
        "not an instance of the contract");
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Greeter.class, new HostGreeter("e"), "", null),
        "an empty name");
      assertThrows(TengriInvalidCallException.class, () -> tengri.export(Plain.class, config -> new Plain() {
      }, null), "no @Contract on the factory form");
      try (TengriExport first = tengri.export(Greeter.class, new HostGreeter("one"))) {
        assertEquals(DeclaredRig.GREETER_ID, first.componentId());
        assertThrows(TengriInvalidCallException.class, () -> tengri.export(Greeter.class, new HostGreeter("two")),
          "the object form: the id is taken");
        assertThrows(TengriInvalidCallException.class, () -> tengri.export(Greeter.class, config -> new HostGreeter("f"),
          null), "the factory form: the id is taken");
        assertEquals("one 1", tengri.finder(Greeter.class).find("").get(0).instance().greet(), "nothing was replaced");
      }
    }
  }

  @Test
  void je_d7_a_withdrawal_stops_the_instances_gives_the_gone_error_and_does_not_close_the_object(@TempDir Path folder)
    throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      HostGreeter object = new HostGreeter("host");
      TengriExport export = rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      assertEquals("exported-greeter", export.componentId());
      Greeter held = rig.greeters().find(DeclaredRig.originOf("exported")).get(0).instance();
      assertEquals("host 1", held.greet());
      export.close();
      assertTrue(rig.greeters().find(DeclaredRig.originOf("exported")).isEmpty(), "the instances are stopped");
      assertThrows(IllegalStateException.class, held::greet, "the holder of the proxy gets the error of an instance that is gone");
      assertFalse(object.closed, "the host owns the object, so a withdrawal does not close it");
      export.close();
      // the id is free again, and a second close of the old export does not remove the new one
      TengriExport again = rig.tengri.export(Greeter.class, new HostGreeter("again"), "exported-greeter",
        origin("exported"));
      export.close();
      assertEquals("again 1", rig.greeters().find(DeclaredRig.originOf("exported")).get(0).instance().greet());
      again.close();
      assertTrue(rig.greeters().find(DeclaredRig.originOf("exported")).isEmpty());
    }
  }

  @Test
  void je_d7_the_factory_form_is_withdrawn_and_closes_what_it_made(@TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null)) {
      java.util.List<HostGreeter> made = new java.util.concurrent.CopyOnWriteArrayList<>();
      TengriExport export = rig.tengri.export(Greeter.class, config -> {
        HostGreeter each = new HostGreeter("made");
        made.add(each);
        return each;
      }, null);
      rig.greeters().acquire(DeclaredRig.componentOf(DeclaredRig.GREETER_ID), StartPolicy.ALWAYS).orElseThrow();
      export.close();
      assertTrue(made.get(0).closed, "the shim owns what the factory made");
      assertTrue(rig.greeters().find("").isEmpty());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"jar", "embedded"})
  void je_d7_eo_d41_a_consumer_cannot_stop_an_export(String shim, @TempDir Path folder) throws IOException {
    try (DeclaredRig rig = new DeclaredRig(folder, null, Spec.of("c1", DeclaredRig.originOf("exported"), null))) {
      HostGreeter object = new HostGreeter("host");
      TengriExport export = rig.tengri.export(Greeter.class, object, "exported-greeter", origin("exported"));
      rig.tengri.embeddedComponent(embeddedConsumer("embedded-consumer", DeclaredRig.originOf("exported")));
      String consumerId = shim.equals("jar") ? "c1" : "embedded-consumer";
      Consumer consumer = rig.consumers().acquire(DeclaredRig.componentOf(consumerId), StartPolicy.ALWAYS)
        .orElseThrow().instance();
      assertThrows(TengriInvalidCallException.class, consumer::stopDependency);
      assertThrows(TengriInvalidCallException.class, consumer::reconfigureDependency);
      assertEquals(1, rig.greeters().find(DeclaredRig.originOf("exported")).size(), "the export still runs");
      export.close();
      assertTrue(rig.greeters().find(DeclaredRig.originOf("exported")).isEmpty(), "the host withdrew it");
    }
  }

  /** A consumer that calls an exported object when it is closed. */
  public static final class ClosingConsumer
    implements AutoCloseable, com.diamondq.tengri.TengriHandleAware {

    private volatile com.diamondq.tengri.TengriHandle handle;

    volatile String lastGreeting;

    @Override
    public void attach(com.diamondq.tengri.TengriHandle handle) {
      this.handle = handle;
    }

    @Override
    public void close() {
      lastGreeting = handle.finder(Greeter.class).find("").get(0).instance().greet();
    }
  }

  @Test
  void je_d7_jh_d53_a_consumers_close_calls_an_export_when_the_host_closes_the_tengri_object_first(
    @TempDir Path folder) throws IOException {
    HostGreeter object = new HostGreeter("host");
    ClosingConsumer consumer = new ClosingConsumer();
    ShimConfig jar = new ShimConfig(Map.of("folder", folder.toString()));
    Tengri.Builder builder = Tengri.builder().jarShimConfig(jar);
    builder.export(Greeter.class, object);
    Tengri tengri = builder.build();
    tengri.embeddedComponent(new EmbeddedComponent("closing-consumer", "com.diamondq.tengri.test.ClosingConsumer", null, null,
      true, true, config -> consumer));
    assertNotEquals(null, consumer.handle, "the consumer is started and has its handle");
    // the host closes the Tengri object first, then the resource that it exported
    tengri.close();
    assertEquals("host 1", consumer.lastGreeting, "the close of the consumer still reached the export");
    assertFalse(object.closed, "the host closes its own object after the Tengri object");
    object.close();
    assertTrue(object.closed);
  }
}
