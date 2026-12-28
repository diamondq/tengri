package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriException;

/**
 * The error ProcessShimFailure (JX-D3 point 3): a launch failure, a timeout, a limit passed, a failure that nothing maps
 * and a missing file (EX-D7 point 4). It is an error of the shim, not of the interface, and it is unchecked. It holds
 * the exit code, if the process ended with one, and the tail of stderr.
 */
public class ProcessShimFailureException extends TengriException {

  private static final long serialVersionUID = 1L;

  private final Integer exitCode;

  private final String stderrTail;

  /**
   * @param message the reason
   * @param exitCode the exit code of the process, or null when there is none (it did not start, or it was killed)
   * @param stderrTail the tail of stderr, empty when there is none
   */
  public ProcessShimFailureException(String message, Integer exitCode, String stderrTail) {
    super(stderrTail == null || stderrTail.isEmpty() ? message : message + ": " + stderrTail);
    this.exitCode = exitCode;
    this.stderrTail = stderrTail == null ? "" : stderrTail;
  }

  /**
   * @param message the reason
   * @param cause why it failed
   */
  public ProcessShimFailureException(String message, Throwable cause) {
    super(message, cause);
    this.exitCode = null;
    this.stderrTail = "";
  }

  /**
   * @return the exit code of the process, or null when there is none
   */
  public Integer exitCode() {
    return exitCode;
  }

  /**
   * @return the tail of stderr, empty when there is none
   */
  public String stderrTail() {
    return stderrTail;
  }
}
