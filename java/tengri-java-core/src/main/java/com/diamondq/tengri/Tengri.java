package com.diamondq.tengri;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The object that a Java host builds with {@link #builder()} and passes around (JH-D6). It holds no global state: two
 * objects share nothing. It uses no {@code ServiceLoader} and does not scan the class path, and it names no module
 * system (JH-D4, JH-D5).
 */
public final class Tengri {

  private final List<TengriPluginSource> sources;

  private Tengri(List<TengriPluginSource> sources) {
    this.sources = List.copyOf(sources);
  }

  /**
   * @return a new builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Gets the provider of a plugin interface (JH-D6, JH-D14).
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface
   * @return the provider
   * @throws TengriInvalidCallException when the argument is null or not an interface
   */
  public <T> TengriProvider<T> provider(Class<T> pluginInterface) {
    if (pluginInterface == null) {
      throw new TengriInvalidCallException("The plugin interface is null");
    }
    if (!pluginInterface.isInterface()) {
      throw new TengriInvalidCallException(pluginInterface.getName() + " is not an interface");
    }
    return new SourceProvider<>(pluginInterface, sources);
  }

  /**
   * Checks that a method name belongs to a plugin interface.
   *
   * @param pluginInterface the plugin interface
   * @param methodName the method name
   * @throws TengriInvalidCallException when an argument is null
   * @throws TengriUnknownMethodException when the interface has no public method of that name
   */
  public static void requireMethod(Class<?> pluginInterface, String methodName) {
    if (pluginInterface == null || methodName == null) {
      throw new TengriInvalidCallException("The plugin interface and the method name are required");
    }
    for (Method method : pluginInterface.getMethods()) {
      if (method.getName().equals(methodName)) {
        return;
      }
    }
    throw new TengriUnknownMethodException(pluginInterface.getName(), methodName);
  }

  /**
   * The builder of a {@link Tengri} object.
   */
  public static final class Builder {

    private final List<TengriPluginSource> sources = new ArrayList<>();

    private Builder() {
    }

    /**
     * Adds a source of plugins, which is what a shim supplies.
     *
     * @param source the source
     * @return this builder
     * @throws TengriInvalidCallException when the source is null
     */
    public Builder source(TengriPluginSource source) {
      if (source == null) {
        throw new TengriInvalidCallException("The plugin source is null");
      }
      sources.add(source);
      return this;
    }

    /**
     * @return a new object that shares no state with any other
     */
    public Tengri build() {
      return new Tengri(sources);
    }
  }

  private static final class SourceProvider<T> implements TengriProvider<T> {

    private final Class<T> pluginInterface;

    private final List<TengriPluginSource> sources;

    SourceProvider(Class<T> pluginInterface, List<TengriPluginSource> sources) {
      this.pluginInterface = pluginInterface;
      this.sources = sources;
    }

    @Override
    public List<T> find(String criteria) {
      if (criteria == null || criteria.isBlank()) {
        throw new TengriInvalidCallException("The criteria is null or blank");
      }
      List<T> result = new ArrayList<>();
      for (TengriPluginSource source : sources) {
        List<T> found = source.find(pluginInterface, criteria);
        if (found != null) {
          result.addAll(found);
        }
      }
      return result;
    }
  }
}
