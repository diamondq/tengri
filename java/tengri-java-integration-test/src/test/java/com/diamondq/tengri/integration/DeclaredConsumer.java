package com.diamondq.tengri.integration;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.shim.ComponentConfig;

/**
 * A consumer with a declared dependency (EO-D42): the value of its config entry {@code dep} is the instance id that the
 * host filled in, and the consumer finds that instance through the finder of its handle. The component JARs of the tests
 * make a subclass whose manifest declares the entry.
 */
public class DeclaredConsumer
  implements Consumer, TengriHandleAware {

  private final String dep;

  private volatile TengriHandle handle;

  /**
   * @param config the config, with the entry {@code dep}
   */
  public DeclaredConsumer(ComponentConfig config) {
    dep = config.settings().get("dep");
  }

  @Override
  public void attach(TengriHandle handle) {
    this.handle = handle;
  }

  private ComponentFinder<Greeter> finder() {
    return handle.finder(Greeter.class);
  }

  private InstanceEntry<Greeter> dependency() {
    return finder().find("").stream().filter(e -> e.ref().instanceId().equals(dep)).findFirst().orElseThrow();
  }

  @Override
  public String use() {
    return "uses " + dependency().instance().greet();
  }

  @Override
  public String dependencyId() {
    return dep;
  }

  @Override
  public void stopDependency() {
    finder().stop(dependency());
  }

  @Override
  public void reconfigureDependency() {
    finder().reconfigure(dependency(), new ComponentConfig(java.util.Map.of()));
  }

  @Override
  public void handOverDependency() {
    handle.handOver(dependency().instance());
  }
}
