package com.diamondq.tengri;

/**
 * The contract of a shim that needs other components (JH-D24). A shim that implements it is given the Tengri object, so
 * that it gets the finder of a contract with {@link Tengri#finder(Class)} and starts the component in the
 * normal way.
 *
 * <p>
 * The Tengri object calls {@link #attach(Tengri)} once on each shim that implements it, in {@code build()}, after it has
 * made the shims and before it checks their configs and calls {@code configShim}. The shims are not configured yet, so
 * the shim must not call the object from {@code attach}; it only keeps it.
 */
public interface TengriAware {

  /**
   * Gives the shim the Tengri object that holds it.
   *
   * @param tengri the Tengri object
   */
  void attach(Tengri tengri);
}
