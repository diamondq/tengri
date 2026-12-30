package com.diamondq.tengri;

/**
 * How the {@link Tengri} object hands the registered embedded components to the embedded shim (JE-D2 point 1). The
 * embedded shim implements it next to {@link JavaShim} (JH-D17). It is defined in the core API so that the core
 * API needs no dependency on the shim (JH-D37).
 *
 * <p>
 * The Tengri object checks that a component id is not registered twice (JE-D1 point 3) before it calls the registry, and
 * stops the running instances of a component before it calls {@link #remove(String)} (JE-D1 point 2).
 */
public interface EmbeddedComponentRegistry {

  /**
   * Registers a component. The shim reports it through {@code discover} from now on, with a new seed (JE-D2 point 3).
   *
   * @param component the component
   * @throws TengriException when the component id is already registered
   */
  void register(EmbeddedComponent component);

  /**
   * Removes a component. The shim reports it as removed through {@code discover} from now on, with a new seed (JE-D2
   * point 3). A component id that is not registered is ignored.
   *
   * @param componentId the id of the component
   */
  void remove(String componentId);
}
