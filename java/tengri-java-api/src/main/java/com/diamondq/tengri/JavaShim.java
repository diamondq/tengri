package com.diamondq.tengri;

import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.Shim;

/**
 * The Java-only interface of a shim (JH-D17).
 *
 * <p>
 * {@link Shim} is generated from YAML and is the same for every language, so an instance in it is only an id. A
 * shim that serves a Java host also implements this interface, which adds {@link #resolve(InstanceRef)}: the way
 * from an instance to the Java object of the component that the instance runs. Every shim that serves a Java host must
 * implement it.
 */
public interface JavaShim
  extends Shim {

  /**
   * Gives the Java object of the component that an instance runs. The object implements the contract named by the
   * contract id of the component of the instance. Two instances of one component give two different objects.
   *
   * @param instance the instance, as returned by {@link #start} or {@link #running}
   * @return the instance object of the instance, never null
   * @throws InstanceNotFoundException when the instance is gone: it was stopped, or the shim never made it
   */
  Object resolve(InstanceRef instance) throws InstanceNotFoundException;
}
