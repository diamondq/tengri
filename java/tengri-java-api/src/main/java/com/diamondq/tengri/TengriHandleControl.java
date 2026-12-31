package com.diamondq.tengri;

/**
 * What a shim holds for the handle of one instance (JH-D51 points 2 to 4): the handle that it gives the object, and the
 * way to end it. It is made by {@link Tengri#newHandle()}. A component never sees it, because {@link TengriHandle} has
 * no {@code close}.
 */
public interface TengriHandleControl {

  /**
   * @return the handle of the instance, always the same one
   */
  TengriHandle handle();

  /**
   * Tells the handle the entries of the component and the config that {@link TengriHandle#dependency} reads (JH-D68
   * point 2). A shim calls it before it gives an object the handle, and again whenever the config of the instance
   * changes, or goes back to the old one when a change fails.
   *
   * @param entries the config entries of the component
   * @param config the current config of the instance
   */
  void bind(java.util.List<com.diamondq.tengri.common.ConfigEntryDescription> entries,
    com.diamondq.tengri.shim.ComponentConfig config);

  /**
   * Ends the handle. A shim calls it after the {@code close()} of the object of the instance has returned, and every
   * call on the handle after that raises an {@link IllegalStateException} (JH-D51 point 4). A second call does nothing.
   */
  void close();
}
