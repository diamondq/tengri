package com.diamondq.tengri;

import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginInstanceNotFoundException;
import com.diamondq.tengri.shim.PluginShim;

/**
 * The Java-only interface of a plugin shim (JH-D17).
 *
 * <p>
 * {@link PluginShim} is generated from YAML and is the same for every language, so an instance in it is only an id. A
 * shim that serves a Java host also implements this interface, which adds {@link #resolve(PluginInstance)}: the way
 * from an instance to the Java object of the plugin that the instance runs. Every shim that serves a Java host must
 * implement it.
 */
public interface JavaPluginShim
  extends PluginShim {

  /**
   * Gives the Java object of the plugin that an instance runs. The object implements the plugin interface named by the
   * interface id of the plugin of the instance. Two instances of one plugin give two different objects.
   *
   * @param instance the instance, as returned by {@link #start} or {@link #running}
   * @return the plugin object of the instance, never null
   * @throws PluginInstanceNotFoundException when the instance is gone: it was stopped, or the shim never made it
   */
  Object resolve(PluginInstance instance) throws PluginInstanceNotFoundException;
}
