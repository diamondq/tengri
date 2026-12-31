package com.diamondq.tengri;

import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The object that a Java host builds with {@link #builder()} and passes around (JH-D6). It holds no global state: two
 * objects share nothing.
 *
 * <p>
 * This is an interface of the API (JH-D37 point 3). The implementation is in the module tengri-java-impl, which
 * registers a {@link TengriFactory} in {@code META-INF/services}; {@link #builder()} finds it with a
 * {@code ServiceLoader}, so a host compiles against the API and runs with the implementation on its class path.
 */
public interface Tengri
  extends AutoCloseable {

  /**
   * Makes a new builder with the {@link TengriFactory} on the class path (JH-D37 points 3 and 4). Each {@code build()}
   * of the builder makes a new object that shares nothing with another.
   *
   * @return a new builder
   * @throws TengriException when no factory is on the class path (the message names the module tengri-java-impl), or
   *         when more than one is (the message names them)
   */
  static Builder builder() {
    return TengriFactories.find(Thread.currentThread().getContextClassLoader()).newBuilder();
  }

  /**
   * Registers an embedded component after {@code build()} (JE-D1 point 2). The embedded shim sees it from now on.
   *
   * @param component the component
   * @throws TengriInvalidCallException when the component is null
   * @throws TengriException when the component id is already registered (JE-D1 point 3), or when this object has no
   *         embedded shim
   */
  void embeddedComponent(EmbeddedComponent component);

  /**
   * Exports an object that the host already has as an embedded component, with no wrapper (JE-D6 points 1 and 2). It is
   * started, owned by the host and shared by every instance; its component id is the contract id.
   *
   * @param <T> the contract
   * @param contract the contract, which carries {@link Contract}
   * @param object the object
   * @return the export, whose {@code close()} withdraws it (JE-D7 point 2)
   * @throws TengriInvalidCallException when the contract has no {@link Contract}, the object is null or not an instance of
   *         the contract, or the component id is already registered (JE-D7 point 1)
   * @throws TengriException when this object has no embedded shim
   */
  default <T> TengriExport export(Class<T> contract, T object) {
    return export(contract, object, null, null);
  }

  /**
   * Exports an object as an embedded component with a name and capability values (JE-D6 point 2).
   *
   * @param <T> the contract
   * @param contract the contract, which carries {@link Contract}
   * @param object the object
   * @param name the component id, or null for the contract id
   * @param capabilities the capability values that tell apart two exports of one contract (EO-D17), or null for none
   * @return the export, whose {@code close()} withdraws it (JE-D7 point 2)
   * @throws TengriInvalidCallException when the contract has no {@link Contract}, the object is null or not an instance of
   *         the contract, the name is empty, or the component id is already registered (JE-D7 point 1)
   * @throws TengriException when this object has no embedded shim
   */
  default <T> TengriExport export(Class<T> contract, T object, String name, Map<String, CapabilityValue> capabilities) {
    return register(EmbeddedComponent.ofObject(contract, object, name, capabilities));
  }

  /**
   * Registers a component and returns the export that withdraws it (JE-D7 point 2).
   *
   * @param component the component
   * @return the export
   */
  private TengriExport register(EmbeddedComponent component) {
    embeddedComponent(component);
    return new TengriExport(component.componentId(), () -> removeEmbeddedComponent(component.componentId()));
  }

  /**
   * Exports an object that is made for each user as an embedded component (JE-D6 point 3): each start calls the factory,
   * the component is not started by itself and the shim owns the object.
   *
   * @param <T> the contract
   * @param contract the contract, which carries {@link Contract}
   * @param factory makes the object from the config of an instance
   * @param entries the config entries, or null for none
   * @return the export, whose {@code close()} withdraws it (JE-D7 point 2)
   * @throws TengriInvalidCallException when the contract has no {@link Contract}, the factory is null, or the contract id
   *         is already registered (JE-D7 point 1)
   * @throws TengriException when this object has no embedded shim
   */
  default <T> TengriExport export(Class<T> contract, Function<ComponentConfig, Object> factory,
    List<ConfigEntryDescription> entries) {
    return register(EmbeddedComponent.ofFactory(contract, factory, entries));
  }

  /**
   * Removes an embedded component (JE-D1 point 2). The running instances of the component are stopped first, and then the
   * embedded shim no longer has the component. A component id that is not registered is ignored.
   *
   * @param componentId the id of the component
   * @throws TengriInvalidCallException when the component id is null
   * @throws TengriException when this object has no embedded shim, or an instance cannot be stopped
   */
  void removeEmbeddedComponent(String componentId);

  /**
   * Gets the finder of a contract (JH-D6, JH-D14, JH-D20).
   *
   * @param <T> the contract
   * @param componentContract the contract, which carries {@link Contract}
   * @return the finder
   * @throws TengriInvalidCallException when the argument is null, not a contract or has no {@link Contract}
   */
  <T> ComponentFinder<T> finder(Class<T> componentContract);

  /**
   * Makes the handle of a new component instance (JH-D51 point 1). A shim calls it once for an instance whose object
   * implements {@link TengriHandleAware}, gives the object {@link TengriHandleControl#handle()}, and closes the control
   * after the {@code close()} of the object has returned. The finder of the handle records what it starts (EO-D41 point 1).
   *
   * @return the control of a new handle
   */
  TengriHandleControl newHandle();

  /**
   * Gives a shim the listener of the host (JH-D59 point 2): the one that {@link Builder#listener} set, or the logging
   * one when none was set (JH-D54 point 2). A shim reports an unreadable source with
   * {@code tengri.listener().unreadable(source, error)}. An error that the listener throws is logged and does not reach
   * the caller.
   *
   * @return the listener
   */
  TengriListener listener();

  /**
   * Closes the host (JH-D34 point 1): stops every running instance of every shim (EO-D35 point 3), and then closes each shim that is {@link AutoCloseable}. An instance that fails to stop does not
   * prevent the others from stopping: the failures are collected and raised at the end as one {@link TengriException}
   * (the first failure is its cause, the others are suppressed). A second call does nothing.
   *
   * @throws TengriException when an instance did not stop or a shim did not close
   */
  @Override
  void close();

  /**
   * Gives the instance of an instance that the host knows (JH-D31 point 2): the object that a finder or a shim
   * handed out, or the real object behind it. It decides whether a component that crosses a proxy is an instance that the
   * host knows (EO-D34 point 3, EO-D36 point 1), and it gives a caller the instance to stop.
   *
   * @param component an instance, or null
   * @return its instance, with the instance id of this object (JH-D19 point 3), or empty when the host does not know it
   */
  Optional<InstanceRef> instanceOf(Object component);

  /**
   * Like {@link #instanceOf(Object)}, with the instance that the host hands out for the instance, which is the
   * proxy of the instance (EO-D34 point 2). It is public (JH-D34 point 2), because the shims in other
   * modules use it to hand over the proxy of a known instance (EO-D34 point 3, JH-D49 point 1). A call on the
   * instance of an instance that has stopped raises an {@link IllegalStateException} (JH-D34 point 3).
   *
   * @param component an instance, or null
   * @return the instance and its instance, or empty when the host does not know the object
   */
  Optional<InstanceEntry<Object>> knownInstance(Object component);

  /**
   * Gives a running instance by its instance id, the id of the host (JH-D19 point 3): the instance and its proxy
   * (EO-D34 point 1). A shim uses it to hand a component the proxy of an instance that a config entry of kind
   * {@code instance} names (ES-D36 point 2); the host has already checked that the entry names a running instance
   * (JH-D18).
   *
   * @param instanceId the instance id, as {@code InstanceRef.instanceId()} of a finder result gives it, or null
   * @return the instance and its proxy, or empty when no running instance has that id
   */
  Optional<InstanceEntry<Object>> instanceById(String instanceId);

  /**
   * The builder of a {@link Tengri} object.
   */
  interface Builder {

    /**
     * Sets whether the host fills the config entries that a caller left without a value from the {@code ConfigSource}
     * instances (JH-D21 point 2, EO-D19 point 5). It is true by default. With false, the host never queries a store,
     * even when an instance exists.
     *
     * @param enabled true to look the entries up
     * @return this builder
     */
    Builder configurationLookup(boolean enabled);

    /**
     * Registers an embedded component (JE-D1 point 2). Repeatable. {@code build()} hands the components to the embedded shim
     * before it configures the shim. A component id used twice is an error that {@code build()} raises (JE-D1 point 3).
     *
     * @param component the component
     * @return this builder
     * @throws TengriInvalidCallException when the component is null
     */
    Builder embeddedComponent(EmbeddedComponent component);

    /**
     * Exports an object as an embedded component (JE-D6 points 1 and 2), as {@link Tengri#export(Class, Object)} does.
     *
     * @param <T> the contract
     * @param contract the contract, which carries {@link Contract}
     * @param object the object
     * @return the export, whose {@code close()} withdraws it (JE-D7 point 2)
     * @throws TengriInvalidCallException when the contract has no {@link Contract}, or the object is null
     */
    default <T> TengriExport export(Class<T> contract, T object) {
      return export(contract, object, null, null);
    }

    /**
     * Exports an object with a name and capability values (JE-D6 point 2).
     *
     * @param <T> the contract
     * @param contract the contract, which carries {@link Contract}
     * @param object the object
     * @param name the component id, or null for the contract id
     * @param capabilities the capability values that tell apart two exports of one contract, or null for none
     * @return the export, whose {@code close()} withdraws it (JE-D7 point 2)
     * @throws TengriInvalidCallException when the contract has no {@link Contract}, or the object is null
     */
    default <T> TengriExport export(Class<T> contract, T object, String name,
      Map<String, CapabilityValue> capabilities) {
      return exportComponent(EmbeddedComponent.ofObject(contract, object, name, capabilities));
    }

    /**
     * Exports an object that is made for each user (JE-D6 point 3), as {@link Tengri#export(Class, Function, List)} does.
     *
     * @param <T> the contract
     * @param contract the contract, which carries {@link Contract}
     * @param factory makes the object from the config of an instance
     * @param entries the config entries, or null for none
     * @return the export, whose {@code close()} withdraws it (JE-D7 point 2)
     * @throws TengriInvalidCallException when the contract has no {@link Contract}, or the factory is null
     */
    default <T> TengriExport export(Class<T> contract, Function<ComponentConfig, Object> factory,
      List<ConfigEntryDescription> entries) {
      return exportComponent(EmbeddedComponent.ofFactory(contract, factory, entries));
    }

    /**
     * Registers an embedded component and returns the export that withdraws it (JE-D7 point 2). Before {@code build()}
     * the withdrawal takes the component out of the list; after it, it is {@link Tengri#removeEmbeddedComponent(String)}
     * on each Tengri object that this builder made.
     *
     * @param component the component
     * @return the export, whose {@code close()} withdraws the component
     * @throws TengriInvalidCallException when the component is null
     */
    TengriExport exportComponent(EmbeddedComponent component);

    /**
     * Sets the config of the Tengri JAR shim, whose {@code folder} entry names the folder of the component JARs (JH-D19
     * point 1).
     *
     * @param config the config
     * @return this builder
     * @throws TengriInvalidCallException when the config is null
     */
    Builder jarShimConfig(ShimConfig config);

    /**
     * Sets the one limit of the two waits (JH-D57): the wait of {@code IF_NONE} for the start of another caller (EO-D40
     * point 3), and the wait of a call on a swapping proxy (JH-D41 point 5), which the host passes to the handle of each
     * proxy that a shim makes. It is 5 seconds ({@link TengriProxy#DEFAULT_WAIT_LIMIT}) when not called.
     *
     * @param limit the limit
     * @return this builder
     * @throws TengriInvalidCallException when the limit is null or negative
     */
    Builder waitLimit(java.time.Duration limit);

    /**
     * Sets the listener of what the host passes over (JH-D54 point 1, JH-D59 point 1). With none, the host logs
     * {@code startFailed} at error level and {@code unreadable} as a warning (JH-D54 point 2).
     *
     * @param listener the listener
     * @return this builder
     * @throws TengriInvalidCallException when the listener is null
     */
    Builder listener(TengriListener listener);

    /**
     * Makes the shims, checks their configs (JH-D18) and calls {@code configShim} on each.
     *
     * @return a new object that shares no state with any other
     * @throws TengriException when the Tengri JAR shim is not on the class path, or a shim config is not valid (the
     *         cause is then a {@link com.diamondq.tengri.shim.ConfigInvalidException} that names the entry)
     */
    Tengri build();
  }
}
