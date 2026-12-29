package com.diamondq.tengri;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.PluginConfig;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A plugin that the host registers in code and that runs in the host process (JE-D1 point 1). The host names each
 * embedded plugin; nothing is scanned (JH-D5). The record is in the core API so that the core API needs no dependency
 * on the embedded shim (JH-D2): the shim receives it through {@link EmbeddedPluginRegistry}.
 *
 * @param pluginId the id of the plugin, unique among the embedded plugins of one {@link Tengri} object
 * @param interfaceId the YAML interface id that the plugin implements (ES-D6); see
 *        {@link #of(String, Class, Map, List, boolean, boolean, Function)} to take it from the interface class
 * @param capabilities the capability values of the plugin (EO-D17), never null
 * @param entries the config entries that the plugin needs (EO-D15 point 4), never null
 * @param autoStart whether the embedded shim starts an instance by itself, with an empty config
 * @param ownsObject whether the shim owns the plugin object, so that it closes an {@link AutoCloseable} object when the
 *        instance stops
 * @param factory makes the plugin object from the config of an instance; the object implements the plugin interface
 * @param pluginInterface the plugin interface class, which the shim uses to check the rules of the capabilities
 *        (ES-D25 point 3), or null when it is not known
 */
public record EmbeddedPlugin(String pluginId, String interfaceId, Map<String, CapabilityValue> capabilities,
  List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<PluginConfig, Object> factory,
  Class<?> pluginInterface) {

  /**
   * Makes an embedded plugin whose interface class is not known, so that the shim cannot check the rules of the
   * capabilities (ES-D25 point 3).
   *
   * @param pluginId the id of the plugin
   * @param interfaceId the interface id
   * @param capabilities the capability values
   * @param entries the config entries
   * @param autoStart whether the shim starts an instance by itself
   * @param ownsObject whether the shim closes an {@link AutoCloseable} object
   * @param factory makes the plugin object
   */
  public EmbeddedPlugin(String pluginId, String interfaceId, Map<String, CapabilityValue> capabilities,
    List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<PluginConfig, Object> factory) {
    this(pluginId, interfaceId, capabilities, entries, autoStart, ownsObject, factory, null);
  }

  /**
   * Checks the parts and copies the collections, so that the record cannot be changed after it is made.
   *
   * @throws TengriInvalidCallException when the plugin id, the interface id or the factory is null or empty
   */
  public EmbeddedPlugin {
    if (pluginId == null || pluginId.isEmpty()) {
      throw new TengriInvalidCallException("The plugin id of an embedded plugin is required");
    }
    if (interfaceId == null || interfaceId.isEmpty()) {
      throw new TengriInvalidCallException("The interface id of the embedded plugin " + pluginId + " is required");
    }
    if (factory == null) {
      throw new TengriInvalidCallException("The factory of the embedded plugin " + pluginId + " is required");
    }
    capabilities = capabilities == null ? Map.of() : Map.copyOf(capabilities);
    entries = entries == null ? List.of() : List.copyOf(entries);
  }

  /**
   * Makes an embedded plugin whose interface id is the one of the {@link TengriInterface} annotation of the plugin
   * interface (JE-D1 point 1).
   *
   * @param pluginId the id of the plugin
   * @param pluginInterface the plugin interface, which carries {@link TengriInterface}
   * @param capabilities the capability values, or null for none
   * @param entries the config entries, or null for none
   * @param autoStart whether the shim starts an instance by itself
   * @param ownsObject whether the shim closes an {@link AutoCloseable} object when its instance stops
   * @param factory makes the plugin object from the config
   * @return the plugin
   * @throws TengriInvalidCallException when the interface is null or has no {@link TengriInterface}, or an argument
   *         that is required is missing
   */
  public static EmbeddedPlugin of(String pluginId, Class<?> pluginInterface, Map<String, CapabilityValue> capabilities,
    List<ConfigEntryDescription> entries, boolean autoStart, boolean ownsObject, Function<PluginConfig, Object> factory) {
    if (pluginInterface == null) {
      throw new TengriInvalidCallException("The plugin interface of the embedded plugin " + pluginId + " is null");
    }
    TengriInterface annotation = pluginInterface.getAnnotation(TengriInterface.class);
    if (annotation == null) {
      throw new TengriInvalidCallException(pluginInterface.getName() + " has no @TengriInterface annotation");
    }
    return new EmbeddedPlugin(pluginId, annotation.value(), capabilities, entries, autoStart, ownsObject, factory,
      pluginInterface);
  }
}
