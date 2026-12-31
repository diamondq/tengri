package com.diamondq.tengri;

/**
 * Implemented by an instance next to its contract, as {@link TengriReconfigurable}, when it needs to find other
 * components (JH-D51 point 2, EO-D41).
 *
 * <p>
 * The jar and embedded shims call {@link #attach(TengriHandle)} on the real object, after the object is made and before
 * {@code start} returns. A constructor still takes the config only. {@code restart} makes a new object and calls
 * {@code attach} again with the same handle (JH-D51 point 3); a reconfigure in place calls nothing.
 */
public interface TengriHandleAware {

  /**
   * Gives the object the handle of its instance. The object may keep it and use it until its own {@code close()} has
   * returned.
   *
   * @param handle the handle
   */
  void attach(TengriHandle handle);
}
