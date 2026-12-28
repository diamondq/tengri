package com.diamondq.tengri;

import java.util.List;

/**
 * The provider of one plugin interface (EO-D9, JH-D14). It is a host API and not a schema interface: this Java
 * interface is the reference that the providers of other languages follow (EO-D16).
 *
 * @param <T> the plugin interface
 */
public interface TengriProvider<T> {

  /**
   * Finds the available instances of the interface that match the criteria (ES-D12 names this method find; it was
   * select in EO-D9). The list is a snapshot of what is available when the method is called: the provider does not
   * report instances that come and go, and a host calls find again to see changes.
   *
   * @param criteria the capability filter (ES-D11), such as {@code (&(gpu=true)(version>=2))}
   * @return a new list of the matching instances, empty when none match
   * @throws TengriInvalidCallException when the criteria is null or blank
   */
  List<T> find(String criteria);
}
