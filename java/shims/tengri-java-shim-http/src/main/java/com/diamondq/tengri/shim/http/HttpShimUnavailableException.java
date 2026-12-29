package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriException;

/**
 * The error HttpShimUnavailable (JP-D3 point 3, JP-D10 point 2): the server of a component cannot be reached, or the
 * request timed out. It is an error of the shim, not of the contract, and it is unchecked.
 */
public class HttpShimUnavailableException extends TengriException {

  private static final long serialVersionUID = 1L;

  /**
   * @param message the reason
   */
  public HttpShimUnavailableException(String message) {
    super(message);
  }

  /**
   * @param message the reason
   * @param cause the failure of the connection
   */
  public HttpShimUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
