package com.diamondq.tengri.shim.http;

/**
 * A checked error with fields, as the schema generator makes it (ES-D4): the message is fixed.
 */
public final class NotFoundException extends Exception {

  private static final long serialVersionUID = 1L;

  private final String id;

  private final long code;

  private final boolean retry;

  /**
   * Makes the error with the declared message.
   *
   * @param id the field of the same name
   * @param code the field of the same name
   * @param retry the field of the same name
   */
  public NotFoundException(String id, long code, boolean retry) {
    super("Not found");
    this.id = id;
    this.code = code;
    this.retry = retry;
  }

  /**
   * @return the field id
   */
  public String id() {
    return id;
  }

  /**
   * @return the field code
   */
  public long code() {
    return code;
  }

  /**
   * @return the field retry
   */
  public boolean retry() {
    return retry;
  }
}
