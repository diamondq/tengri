package com.diamondq.tengri;

import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * The object that a Java host builds with {@link #builder()} and passes around (JH-D6). It holds no global state: two
 * objects share nothing.
 *
 * <p>
 * This is an interface of the API (JH-D37 point 3). The implementation is in the module tengri-java-impl, which
 * registers a {@link TengriFactory} in {@code META-INF/services}; {@link #builder()} finds it with a
 * {@code ServiceLoader}, so a host compiles against the API and runs with the implementation on its class path.
 */
public interface Tengri
  extends AutoCloseable {

  /**
   * Makes a new builder with the {@link TengriFactory} on the class path (JH-D37 points 3 and 4). Each {@code build()}
   * of the builder makes a new object that shares nothing with another.
   *
   * @return a new builder
   * @throws TengriException when no factory is on the class path (the message names the module tengri-java-impl), or
   *         when more than one is (the message names them)
   */
  static Builder builder() {
    return TengriFactories.find(Thread.currentThread().getContextClassLoader()).newBuilder();
  }

  /**
   * Checks that a method name belongs to a plugin interface.
   *
   * @param pluginInterface the plugin interface
   * @param methodName the method name
   * @throws TengriInvalidCallException when an argument is null
   * @throws TengriUnknownMethodException when the interface has no public method of that name
   */
  static void requireMethod(Class<?> pluginInterface, String methodName) {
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
   * Registers an embedded plugin after {@code build()} (JE-D1 point 2). The embedded shim sees it from now on.
   *
   * @param plugin the plugin
   * @throws TengriInvalidCallException when the plugin is null
   * @throws TengriException when the plugin id is already registered (JE-D1 point 3), or when this object has no
   *         embedded shim
   */
  void embeddedPlugin(EmbeddedPlugin plugin);

  /**
   * Removes an embedded plugin (JE-D1 point 2). The running instances of the plugin are stopped first, and then the
   * embedded shim no longer has the plugin. A plugin id that is not registered is ignored.
   *
   * @param pluginId the id of the plugin
   * @throws TengriInvalidCallException when the plugin id is null
   * @throws TengriException when this object has no embedded shim, or an instance cannot be stopped
   */
  void removeEmbeddedPlugin(String pluginId);

  /**
   * Gets the provider of a plugin interface (JH-D6, JH-D14, JH-D20).
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface, which carries {@link TengriInterface}
   * @return the provider
   * @throws TengriInvalidCallException when the argument is null, not an interface or has no {@link TengriInterface}
   */
  <T> TengriProvider<T> provider(Class<T> pluginInterface);

  /**
   * Changes the config of a running instance (JH-D19 point 4). The host checks the config against the entries that
   * {@code describe} gives for the plugin (JH-D18) and then calls the shim that made the instance.
   *
   * @param instance the instance, named by its instance id alone
   * @param config the new config
   * @throws TengriInvalidCallException when an argument is null
   * @throws TengriException when the config lacks a required entry (the cause is a
   *         {@link com.diamondq.tengri.shim.ConfigInvalidException} that names it, and the shim is not called), when
   *         the instance is not found, or when the shim fails
   */
  void reconfigure(PluginInstance instance, PluginConfig config);

  /**
   * Stops an instance through the shim that made it (JH-D19 point 3). An instance that is gone, or whose shim is not
   * known, raises no error (EO-D14 point 4).
   *
   * @param instance the instance, named by its instance id alone
   * @throws TengriInvalidCallException when the instance is null
   * @throws TengriException when the shim fails to stop it
   */
  void stop(PluginInstance instance);

  /**
   * Closes the host (JH-D34 point 1): stops every running instance of every shim, the children of an instance before it
   * (EO-D25 point 4), and then closes each shim that is {@link AutoCloseable}. An instance that fails to stop does not
   * prevent the others from stopping: the failures are collected and raised at the end as one {@link TengriException}
   * (the first failure is its cause, the others are suppressed). A second call does nothing.
   *
   * @throws TengriException when an instance did not stop or a shim did not close
   */
  @Override
  void close();

  /**
   * Gives the instance of a plugin object that the host knows (JH-D31 point 2): the object that a provider or a shim
   * handed out, the real object behind it, or a child. It decides whether a plugin that a method returned is an
   * instance already (EO-D26), and it gives a caller the instance to stop, as a child has no other way to be found.
   *
   * @param plugin a plugin object, or null
   * @return its instance, with the instance id of this object (JH-D19 point 3), or empty when the host does not know it
   */
  Optional<PluginInstance> instanceOf(Object plugin);

  /**
   * Like {@link #instanceOf(Object)}, with the plugin object that the host hands out for the instance, which is the
   * proxy of a plugin that returns plugins (JH-D31 point 3). It is public (JH-D34 point 2), because the shims in other
   * modules use it to give a caller the instance itself when a method returns one that is known (EO-D26). A call on the
   * plugin object of an instance that has stopped raises an {@link IllegalStateException} (JH-D34 point 3).
   *
   * @param plugin a plugin object, or null
   * @return the instance and its plugin object, or empty when the host does not know the object
   */
  Optional<TengriInstance<Object>> knownInstance(Object plugin);

  /**
   * The builder of a {@link Tengri} object.
   */
  interface Builder {

    /**
     * Sets whether the host fills the config entries that a caller left without a value from the {@code Configuration}
     * instances (JH-D21 point 2, EO-D19 point 5). It is true by default. With false, the host never queries a store,
     * even when an instance exists.
     *
     * @param enabled true to look the entries up
     * @return this builder
     */
    Builder configurationLookup(boolean enabled);

    /**
     * Registers an embedded plugin (JE-D1 point 2). Repeatable. {@code build()} hands the plugins to the embedded shim
     * before it configures the shim. A plugin id used twice is an error that {@code build()} raises (JE-D1 point 3).
     *
     * @param plugin the plugin
     * @return this builder
     * @throws TengriInvalidCallException when the plugin is null
     */
    Builder embeddedPlugin(EmbeddedPlugin plugin);

    /**
     * Sets the config of the Tengri JAR shim, whose {@code folder} entry names the folder of the plugin JARs (JH-D19
     * point 1).
     *
     * @param config the config
     * @return this builder
     * @throws TengriInvalidCallException when the config is null
     */
    Builder jarShimConfig(PluginShimConfig config);

    /**
     * Makes the shims, checks their configs (JH-D18) and calls {@code configShim} on each.
     *
     * @return a new object that shares no state with any other
     * @throws TengriException when the Tengri JAR shim is not on the class path, or a shim config is not valid (the
     *         cause is then a {@link com.diamondq.tengri.shim.ConfigInvalidException} that names the entry)
     */
    Tengri build();
  }
}
