package com.diamondq.tengri;

import java.util.List;

/**
 * What a shim gives the Tengri object: the instances of a plugin interface that it can supply (JH-D5: how plugins are
 * found, packaged and placed is decided by the shim, EO-D3, JH-D4). The core API holds no implementation of it.
 */
public interface TengriPluginSource {

  /**
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface
   * @param criteria the capability filter (ES-D11), which is not null or blank
   * @return the instances of the interface that are available now and match, never null
   */
  <T> List<T> find(Class<T> pluginInterface, String criteria);
}
