package com.diamondq.tengri.integration;

import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.shim.ComponentConfig;

/**
 * A consumer that gets the proxy of its declared dependency from its handle (JH-D68): it reads it in {@code attach}, and
 * again at each call of {@link #use()}.
 */
public class ProxyConsumer
  implements Consumer, TengriHandleAware {

  private final String dep;

  private volatile TengriHandle handle;

  private volatile Greeter attached;

  /**
   * @param config the config, with the entry {@code dep}
   */
  public ProxyConsumer(ComponentConfig config) {
    dep = config.settings().get("dep");
  }

  @Override
  public void attach(TengriHandle handle) {
    this.handle = handle;
    attached = handle.dependency("dep", Greeter.class);
  }

  /**
   * @return the greeting of the proxy that {@code attach} read, and the one of the proxy that the handle gives now
   */
  @Override
  public String use() {
    return "attached " + attached.greet() + ", now " + handle.dependency("dep", Greeter.class).greet();
  }

  @Override
  public String dependencyId() {
    return dep;
  }

  @Override
  public void stopDependency() {
    throw new UnsupportedOperationException();
  }

  @Override
  public void reconfigureDependency() {
    throw new UnsupportedOperationException();
  }

  @Override
  public void handOverDependency() {
    throw new UnsupportedOperationException();
  }
}
