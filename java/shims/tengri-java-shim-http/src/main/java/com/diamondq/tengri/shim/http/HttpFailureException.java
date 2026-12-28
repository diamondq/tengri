package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.TengriException;

/**
 * The error HttpFailure (JP-D3 point 3, JP-D10): the server answered with a status that the binding does not map, or the
 * answer does not fit the result type, or the declared error of the binding cannot be made. It is an error of the shim,
 * not of the interface, and it is unchecked.
 */
public class HttpFailureException extends TengriException {

  private static final long serialVersionUID = 1L;

  private final int status;

  private final String body;

  /**
   * @param message the reason
   * @param status the HTTP status of the response
   * @param body the body of the response as text
   */
  public HttpFailureException(String message, int status, String body) {
    super(message);
    this.status = status;
    this.body = body;
  }

  /**
   * @return the HTTP status of the response
   */
  public int status() {
    return status;
  }

  /**
   * @return the body of the response as text
   */
  public String body() {
    return body;
  }
}
