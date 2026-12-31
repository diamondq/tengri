package com.diamondq.tengri.integration;

import com.diamondq.tengri.Contract;

/**
 * A hand-written contract for the conformance tests (JH-D67): one method that may block.
 */
@Contract("com.diamondq.tengri.test.Worker")
public interface Worker {

  /**
   * @param block whether the call waits inside the component until {@link ConformantWorker#release} is counted down
   * @return {@code worked}
   */
  String work(boolean block);
}
