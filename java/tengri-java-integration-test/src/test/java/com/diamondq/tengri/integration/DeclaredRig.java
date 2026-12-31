package com.diamondq.tengri.integration;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.test.ComponentJars;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * One Tengri object for the declared way of use (EO-D42, JT-D11): a component JAR whose consumers declare a config entry
 * {@code dep} of kind {@code instance} in their manifest, and providers in both shims. The providers are the greeters
 * {@code jar-greeter} and {@code embedded-greeter} (capability {@code origin} {@code jar} or {@code embedded}), the slow
 * ones {@code slow-jar} and {@code slow-embedded} (the origin is the component id), and the makers {@code jar-maker}
 * and {@code embedded-maker}.
 */
final class DeclaredRig
  implements AutoCloseable {

  static final String GREETER_ID = "com.diamondq.tengri.test.Greeter";

  static final String CONSUMER_ID = "com.diamondq.tengri.test.Consumer";

  /**
   * A consumer of the component JAR.
   *
   * @param id the component id
   * @param contractId the contract id of its entry {@code dep}
   * @param contract the Java contract class of the entry ({@code -Interface})
   * @param filter the filter of the entry
   * @param shared the shared flag of the entry, or null to leave it out
   */
  record Spec(String id, String contractId, Class<?> contract, String filter, Boolean shared) {

    /** @return a consumer of a greeter */
    static Spec of(String id, String filter, Boolean shared) {
      return new Spec(id, GREETER_ID, Greeter.class, filter, shared);
    }

    /** @return a consumer of another consumer */
    static Spec ofConsumer(String id, String filter) {
      return new Spec(id, CONSUMER_ID, Consumer.class, filter, null);
    }
  }

  private static final String GREETER_SOURCE = "package p; import com.diamondq.tengri.shim.ComponentConfig;"
    + " public class JarGreeter implements com.diamondq.tengri.integration.Greeter {"
    + " public JarGreeter(ComponentConfig c) { } public String greet() { return \"from the jar\"; } }";

  final Tengri tengri;

  /**
   * @param folder the folder of the component JAR
   * @param limit the wait limit of the builder, or null for the default
   * @param specs the consumers
   * @throws IOException when the JAR cannot be written
   */
  DeclaredRig(Path folder, Duration limit, Spec... specs) throws IOException {
    MakerImpl.reset();
    Gate.reset();
    Map<String, String> sources = new LinkedHashMap<>();
    Map<String, String> headers = new LinkedHashMap<>();
    StringBuilder ids = new StringBuilder();
    for (Spec spec : specs) {
      String cls = "C_" + spec.id().replace("-", "_");
      sources.put("p." + cls, "package p; import com.diamondq.tengri.shim.ComponentConfig;"
        + " public class " + cls + " extends com.diamondq.tengri.integration.DeclaredConsumer {"
        + " public " + cls + "(ComponentConfig c) { super(c); } }");
      add(headers, ids, spec.id(), Consumer.class, CONSUMER_ID, "p." + cls, null);
      String prefix = "Tengri-Component-" + spec.id() + "-";
      headers.put(prefix + "Config", "dep");
      headers.put(prefix + "Config-dep-Kind", "instance");
      headers.put(prefix + "Config-dep-Description", "The provider");
      headers.put(prefix + "Config-dep-ContractId", spec.contractId());
      headers.put(prefix + "Config-dep-Interface", spec.contract().getName());
      headers.put(prefix + "Config-dep-Filter", spec.filter());
      if (spec.shared() != null) {
        headers.put(prefix + "Config-dep-Shared", spec.shared().toString());
      }
    }
    sources.put("p.JarGreeter", GREETER_SOURCE);
    add(headers, ids, "jar-greeter", Greeter.class, GREETER_ID, "p.JarGreeter", "origin=jar");
    sources.put("p.slow_jar", "package p; import com.diamondq.tengri.shim.ComponentConfig;"
      + " public class slow_jar extends com.diamondq.tengri.integration.SlowGreeter {"
      + " public slow_jar(ComponentConfig c) { super(c); } }");
    add(headers, ids, "slow-jar", Greeter.class, GREETER_ID, "p.slow_jar", "origin=slow-jar");
    sources.put("p.JarMaker", "package p; import com.diamondq.tengri.shim.ComponentConfig;"
      + " public class JarMaker extends com.diamondq.tengri.integration.MakerImpl {"
      + " public JarMaker(ComponentConfig c) { super(c); } }");
    add(headers, ids, "jar-maker", Maker.class, "com.diamondq.tengri.test.Maker", "p.JarMaker", null);
    headers.put("Tengri-Components", ids.toString());
    ComponentJars.build(folder.resolve("declared.jar"), sources, headers, Greeter.class, Consumer.class,
      DeclaredConsumer.class, SlowGreeter.class, Gate.class, Maker.class, MakerImpl.class);
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())));
    if (limit != null) {
      builder.waitLimit(limit);
    }
    builder.embeddedComponent(embedded("embedded-greeter", "embedded", config -> new Greeter() {

      @Override
      public String greet() {
        return "from the host";
      }
    }));
    builder.embeddedComponent(embedded("slow-embedded", "slow-embedded", SlowGreeter::new));
    builder.embeddedComponent(EmbeddedComponent.of("embedded-maker", Maker.class, null, null, false, true,
      (ComponentConfig config) -> new MakerImpl(config)));
    tengri = builder.build();
  }

  private static void add(Map<String, String> headers, StringBuilder ids, String id, Class<?> contract,
    String contractId, String className, String capabilities) {
    if (ids.length() > 0) {
      ids.append(',');
    }
    ids.append(id);
    String prefix = "Tengri-Component-" + id + "-";
    headers.put(prefix + "Interface", contract.getName());
    headers.put(prefix + "ContractId", contractId);
    headers.put(prefix + "Class", className);
    if (capabilities != null) {
      headers.put(prefix + "Capabilities", capabilities);
    }
  }

  private static EmbeddedComponent embedded(String id, String origin, Function<ComponentConfig, Object> factory) {
    return EmbeddedComponent.of(id, Greeter.class, Map.of("origin", new CapabilityValue(null, null, origin, null)), null,
      false, true, factory);
  }

  /**
   * @param id the component id
   * @return the filter of the component
   */
  static String componentOf(String id) {
    return "(componentId=" + id + ")";
  }

  /**
   * @param origin the origin of a greeter
   * @return the filter of that greeter
   */
  static String originOf(String origin) {
    return "(origin=" + origin + ")";
  }

  /** @return the finder of the host for the consumers */
  ComponentFinder<Consumer> consumers() {
    return tengri.finder(Consumer.class);
  }

  /** @return the finder of the host for the greeters */
  ComponentFinder<Greeter> greeters() {
    return tengri.finder(Greeter.class);
  }

  /** @return the finder of the host for the makers */
  ComponentFinder<Maker> makers() {
    return tengri.finder(Maker.class);
  }

  @Override
  public void close() {
    // release the gates, so that a component that waits does not hold the close of the host
    Gate.release.countDown();
    Gate.closeRelease.countDown();
    tengri.close();
  }
}
