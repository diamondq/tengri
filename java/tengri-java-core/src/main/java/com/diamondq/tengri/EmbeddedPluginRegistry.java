package com.diamondq.tengri;

/**
 * How the {@link Tengri} object hands the registered embedded plugins to the embedded shim (JE-D2 point 1). The
 * embedded shim implements it next to {@link JavaPluginShim} (JH-D17). It is defined in the core API so that the core
 * API needs no dependency on the shim (JH-D2).
 *
 * <p>
 * The Tengri object checks that a plugin id is not registered twice (JE-D1 point 3) before it calls the registry, and
 * stops the running instances of a plugin before it calls {@link #remove(String)} (JE-D1 point 2).
 */
public interface EmbeddedPluginRegistry {

  /**
   * Registers a plugin. The shim reports it through {@code discover} from now on, with a new seed (JE-D2 point 3).
   *
   * @param plugin the plugin
   * @throws TengriException when the plugin id is already registered
   */
  void register(EmbeddedPlugin plugin);

  /**
   * Removes a plugin. The shim reports it as removed through {@code discover} from now on, with a new seed (JE-D2
   * point 3). A plugin id that is not registered is ignored.
   *
   * @param pluginId the id of the plugin
   */
  void remove(String pluginId);
}
