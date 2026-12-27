package com.diamondq.tengri;

/**
 * Raised when a capability filter string is malformed (ES-D11). It tells the position of the fault.
 */
public class CapabilityFilterException extends TengriInvalidCallException {

  private static final long serialVersionUID = 1L;

  private final String mFilter;

  private final int mPosition;

  /**
   * @param filter the filter string
   * @param position the zero-based index of the fault in the filter string (the length of the string when it ends too
   *        early)
   * @param reason what is wrong
   */
  public CapabilityFilterException(String filter, int position, String reason) {
    super("Malformed capability filter at position " + position + ": " + reason + " in \"" + filter + "\"");
    mFilter = filter;
    mPosition = position;
  }

  /**
   * @return the filter string that is malformed
   */
  public String getFilter() {
    return mFilter;
  }

  /**
   * @return the zero-based index of the fault in the filter string
   */
  public int getPosition() {
    return mPosition;
  }
}
