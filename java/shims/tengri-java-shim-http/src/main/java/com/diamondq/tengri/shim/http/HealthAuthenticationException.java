package com.diamondq.tengri.shim.http;

import java.io.IOException;

/**
 * The health request got a 401 or 403 that is not an {@code ok} status (JP-D12). The shim turns it into
 * {@code AuthenticationFailed} with the component id.
 */
final class HealthAuthenticationException extends IOException {

  private static final long serialVersionUID = 1L;

  /**
   * @param status the HTTP status, 401 or 403
   */
  HealthAuthenticationException(int status) {
    super("the health request got the status " + status);
  }
}
