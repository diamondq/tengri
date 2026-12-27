package com.diamondq.tengri;

/**
 * The base of the errors that tengri itself raises (JH-D7). It is unchecked. The errors that a plugin interface declares
 * are not in this family: the schema sets whether they are checked (P-C3).
 */
public class TengriException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * @param message the message
   */
  public TengriException(String message) {
    super(message);
  }

  /**
   * @param message the message
   * @param cause the cause
   */
  public TengriException(String message, Throwable cause) {
    super(message, cause);
  }
}
