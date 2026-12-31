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
 * @param heldObject the object that an export holds ({@link #ofObject}), which the shim keeps behind one instance at most
 *        (JE-D9), or null when the component makes its objects with the factory
 */
public record EmbeddedComponent(String componentId, String contractId, Map<String, CapabilityValue> capabilities,
  List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<ComponentConfig, Object> factory,
  Class<?> componentContract, Object heldObject) {

  /**
   * Makes an embedded component that holds no object.
   *
   * @param componentId the id of the component
   * @param contractId the contract id
   * @param capabilities the capability values
   * @param entries the config entries
   * @param autoStart whether the shim starts an instance by itself
   * @param ownsObject whether the shim closes an {@link AutoCloseable} object
   * @param factory makes the instance
   * @param componentContract the contract class, or null
   */
  public EmbeddedComponent(String componentId, String contractId, Map<String, CapabilityValue> capabilities,
    List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<ComponentConfig, Object> factory,
    Class<?> componentContract) {
    this(componentId, contractId, capabilities, entries, autoStart, ownsObject, factory, componentContract, null);
  }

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

  /**
   * Makes the embedded component of an object that the host already has (JE-D6 points 1 and 2): {@code autoStart} is true
   * so that {@code find} sees it, {@code ownsObject} is false because the host owns the object, there are no config
   * entries, and the factory returns the object, so that every instance shares it.
   *
   * @param contract the contract, which carries {@link Contract}
   * @param object the object, which implements the contract
   * @param name the component id, or null for the contract id (JE-D6 point 2)
   * @param capabilities the capability values that tell apart two exports of one contract (EO-D17), or null for none
   * @return the component
   * @throws TengriInvalidCallException when the contract is null or has no {@link Contract}, or the object is null or
   *         does not implement the contract, or the name is empty
   */
  public static EmbeddedComponent ofObject(Class<?> contract, Object object, String name,
    Map<String, CapabilityValue> capabilities) {
    String id = exportId(contract, name);
    if (object == null) {
      throw new TengriInvalidCallException("The object to export as " + id + " is null");
    }
    if (!contract.isInstance(object)) {
      throw new TengriInvalidCallException("The object to export as " + id + " does not implement " + contract.getName());
    }
    EmbeddedComponent made = of(id, contract, capabilities, null, true, false, config -> object);
    return new EmbeddedComponent(made.componentId(), made.contractId(), made.capabilities(), made.entries(), true, false,
      made.factory(), contract, object);
  }

  /**
   * Makes the embedded component of an object that is made for each user (JE-D6 point 3): each {@code start} calls the
   * factory, {@code autoStart} is false and {@code ownsObject} is true. The component id is the contract id.
   *
   * @param contract the contract, which carries {@link Contract}
   * @param factory makes the object from the config of an instance
   * @param entries the config entries, or null for none
   * @return the component
   * @throws TengriInvalidCallException when the contract is null or has no {@link Contract}, or the factory is null
   */
  public static EmbeddedComponent ofFactory(Class<?> contract, Function<ComponentConfig, Object> factory,
    List<ConfigEntryDescription> entries) {
    return of(exportId(contract, null), contract, null, entries, false, true, factory);
  }

  private static String exportId(Class<?> contract, String name) {
    if (contract == null) {
      throw new TengriInvalidCallException("The contract to export is null");
    }
    Contract annotation = contract.getAnnotation(Contract.class);
    if (annotation == null) {
      throw new TengriInvalidCallException(contract.getName() + " has no @Contract annotation");
    }
    if (name != null && name.isEmpty()) {
      throw new TengriInvalidCallException("The name of an export of " + contract.getName() + " is empty");
    }
    return name == null ? annotation.value() : name;
  }
}
