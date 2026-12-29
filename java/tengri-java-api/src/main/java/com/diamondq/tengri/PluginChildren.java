package com.diamondq.tengri;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The child instances of an in-JVM shim (EO-D25, EO-D26, JH-D31): the plugins that a method of a plugin returned. A shim
 * that serves a Java host keeps one object of this class. It puts {@link #wrap} around the plugin object of each
 * instance that it starts, lists {@link #running()} with its own instances, resolves a child with {@link #resolve}, and
 * calls {@link #stop} and {@link #stopChildrenOf} when an instance stops and {@link #closeAll} when the shim closes.
 *
 * <p>
 * A child is an ordinary instance (EO-D25 point 1): it has an instance id that the shim's id maker gave, a
 * {@link PluginRef} with the plugin id {@code <parentPluginId>/<method>} and the interface of its parent, the
 * capability values of its parent, and a {@code parentInstanceId}. It is private (EO-D25 point 5): the host lists it in
 * {@code running()}, but its provider skips it. It ends with its parent: stopping an instance stops its children first
 * (EO-D25 point 4), and the object of a child is closed when it stops if it is an {@link AutoCloseable}. A plugin that
 * returns an instance that the host already knows (itself, or one it got from the provider) makes no child (EO-D26).
 */
public final class PluginChildren {

  private static final Logger LOG = Logger.getLogger(PluginChildren.class.getName());

  /**
   * A child instance.
   *
   * @param instance the instance, with the id of the shim (the host adds the name of the shim)
   * @param target the real plugin object that the method returned
   * @param object the plugin object that the caller got: the proxy of the child, or the target for an interface that is
   *        not marked
   */
  public record Child(PluginInstance instance, Object target, Object object) {
  }

  private final Supplier<Tengri> host;

  private final Supplier<String> idMaker;

  private final BiFunction<Object, Map<String, CapabilityValue>, Map<String, CapabilityValue>> capabilities;

  /** The children by instance id, in the order they were made. */
  private final Map<String, Child> children = new LinkedHashMap<>();

  /**
   * @param host gives the Tengri object that holds the shim, for {@link Tengri#knownInstance}; it may give null before
   *        the shim has been attached, and then only the object that was wrapped counts as known
   * @param idMaker makes the instance id of a new child, which is unique among the instances of the shim
   */
  public PluginChildren(Supplier<Tengri> host, Supplier<String> idMaker) {
    this(host, idMaker, (object, values) -> values);
  }

  /**
   * @param host gives the Tengri object that holds the shim, or null
   * @param idMaker makes the instance id of a new child
   * @param capabilities gives the capability values of a new child from the plugin object and the values that start as
   *        those of its parent (EO-D25 point 3). A shim whose interface has {@code instanceCapabilities} calls
   *        {@code capabilities(described)} on the object here and returns the answer, which replaces the values
   */
  public PluginChildren(Supplier<Tengri> host, Supplier<String> idMaker,
    BiFunction<Object, Map<String, CapabilityValue>, Map<String, CapabilityValue>> capabilities) {
    if (host == null || idMaker == null || capabilities == null) {
      throw new TengriInvalidCallException("The host, the id maker and the capabilities function are required");
    }
    this.host = host;
    this.idMaker = idMaker;
    this.capabilities = capabilities;
  }

  /**
   * Puts the proxy around the plugin object of an instance that the shim started (JH-D31 point 3). An interface that is
   * not marked with {@link TengriReturnsPlugin} gets the real object.
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface
   * @param target the real plugin object
   * @param current gives the instance as it is now, with its current capability values; it gives null once the instance
   *        has stopped, which makes a call on the object raise an {@link IllegalStateException}
   * @return the proxy, or the target
   */
  public <T> T wrap(Class<T> pluginInterface, T target, Supplier<PluginInstance> current) {
    return wrap(pluginInterface, target, current, false);
  }

  /**
   * Puts the proxy around the plugin object of an instance that the shim started, and checks the tag of an {@code any}
   * in each call when asked (JH-D35 point 2). A shim that serves a direct call (the embedded and JAR shims) asks for the
   * check: an interface that is marked with {@link TengriReturnsPlugin}, or has an {@code any} in a parameter or result,
   * gets the proxy, and any other interface gets the real object.
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface
   * @param target the real plugin object
   * @param current gives the instance as it is now; it gives null once the instance has stopped
   * @param checkAny whether a call checks the tag of its {@code any} arguments and result
   * @return the proxy, or the target
   */
  public <T> T wrap(Class<T> pluginInterface, T target, Supplier<PluginInstance> current, boolean checkAny) {
    if (!TengriProxy.isMarked(pluginInterface) && !(checkAny && AnyCallCheck.hasAny(pluginInterface))) {
      // no marked method and no any to check: nothing to hand over or to check (JH-D31, JH-D35)
      return target;
    }
    BooleanSupplier alive = () -> current.get() != null;
    Object[] proxy = new Object[1];
    TengriProxy.Returned handler = (method, returned) -> {
      if (returned == target || returned == proxy[0]) {
        // it returned itself: that is an instance the host knows, and it stays as it is (EO-D26 point 1)
        return proxy[0];
      }
      return returnedPlugin(pluginInterface, current, method, returned, checkAny);
    };
    proxy[0] = TengriProxy.wrap(pluginInterface, target, alive, handler, checkAny);
    return pluginInterface.cast(proxy[0]);
  }

  private <T> Object returnedPlugin(Class<T> pluginInterface, Supplier<PluginInstance> parentSupplier, String method,
    Object returned, boolean checkAny) {
    Tengri tengri = host.get();
    if (tengri != null) {
      Optional<TengriInstance<Object>> known = tengri.knownInstance(returned);
      if (known.isPresent()) {
        // EO-D26 point 1: no child, the result is that instance
        return known.get().plugin();
      }
    }
    PluginInstance parent = parentSupplier.get();
    if (parent == null) {
      throw new IllegalStateException("The plugin instance of " + pluginInterface.getName() + " has been stopped");
    }
    Object existing = existingChild(returned);
    if (existing != null) {
      return existing;
    }
    // EO-D25 point 3: the values start as the current values of the parent, except pluginId, which the host adds
    Map<String, CapabilityValue> values = new LinkedHashMap<>();
    if (parent.capabilities() != null) {
      values.putAll(parent.capabilities());
    }
    values.remove("pluginId");
    Map<String, CapabilityValue> own = capabilities.apply(returned, values);
    PluginRef ref = new PluginRef(parent.plugin().pluginId() + "/" + method, parent.plugin().interfaceId());
    String id = idMaker.get();
    PluginInstance child = new PluginInstance(id, ref, new LinkedHashMap<>(own == null ? values : own),
      parent.instanceId());
    Object object = wrap(pluginInterface, pluginInterface.cast(returned), () -> {
      synchronized (this) {
        Child current = children.get(id);
        return current == null ? null : current.instance();
      }
    }, checkAny);
    synchronized (this) {
      children.put(id, new Child(child, returned, object));
    }
    return object;
  }

  private synchronized Object existingChild(Object returned) {
    for (Child child : children.values()) {
      if (child.target() == returned) {
        return child.object();
      }
    }
    return null;
  }

  /**
   * @return the child instances, in the order they were made, to add to the {@code running()} of the shim
   */
  public synchronized List<PluginInstance> running() {
    List<PluginInstance> result = new ArrayList<>();
    for (Child child : children.values()) {
      result.add(child.instance());
    }
    return result;
  }

  /**
   * @param instanceId the instance id, as the shim knows it
   * @return the child, or empty when the id is not that of a child
   */
  public synchronized Optional<Child> child(String instanceId) {
    return Optional.ofNullable(instanceId == null ? null : children.get(instanceId));
  }

  /**
   * @param instanceId the instance id, as the shim knows it
   * @return the plugin object of the child for {@code resolve}, or empty when the id is not that of a child
   */
  public Optional<Object> resolve(String instanceId) {
    return child(instanceId).map(Child::object);
  }

  /**
   * Checks that an instance may be restarted or reconfigured: a child cannot, because the shim cannot rebuild it from a
   * config (EO-D25 point 6). A shim calls it at the start of {@code restart} and {@code reconfigure}.
   *
   * @param instanceId the instance id, as the shim knows it
   * @throws NotRestartableException when the id is that of a child
   */
  public void requireRestartable(String instanceId) throws NotRestartableException {
    if (child(instanceId).isPresent()) {
      throw new NotRestartableException(instanceId);
    }
  }

  /**
   * Stops a child and its own children, the deepest first, and closes the objects that are {@link AutoCloseable}
   * (EO-D25 point 4). An id that is not that of a child does nothing.
   *
   * @param instanceId the instance id, as the shim knows it
   * @return whether the id was that of a child
   */
  public boolean stop(String instanceId) {
    List<Child> removed = new ArrayList<>();
    synchronized (this) {
      if (instanceId == null || !children.containsKey(instanceId)) {
        return false;
      }
      collect(instanceId, removed);
    }
    close(removed);
    return true;
  }

  /**
   * Stops the children of an instance, which the shim calls before it stops the instance (EO-D25 point 4).
   *
   * @param instanceId the instance id of the parent, as the shim knows it
   */
  public void stopChildrenOf(String instanceId) {
    List<Child> removed = new ArrayList<>();
    synchronized (this) {
      for (Child child : new ArrayList<>(children.values())) {
        if (instanceId != null && instanceId.equals(child.instance().parentInstanceId())
          && children.containsKey(child.instance().instanceId())) {
          collect(child.instance().instanceId(), removed);
        }
      }
    }
    close(removed);
  }

  /**
   * Stops every child, which the shim calls when it closes (EO-D25 point 4).
   */
  public void closeAll() {
    List<Child> removed = new ArrayList<>();
    synchronized (this) {
      for (Child child : new ArrayList<>(children.values())) {
        if (children.containsKey(child.instance().instanceId())) {
          collect(child.instance().instanceId(), removed);
        }
      }
    }
    close(removed);
  }

  /** Removes a child and its descendants from the table, the deepest first, into the list. Call it with the lock. */
  private void collect(String instanceId, List<Child> removed) {
    for (Child child : new ArrayList<>(children.values())) {
      if (instanceId.equals(child.instance().parentInstanceId())) {
        collect(child.instance().instanceId(), removed);
      }
    }
    Child child = children.remove(instanceId);
    if (child != null) {
      removed.add(child);
    }
  }

  private static void close(List<Child> removed) {
    for (Child child : removed) {
      if (child.target() instanceof AutoCloseable closeable) {
        try {
          closeable.close();
        }
        catch (Exception e) {
          LOG.log(Level.WARNING, "The plugin object of " + child.instance().instanceId() + " did not close: " + e);
        }
      }
    }
  }
}
