package com.diamondq.tengri.integration;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.test.ComponentJars;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * JH-D67: the conformance test runs on the same component packed in a component JAR for the Tengri JAR shim. The host
 * does not use the factory of the check, so the checks that need it are skipped, and the others run through the JAR shim.
 */
class JarWorkerConformanceTest
  extends WorkerConformance {

  @Override
  protected String componentId() {
    return "jar-worker";
  }

  @Override
  protected boolean usesFactory() {
    return false;
  }

  @Override
  protected Dependency dependency() {
    return null;
  }

  /** The JAR shim still waits for the running calls on a restart; JT-I15 (EO-D44) ends that, and this method goes then. */
  @Override
  protected RunningCall<Worker> runningCall() {
    return null;
  }

  @Override
  protected Tengri open(Function<ComponentConfig, Object> factory, List<EmbeddedComponent> extra) {
    try {
      Path root = Files.createTempDirectory("conformance");
      Path folder = Files.createDirectory(root.resolve("jars"));
      String prefix = "Tengri-Component-jar-worker-";
      Map<String, String> headers = new LinkedHashMap<>();
      headers.put("Tengri-Components", "jar-worker");
      headers.put(prefix + "Interface", Worker.class.getName());
      headers.put(prefix + "ContractId", "com.diamondq.tengri.test.Worker");
      headers.put(prefix + "Class", "p.JarWorker");
      headers.put(prefix + "Config", "name");
      headers.put(prefix + "Config-name-Kind", "text");
      headers.put(prefix + "Config-name-Description", "The name");
      headers.put(prefix + "Config-name-Required", "true");
      ComponentJars.build(folder.resolve("worker.jar"),
        Map.of("p.JarWorker",
          "package p; import com.diamondq.tengri.shim.ComponentConfig;"
            + " public class JarWorker extends com.diamondq.tengri.integration.ConformantWorker {"
            + " public JarWorker(ComponentConfig c) { super(c); } }"),
        headers, Worker.class, ConformantWorker.class);
      Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", folder.toString())));
      for (EmbeddedComponent component : extra)
        builder.embeddedComponent(component);
      return builder.build();
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
