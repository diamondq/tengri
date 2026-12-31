package com.diamondq.tengri;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What {@link Tengri#export(Class, Object)} returns (JE-D7 point 2): the id of the exported component and a way to
 * withdraw it. {@link #close()} is {@link Tengri#removeEmbeddedComponent(String)}: it stops the running instances first,
 * so a consumer that holds a proxy gets the error of an instance that is gone (EO-D34 point 4). It does not close the
 * object of the first form, which the host owns. A second call does nothing. A consumer cannot stop an export (EO-D41):
 * only the host holds this object.
 */
public final class TengriExport
  implements AutoCloseable {

  private final String componentId;

  private final Runnable withdraw;

  private final AtomicBoolean closed = new AtomicBoolean();

  /**
   * @param componentId the id of the exported component
   * @param withdraw removes the component, called at most once
   */
  public TengriExport(String componentId, Runnable withdraw) {
    this.componentId = componentId;
    this.withdraw = withdraw;
  }

  /**
   * @return the id of the exported component
   */
  public String componentId() {
    return componentId;
  }

  /**
   * Withdraws the export (JE-D7 point 2). A second call does nothing.
   *
   * @throws TengriException when an instance cannot be stopped
   */
  @Override
  public void close() {
    if (closed.compareAndSet(false, true)) {
      withdraw.run();
    }
  }
}
