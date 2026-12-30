package com.diamondq.tengri.integration;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.test.ComponentJars;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One Tengri object with a {@link Maker} and a {@link Greeter} in each shim (JH-D56): the components {@code jar-maker},
 * {@code embedded-maker}, {@code jar-greeter} and {@code embedded-greeter}. The greeters have the capability
 * {@code origin}, {@code jar} or {@code embedded}.
 */
final class Rig
  implements AutoCloseable {

  private static final String GREETER_SOURCE = "package p; import com.diamondq.tengri.shim.ComponentConfig;"
    + " public class JarGreeter implements com.diamondq.tengri.integration.Greeter {"
    + " public JarGreeter(ComponentConfig c) { } public String greet() { return \"from the jar\"; } }";

  private static final String MAKER_SOURCE = "package p; import com.diamondq.tengri.shim.ComponentConfig;"
    + " public class JarMaker extends com.diamondq.tengri.integration.MakerImpl {"
    + " public JarMaker(ComponentConfig c) { super(c); } }";

  final Tengri tengri;

  Rig(Path folder) throws IOException {
    MakerImpl.reset();
    Map<String, String> greeter = new LinkedHashMap<>();
    greeter.put("Tengri-Components", "jar-greeter");
    greeter.put("Tengri-Component-jar-greeter-Interface", Greeter.class.getName());
    greeter.put("Tengri-Component-jar-greeter-ContractId", "com.diamondq.tengri.test.Greeter");
    greeter.put("Tengri-Component-jar-greeter-Class", "p.JarGreeter");
    greeter.put("Tengri-Component-jar-greeter-Capabilities", "origin=jar");
    ComponentJars.build(folder.resolve("jar-greeter.jar"), Map.of("p.JarGreeter", GREETER_SOURCE), greeter, Greeter.class);
    Map<String, String> maker = new LinkedHashMap<>();
    maker.put("Tengri-Components", "jar-maker");
    maker.put("Tengri-Component-jar-maker-Interface", Maker.class.getName());
    maker.put("Tengri-Component-jar-maker-ContractId", "com.diamondq.tengri.test.Maker");
    maker.put("Tengri-Component-jar-maker-Class", "p.JarMaker");
    ComponentJars.build(folder.resolve("jar-maker.jar"), Map.of("p.JarMaker", MAKER_SOURCE), maker, Greeter.class,
      Maker.class, MakerImpl.class);
    tengri = Tengri.builder()
      .jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())))
      .embeddedComponent(EmbeddedComponent.of("embedded-greeter", Greeter.class,
        Map.of("origin", new CapabilityValue(null, null, "embedded", null)), null, false, true,
        // a new object for each instance: the host tells instances apart by their objects
        (ComponentConfig config) -> new Greeter() {

          @Override
          public String greet() {
            return "from the host";
          }
        }))
      .embeddedComponent(EmbeddedComponent.of("embedded-maker", Maker.class, null, null, false, true,
        (ComponentConfig config) -> new MakerImpl(config)))
      .build();
  }

  /**
   * @param shim {@code jar} or {@code embedded}
   * @return the filter of the maker of that shim
   */
  static String makerOf(String shim) {
    return "(componentId=" + shim + "-maker)";
  }

  /**
   * @param shim {@code jar} or {@code embedded}
   * @return the filter of the greeter of that shim
   */
  static String greeterOf(String shim) {
    return "(origin=" + shim + ")";
  }

  /** @return the finder of the host for the makers */
  ComponentFinder<Maker> makers() {
    return tengri.finder(Maker.class);
  }

  /** @return the finder of the host for the greeters */
  ComponentFinder<Greeter> greeters() {
    return tengri.finder(Greeter.class);
  }

  /**
   * Starts a new maker of a shim, which the host owns.
   *
   * @param shim {@code jar} or {@code embedded}
   * @return the entry
   */
  InstanceEntry<Maker> newMaker(String shim) {
    return makers().acquire(makerOf(shim), StartPolicy.ALWAYS).orElseThrow();
  }

  @Override
  public void close() {
    tengri.close();
  }
}
