package com.diamondq.tengri;

import com.diamondq.tengri.shim.PluginInstance;

/**
 * A running instance and the plugin object that it runs (EO-D18 point 1, JH-D20 point 2).
 *
 * @param <T> the plugin interface
 * @param instance the instance, with the instance id that the host made (JH-D19 point 3)
 * @param plugin the plugin object that {@code resolve} of the shim gave (JH-D17)
 */
public record TengriInstance<T>(PluginInstance instance, T plugin) {
}
