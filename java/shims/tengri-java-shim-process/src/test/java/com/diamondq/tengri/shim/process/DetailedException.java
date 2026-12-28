package com.diamondq.tengri.shim.process;

/**
 * A checked error with declared fields, as the schema generator makes it (ES-D4): the shim gives each field null or
 * zero (JX-D7).
 */
public final class DetailedException extends Exception {

  private static final long serialVersionUID = 1L;

  private final String mDetail;

  private final long mCode;

  /**
   * Makes the error.
   *
   * @param detail a field
   * @param code a primitive field
   */
  public DetailedException(String detail, long code) {
    super("The detail is wrong");
    mDetail = detail;
    mCode = code;
  }

  /**
   * @return the detail
   */
  public String detail() {
    return mDetail;
  }

  /**
   * @return the code
   */
  public long code() {
    return mCode;
  }
}
