package com.diamondq.tengri.shim.http;

/**
 * An unchecked error without the constructor with a message and a cause, which the shim cannot make (JP-D16).
 */
public final class OldStyleException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Makes the error.
   *
   * @param id the field
   */
  public OldStyleException(String id) {
    super("old " + id);
  }
}
