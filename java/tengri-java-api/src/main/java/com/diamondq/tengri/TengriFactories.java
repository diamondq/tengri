package com.diamondq.tengri;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/**
 * Finds the one {@link TengriFactory} of a class loader (JH-D37 points 3 and 4). There is no silent choice: no factory
 * and more than one are each a {@link TengriException}.
 */
final class TengriFactories {

  /** The artifact that holds the factory, named in the error of a class path without one. */
  static final String IMPL_MODULE = "tengri-java-impl";

  private TengriFactories() {
  }

  /**
   * Looks in the context class loader and, when that finds none, in the class loader of the API (JH-D39).
   *
   * @param context the thread context class loader, or null
   * @return the factory
   * @throws TengriException when no factory is found, or more than one, or a factory cannot be made
   */
  static TengriFactory find(ClassLoader context) {
    return find(context, TengriFactory.class.getClassLoader());
  }

  /**
   * @param first the class loader to search first, or null to skip it
   * @param second the class loader to search when the first finds none
   * @return the factory
   * @throws TengriException when no factory is found, or more than one, or a factory cannot be made
   */
  static TengriFactory find(ClassLoader first, ClassLoader second) {
    List<TengriFactory> found = load(first);
    if (found.isEmpty() && second != first) {
      found = load(second);
    }
    if (found.isEmpty()) {
      throw new TengriException("No TengriFactory is on the class path: add the module " + IMPL_MODULE
        + ", which holds the implementation of Tengri");
    }
    if (found.size() > 1) {
      List<String> names = new ArrayList<>();
      for (TengriFactory factory : found) {
        names.add(factory.getClass().getName());
      }
      throw new TengriException("More than one TengriFactory is on the class path: " + String.join(", ", names)
        + ". Keep one implementation of Tengri");
    }
    return found.get(0);
  }

  private static List<TengriFactory> load(ClassLoader loader) {
    List<TengriFactory> found = new ArrayList<>();
    if (loader == null) {
      return found;
    }
    try {
      for (TengriFactory factory : ServiceLoader.load(TengriFactory.class, loader)) {
        found.add(factory);
      }
    }
    catch (ServiceConfigurationError e) {
      throw new TengriException("A TengriFactory on the class path cannot be made: " + e.getMessage(), e);
    }
    return found;
  }
}
