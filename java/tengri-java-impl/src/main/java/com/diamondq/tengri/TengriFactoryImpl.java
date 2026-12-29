package com.diamondq.tengri;

/**
 * The factory of the implementation (JH-D37 point 3), which {@code META-INF/services} registers so that
 * {@link Tengri#builder()} finds it. It holds no state: each builder, and each {@code build()} of it, is new.
 */
public final class TengriFactoryImpl
  implements TengriFactory {

  /** Needed by the {@code ServiceLoader}. */
  public TengriFactoryImpl() {
  }

  @Override
  public Tengri.Builder newBuilder() {
    return TengriImpl.builder();
  }
}
