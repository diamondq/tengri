package com.diamondq.tengri;

/**
 * The handle of one component instance (JH-D51 point 1, EO-D41). A component that needs another component asks the
 * finder of this handle, and not the Tengri object, so that the host knows what the component started and checks that
 * it stops only that (EO-D41 point 1).
 *
 * <p>
 * The handle has no {@code close}, no embedded registration, and no {@code instanceOf} or {@code knownInstance}. A
 * component gets its handle through {@link TengriHandleAware}. One instance has one handle for its life (JH-D51 point
 * 3). The handle works until the {@code close()} of the object of the instance has returned, and every call after that
 * raises an {@link IllegalStateException} (JH-D51 point 4, EO-D34 point 4).
 */
public interface TengriHandle {

  /**
   * Gets the finder of a contract for this handle. {@code stop} and {@code reconfigure} of that finder work only on an
   * instance that this handle started, or one that was handed over (EO-D41 point 1); on any other instance they raise
   * {@link TengriInvalidCallException}. An instance that the host started is stopped by the host only.
   *
   * @param <T> the contract
   * @param componentContract the contract, which carries {@link Contract}
   * @return the finder
   * @throws TengriInvalidCallException when the argument is null, not a contract or has no {@link Contract}
   * @throws IllegalStateException when the {@code close()} of the object of this handle has returned
   */
  <T> ComponentFinder<T> finder(Class<T> componentContract);

  /**
   * Hands an instance over, before the creator returns it from a method whose documentation says that ownership passes to
   * the caller (EO-D41 point 2). From then on any holder of its proxy may stop and reconfigure it. Handing over an
   * instance twice does nothing.
   *
   * @param instance the instance, or its proxy, that this handle started
   * @throws TengriInvalidCallException when the argument is null, the host does not know it, or this handle did not
   *         start it
   * @throws IllegalStateException when the {@code close()} of the object of this handle has returned
   */
  void handOver(Object instance);

  /**
   * Gets the proxy of the instance that an {@code instance} entry of the current config of this instance names (JH-D68
   * point 2), whether the caller gave the value or the host filled it (EO-D42). The value in {@link
   * com.diamondq.tengri.shim.ComponentConfig} stays the instance id as text. A component reads its dependency in
   * {@link TengriHandleAware#attach} or later, never in its constructor (JH-D68 point 3). The handle takes the proxy of
   * each {@code instance} entry that has a value when the shim binds the config to it (JH-D70 point 1), and gives that
   * proxy until the next bind. After a {@code reconfigure} it gives the proxy of the new value. When the provider has
   * stopped since then, this still gives the proxy, and the next call through the proxy raises the error of an instance
   * that is gone (ES-D36 point 4, EO-D34 point 4).
   *
   * @param <T> the contract
   * @param entry the name of the config entry
   * @param contract the contract of the entry
   * @return the proxy, or null when the entry has no value in the current config (JH-D70 point 2)
   * @throws TengriInvalidCallException when an argument is null, {@code entry} is not an {@code instance} entry of this
   *         component, or {@code contract} is not its contract
   * @throws IllegalStateException when the {@code close()} of the object of this handle has returned, or the instance that
   *         the entry named was already gone when the config was bound
   */
  <T> T dependency(String entry, Class<T> contract);
}
