package com.diamondq.tengri;

/**
 * Makes the builders of {@link Tengri} objects (JH-D37 point 3). The implementation of the API has one, and registers
 * it in {@code META-INF/services/com.diamondq.tengri.TengriFactory}; {@link Tengri#builder()} loads it with a
 * {@code ServiceLoader}. A factory has a public constructor with no parameter and holds no state, so each
 * {@code build()} of its builders makes an object that shares nothing with another (JH-D6).
 */
public interface TengriFactory {

  /**
   * @return a new builder, which shares nothing with another
   */
  Tengri.Builder newBuilder();
}
