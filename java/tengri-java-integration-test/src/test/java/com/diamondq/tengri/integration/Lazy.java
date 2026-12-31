package com.diamondq.tengri.integration;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.shim.ComponentConfig;

/**
 * A component that keeps its handle and asks for another one at its first call, so that two of them form a lazy cycle
 * (EO-D40, the lazy cycle that works). Its config has {@code name} and {@code wants}, the filter of the other one.
 */
public class Lazy
  implements Greeter, TengriHandleAware {

  private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

  private volatile TengriHandle handle;

  private final String name;

  private final String wants;

  /**
   * @param config the config
   */
  public Lazy(ComponentConfig config) {
    name = config.settings().get("name");
    wants = config.settings().get("wants");
  }

  @Override
  public void attach(TengriHandle handle) {
    this.handle = handle;
  }

  @Override
  public String greet() {
    int depth = DEPTH.get();
    if (depth >= 3) {
      return "end";
    }
    DEPTH.set(depth + 1);
    try {
      Greeter other = handle.finder(Greeter.class).acquire(wants, StartPolicy.IF_NONE).orElseThrow().instance();
      return name + ">" + other.greet();
    }
    finally {
      DEPTH.set(depth);
    }
  }
}
