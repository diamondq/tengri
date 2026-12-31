package com.diamondq.tengri;

/**
 * Hears what the host and its shims pass over (JH-D54, JH-D59). A host sets it with {@link Tengri.Builder#listener}; a
 * shim reaches the one of the host with {@link Tengri#listener()}. Both methods do nothing by default, so a listener
 * overrides what it cares about. An error that a method throws is logged and does not change the call that reported
 * it (JH-D59 point 3).
 */
public interface TengriListener {

  /**
   * Called for each failure that {@code acquire} passed over before a later candidate started (EO-D39 point 3).
   *
   * @param componentId the id of the component that did not start
   * @param error the failure
   */
  default void startFailed(String componentId, Throwable error) {
  }

  /**
   * Called for a source that a shim cannot read now and will read again (JT-D10 point 3), such as a JAR that is not
   * complete yet.
   *
   * @param source the source, for example the path of a file
   * @param error the failure
   */
  default void unreadable(String source, Throwable error) {
  }
}
