package com.diamondq.tengri;

/**
 * Raised at once when a call to tengri is invalid, such as a missing argument (JH-D7). It is unchecked.
 */
public class TengriInvalidCallException extends TengriException {

  private static final long serialVersionUID = 1L;

  /**
   * @param message the message
   */
  public TengriInvalidCallException(String message) {
    super(message);
  }
}
