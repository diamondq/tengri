package com.diamondq.tengri.integration;

import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.shim.ComponentConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * A component that asks for another one in its own start, from {@code attach}, and so makes a cycle (EO-D40 point 4). Its
 * config has {@code wants}, the filters that it and the components it starts ask for in turn, separated by a semicolon,
 * and {@code policy}, the start policy of each request.
 */
public class Cyc
  implements Greeter, TengriHandleAware {

  /** The failures that the requests of the objects of this class raised, in order, for the tests. */
  public static final List<Throwable> FAILURES = Collections.synchronizedList(new ArrayList<>());

  private final String[] wants;

  private final String policy;

  /**
   * @param config the config
   */
  public Cyc(ComponentConfig config) {
    String list = config.settings().get("wants");
    wants = list == null || list.isEmpty() ? new String[0] : list.split(";");
    String named = config.settings().get("policy");
    policy = named == null ? "IF_NONE" : named;
  }

  @Override
  public void attach(TengriHandle handle) {
    if (wants.length == 0) {
      return;
    }
    String rest = String.join(";", Arrays.copyOfRange(wants, 1, wants.length));
    try {
      handle.finder(Greeter.class).acquire(wants[0], StartPolicy.valueOf(policy),
        new ComponentConfig(Map.of("wants", rest, "policy", policy)));
    }
    catch (RuntimeException e) {
      FAILURES.add(e);
      throw e;
    }
  }

  @Override
  public String greet() {
    return "cyc";
  }
}
