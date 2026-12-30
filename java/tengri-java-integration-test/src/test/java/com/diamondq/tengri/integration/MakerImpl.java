package com.diamondq.tengri.integration;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.shim.ComponentConfig;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A component that acquires greeters with {@code ALWAYS} through its handle and stops what it made in its own
 * {@code close()} (EO-D41 point 3). The jar tests make a subclass in a component JAR, and the embedded tests use it as
 * it is, so that both shims run the same code.
 */
public class MakerImpl
  implements Maker, TengriHandleAware, AutoCloseable {

  /** Every handle that an object of this class was given, in order, for the tests. */
  public static final List<TengriHandle> HANDLES = Collections.synchronizedList(new ArrayList<>());

  private volatile TengriHandle handle;

  private final List<Greeter> made = new CopyOnWriteArrayList<>();

  /**
   * @param config the config, which is not used
   */
  public MakerImpl(ComponentConfig config) {
  }

  /** Forgets the handles of an earlier test. */
  public static void reset() {
    HANDLES.clear();
  }

  @Override
  public void attach(TengriHandle handle) {
    this.handle = handle;
    HANDLES.add(handle);
  }

  private ComponentFinder<Greeter> finder() {
    return handle.finder(Greeter.class);
  }

  @Override
  public Greeter make(String filter) {
    InstanceEntry<Greeter> entry = finder().acquire(filter, StartPolicy.ALWAYS).orElseThrow();
    made.add(entry.instance());
    return entry.instance();
  }

  @Override
  public Greeter makeAndHandOver(String filter) {
    InstanceEntry<Greeter> entry = finder().acquire(filter, StartPolicy.ALWAYS).orElseThrow();
    handle.handOver(entry.instance());
    return entry.instance();
  }

  @Override
  public void handOver(Greeter greeter) {
    handle.handOver(greeter);
  }

  @Override
  public void handOverObject(Object object) {
    handle.handOver(object);
  }

  @Override
  public void stop(Greeter greeter) {
    ComponentFinder<Greeter> finder = finder();
    finder.stop(finder.instanceOf(greeter).orElseThrow());
  }

  @Override
  public void reconfigure(Greeter greeter) {
    ComponentFinder<Greeter> finder = finder();
    finder.reconfigure(finder.instanceOf(greeter).orElseThrow(), new ComponentConfig(java.util.Map.of()));
  }

  @Override
  public void close() {
    ComponentFinder<Greeter> finder = finder();
    for (Greeter greeter : made) {
      finder.instanceOf(greeter).ifPresent(finder::stop);
    }
  }
}
