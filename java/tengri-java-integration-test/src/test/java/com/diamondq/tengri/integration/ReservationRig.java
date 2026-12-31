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
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * One Tengri object with the slow, cycle and lazy components of the tests of EO-D40 and JH-D52, each in the jar shim and
 * in the embedded shim: {@code slow-jar}, {@code slow-embedded}, and {@code cyc-<shim>-1}, {@code cyc-<shim>-2},
 * {@code lazy-<shim>-1} and {@code lazy-<shim>-2} for each shim. The component id is also its capability {@code origin}.
 */
final class ReservationRig
  implements AutoCloseable {

  final Tengri tengri;

  /**
   * @param folder the folder of the component JAR
   * @param limit the wait limit of the builder, or null for the default
   * @throws IOException when the JAR cannot be written
   */
  ReservationRig(Path folder, Duration limit) throws IOException {
    Gate.reset();
    Cyc.FAILURES.clear();
    Map<String, String> sources = new LinkedHashMap<>();
    Map<String, String> headers = new LinkedHashMap<>();
    StringBuilder ids = new StringBuilder();
    addJar(sources, headers, ids, "slow-jar", "SlowGreeter");
    for (String kind : List.of("cyc", "lazy")) {
      for (int n = 1; n <= 2; n++) {
        addJar(sources, headers, ids, kind + "-jar-" + n, kind.equals("cyc") ? "Cyc" : "Lazy");
      }
    }
    headers.put("Tengri-Components", ids.toString());
    ComponentJars.build(folder.resolve("rig.jar"), sources, headers, Greeter.class, SlowGreeter.class, Cyc.class,
      Lazy.class, Gate.class);
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())));
    if (limit != null) {
      builder.waitLimit(limit);
    }
    builder.embeddedComponent(embedded("slow-embedded", SlowGreeter::new));
    for (int n = 1; n <= 2; n++) {
      builder.embeddedComponent(embedded("cyc-embedded-" + n, Cyc::new));
      builder.embeddedComponent(embedded("lazy-embedded-" + n, Lazy::new));
    }
    tengri = builder.build();
  }

  private static void addJar(Map<String, String> sources, Map<String, String> headers, StringBuilder ids, String id,
    String base) {
    String className = "p." + id.replace("-", "_");
    sources.put(className, "package p; import com.diamondq.tengri.shim.ComponentConfig;"
      + " public class " + id.replace("-", "_") + " extends com.diamondq.tengri.integration." + base + " {"
      + " public " + id.replace("-", "_") + "(ComponentConfig c) { super(c); } }");
    if (ids.length() > 0) {
      ids.append(',');
    }
    ids.append(id);
    String prefix = "Tengri-Component-" + id + "-";
    headers.put(prefix + "Interface", Greeter.class.getName());
    headers.put(prefix + "ContractId", "com.diamondq.tengri.test.Greeter");
    headers.put(prefix + "Class", className);
    headers.put(prefix + "Capabilities", "origin=" + id);
  }

  private static EmbeddedComponent embedded(String id, Function<ComponentConfig, Object> factory) {
    return EmbeddedComponent.of(id, Greeter.class, Map.of("origin", new CapabilityValue(null, null, id, null)), null,
      false, true, factory);
  }

  /**
   * @param id the component id, which is also its origin
   * @return the filter of the component
   */
  static String filterOf(String id) {
    return "(origin=" + id + ")";
  }

  /** @return the finder of the host for the greeters */
  ComponentFinder<Greeter> greeters() {
    return tengri.finder(Greeter.class);
  }

  @Override
  public void close() {
    // release the gates, so that a component that waits does not hold the close of the host
    Gate.release.countDown();
    Gate.closeRelease.countDown();
    tengri.close();
  }
}
