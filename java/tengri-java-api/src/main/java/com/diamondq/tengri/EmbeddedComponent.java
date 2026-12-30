package com.diamondq.tengri;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ComponentConfig;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A component that the host registers in code and that runs in the host process (JE-D1 point 1). The host names each
 * embedded component; nothing is scanned (JH-D5). The record is in the core API so that the core API needs no dependency
 * on the embedded shim (JH-D37): the shim receives it through {@link EmbeddedComponentRegistry}.
 *
 * @param componentId the id of the component, unique among the embedded components of one {@link Tengri} object
 * @param contractId the YAML contract id that the component implements (ES-D6); see
 *        {@link #of(String, Class, Map, List, boolean, boolean, Function)} to take it from the interface class
 * @param capabilities the capability values of the component (EO-D17), never null
 * @param entries the config entries that the component needs (EO-D15 point 4), never null
 * @param autoStart whether the embedded shim starts an instance by itself, with an empty config
 * @param ownsObject whether the shim owns the instance, so that it closes an {@link AutoCloseable} object when the
 *        instance stops
 * @param factory makes the instance from the config of an instance; the object implements the contract
 * @param componentContract the contract class, which the shim uses to check the rules of the capabilities
 *        (ES-D25 point 3), or null when it is not known
 */
public record EmbeddedComponent(String componentId, String contractId, Map<String, CapabilityValue> capabilities,
  List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<ComponentConfig, Object> factory,
  Class<?> componentContract) {

  /**
   * Makes an embedded component whose interface class is not known, so that the shim cannot check the rules of the
   * capabilities (ES-D25 point 3).
   *
   * @param componentId the id of the component
   * @param contractId the contract id
   * @param capabilities the capability values
   * @param entries the config entries
   * @param autoStart whether the shim starts an instance by itself
   * @param ownsObject whether the shim closes an {@link AutoCloseable} object
   * @param factory makes the instance
   */
  public EmbeddedComponent(String componentId, String contractId, Map<String, CapabilityValue> capabilities,
    List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<ComponentConfig, Object> factory) {
    this(componentId, contractId, capabilities, entries, autoStart, ownsObject, factory, null);
  }

  /**
   * Checks the parts and copies the collections, so that the record cannot be changed after it is made.
   *
   * @throws TengriInvalidCallException when the component id, the contract id or the factory is null or empty
   */
  public EmbeddedComponent {
    if (componentId == null || componentId.isEmpty()) {
      throw new TengriInvalidCallException("The component id of an embedded component is required");
    }
    if (contractId == null || contractId.isEmpty()) {
      throw new TengriInvalidCallException("The contract id of the embedded component " + componentId + " is required");
    }
    if (factory == null) {
      throw new TengriInvalidCallException("The factory of the embedded component " + componentId + " is required");
    }
    capabilities = capabilities == null ? Map.of() : Map.copyOf(capabilities);
    entries = entries == null ? List.of() : List.copyOf(entries);
  }

  /**
   * Makes an embedded component whose contract id is the one of the {@link Contract} annotation of the component
   * contract (JE-D1 point 1).
   *
   * @param componentId the id of the component
   * @param componentContract the contract, which carries {@link Contract}
   * @param capabilities the capability values, or null for none
   * @param entries the config entries, or null for none
   * @param autoStart whether the shim starts an instance by itself
   * @param ownsObject whether the shim closes an {@link AutoCloseable} object when its instance stops
   * @param factory makes the instance from the config
   * @return the instance
   * @throws TengriInvalidCallException when the contract is null or has no {@link Contract}, or an argument
   *         that is required is missing
   */
  public static EmbeddedComponent of(String componentId, Class<?> componentContract, Map<String, CapabilityValue> capabilities,
    List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<ComponentConfig, Object> factory) {
    if (componentContract == null) {
      throw new TengriInvalidCallException("The contract of the embedded component " + componentId + " is null");
    }
    Contract annotation = componentContract.getAnnotation(Contract.class);
    if (annotation == null) {
      throw new TengriInvalidCallException(componentContract.getName() + " has no @Contract annotation");
    }
    return new EmbeddedComponent(componentId, annotation.value(), capabilities, entries, autoStart, ownsObject, factory,
      componentContract);
  }
}
