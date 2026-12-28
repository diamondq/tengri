package com.diamondq.tengri;

import com.diamondq.tengri.shim.AuthenticationFailedException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginDescription;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginInstanceNotFoundException;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The object that a Java host builds with {@link #builder()} and passes around (JH-D6). It holds no global state: two
 * objects share nothing. It uses no {@code ServiceLoader} and does not scan the class path, and it names no module
 * system (JH-D4, JH-D5).
 *
 * <p>
 * It makes the plugin shims itself (JH-D16, JH-D19): {@code build()} makes the Tengri JAR shim by its class name, because
 * the core API declares no Maven dependency on a shim (JH-D2), checks its config (JH-D18) and calls {@code configShim}.
 * The embedded shim has no design yet, so only the Tengri JAR shim is made (JH-D19 point 5).
 */
public final class Tengri {

  /**
   * The class name of the Tengri JAR shim, which the core API loads by name (JH-D19 point 2). The class is written by
   * JT-I2, in the module tengri-java-shim-jar, and its jar must be on the class path.
   */
  static final String JAR_SHIM_CLASS = "com.diamondq.tengri.shim.jar.JarPluginShim";

  /** The name of the Tengri JAR shim, the start of its instance ids (JH-D19 point 3). */
  static final String JAR_SHIM_NAME = "jar";

  private static final char NAME_SEPARATOR = ':';

  /** A configured shim and its name. */
  private record Shim(String name, JavaPluginShim shim) {
  }

  private final Map<String, Shim> shims;

  private Tengri(Map<String, Shim> shims) {
    this.shims = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(shims));
  }

  /**
   * @return a new builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Gets the provider of a plugin interface (JH-D6, JH-D14, JH-D20).
   *
   * @param <T> the plugin interface
   * @param pluginInterface the plugin interface, which carries {@link TengriInterface}
   * @return the provider
   * @throws TengriInvalidCallException when the argument is null, not an interface or has no {@link TengriInterface}
   */
  public <T> TengriProvider<T> provider(Class<T> pluginInterface) {
    if (pluginInterface == null) {
      throw new TengriInvalidCallException("The plugin interface is null");
    }
    if (!pluginInterface.isInterface()) {
      throw new TengriInvalidCallException(pluginInterface.getName() + " is not an interface");
    }
    TengriInterface annotation = pluginInterface.getAnnotation(TengriInterface.class);
    if (annotation == null) {
      throw new TengriInvalidCallException(pluginInterface.getName() + " has no @TengriInterface annotation");
    }
    return new ShimProvider<>(pluginInterface, annotation.value());
  }

  /**
   * Changes the config of a running instance (JH-D19 point 4). The host checks the config against the entries that
   * {@code describe} gives for the plugin (JH-D18) and then calls the shim that made the instance.
   *
   * @param instance the instance, named by its instance id alone
   * @param config the new config
   * @throws TengriInvalidCallException when an argument is null
   * @throws TengriException when the config lacks a required entry (the cause is a {@link ConfigInvalidException} that
   *         names it, and the shim is not called), when the instance is not found, or when the shim fails
   */
  public void reconfigure(PluginInstance instance, PluginConfig config) {
    requireInstance(instance);
    if (config == null) {
      throw new TengriInvalidCallException("The config is null");
    }
    Located located = locate(instance);
    if (located == null) {
      throw new TengriException("The instance " + instance.instanceId() + " is not found");
    }
    try {
      PluginDescription description = located.shim.shim().describe(located.instance.plugin());
      checkConfig(description.entries(), config.settings());
      located.shim.shim().reconfigure(located.instance, config);
    }
    catch (ConfigInvalidException e) {
      throw invalid(e);
    }
    catch (PluginInstanceNotFoundException e) {
      throw new TengriException("The instance " + instance.instanceId() + " is not found", e);
    }
    catch (ShimNotConfiguredException | PluginNotFoundException | PluginFailedException
      | AuthenticationFailedException e) {
      throw new TengriException("The instance " + instance.instanceId() + " was not reconfigured", e);
    }
  }

  /**
   * Stops an instance through the shim that made it (JH-D19 point 3). An instance that is gone, or whose shim is not
   * known, raises no error (EO-D14 point 4).
   *
   * @param instance the instance, named by its instance id alone
   * @throws TengriInvalidCallException when the instance is null
   * @throws TengriException when the shim fails to stop it
   */
  public void stop(PluginInstance instance) {
    requireInstance(instance);
    Located located = locate(instance);
    if (located == null) {
      return;
    }
    try {
      located.shim.shim().stop(located.instance);
    }
    catch (ShimNotConfiguredException | PluginFailedException | AuthenticationFailedException e) {
      throw new TengriException("The instance " + instance.instanceId() + " was not stopped", e);
    }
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

  private static void requireInstance(PluginInstance instance) {
    if (instance == null) {
      throw new TengriInvalidCallException("The instance is null");
    }
  }

  /** An instance as the shim knows it (without the shim name in its id) and the shim that made it. */
  private record Located(Shim shim, PluginInstance instance) {
  }

  private Located locate(PluginInstance instance) {
    String id = instance.instanceId();
    if (id == null) {
      return null;
    }
    int at = id.indexOf(NAME_SEPARATOR);
    if (at < 0) {
      return null;
    }
    Shim shim = shims.get(id.substring(0, at));
    if (shim == null) {
      return null;
    }
    return new Located(shim, new PluginInstance(id.substring(at + 1), instance.plugin(), instance.capabilities()));
  }

  private static PluginInstance qualify(Shim shim, PluginInstance made) {
    return new PluginInstance(shim.name() + NAME_SEPARATOR + made.instanceId(), made.plugin(), made.capabilities());
  }

  /**
   * Checks a config against config entries (JH-D18 point 2): an entry that is required, has no default and has no
   * value is an error.
   */
  static void checkConfig(List<ConfigEntryDescription> entries, Map<String, String> settings)
    throws ConfigInvalidException {
    if (entries == null) {
      return;
    }
    for (ConfigEntryDescription entry : entries) {
      if (entry.required() && entry.defaultValue() == null
        && (settings == null || settings.get(entry.name()) == null)) {
        throw new ConfigInvalidException(entry.name(), "The required entry " + entry.name() + " has no value");
      }
    }
  }

  private static TengriException invalid(ConfigInvalidException e) {
    return new TengriException("The config is not valid: " + e.entry() + ": " + e.reason(), e);
  }

  /** Turns the capability values of an instance or a plugin into what {@link CapabilityFilter} compares. */
  private static Map<String, Object> plain(Map<String, CapabilityValue> values) {
    Map<String, Object> result = new HashMap<>();
    if (values != null) {
      for (Map.Entry<String, CapabilityValue> entry : values.entrySet()) {
        CapabilityValue value = entry.getValue();
        if (value == null) {
          continue;
        }
        if (value.flag() != null) {
          result.put(entry.getKey(), value.flag());
        } else if (value.number() != null) {
          result.put(entry.getKey(), value.number());
        } else if (value.text() != null) {
          result.put(entry.getKey(), value.text());
        } else if (value.texts() != null) {
          result.put(entry.getKey(), value.texts());
        }
      }
    }
    return result;
  }

  /**
   * The builder of a {@link Tengri} object.
   */
  public static final class Builder {

    private PluginShimConfig jarConfig;

    private final Map<String, Shim> fakes = new LinkedHashMap<>();

    private final Map<String, PluginShimConfig> fakeConfigs = new LinkedHashMap<>();

    private Builder() {
    }

    /**
     * Sets the config of the Tengri JAR shim, whose {@code folder} entry names the folder of the plugin JARs (JH-D19
     * point 1).
     *
     * @param config the config
     * @return this builder
     * @throws TengriInvalidCallException when the config is null
     */
    public Builder jarShimConfig(PluginShimConfig config) {
      if (config == null) {
        throw new TengriInvalidCallException("The Tengri JAR shim config is null");
      }
      this.jarConfig = config;
      return this;
    }

    /**
     * Internal, for the tests of the core API (JH-D19 point 2): gives the object a shim that the test made. When a
     * builder has any such shim, {@code build()} makes no other and loads no class by name.
     *
     * @param name the name of the shim, which holds no colon
     * @param shim the shim
     * @param config its config
     * @return this builder
     */
    Builder shimForTest(String name, JavaPluginShim shim, PluginShimConfig config) {
      if (name == null || name.isEmpty() || name.indexOf(NAME_SEPARATOR) >= 0 || shim == null || config == null) {
        throw new TengriInvalidCallException("The shim name, the shim and its config are required");
      }
      if (fakes.put(name, new Shim(name, shim)) != null) {
        throw new TengriInvalidCallException("The shim name " + name + " is used twice");
      }
      fakeConfigs.put(name, config);
      return this;
    }

    /**
     * Makes the shims, checks their configs (JH-D18) and calls {@code configShim} on each.
     *
     * @return a new object that shares no state with any other
     * @throws TengriException when the Tengri JAR shim is not on the class path, or a shim config is not valid (the
     *         cause is then a {@link ConfigInvalidException} that names the entry)
     */
    public Tengri build() {
      Map<String, Shim> made = new LinkedHashMap<>();
      Map<String, PluginShimConfig> configs = new LinkedHashMap<>();
      if (fakes.isEmpty()) {
        made.put(JAR_SHIM_NAME, new Shim(JAR_SHIM_NAME, loadJarShim()));
        configs.put(JAR_SHIM_NAME, jarConfig == null ? new PluginShimConfig(Map.of()) : jarConfig);
      } else {
        made.putAll(fakes);
        configs.putAll(fakeConfigs);
      }
      for (Shim shim : made.values()) {
        PluginShimConfig config = configs.get(shim.name());
        try {
          checkConfig(shim.shim().describeShim().entries(), config.settings());
          shim.shim().configShim(config);
        }
        catch (ConfigInvalidException e) {
          throw invalid(e);
        }
      }
      return new Tengri(made);
    }

    private static JavaPluginShim loadJarShim() {
      Class<?> type;
      try {
        type = Class.forName(JAR_SHIM_CLASS, true, Tengri.class.getClassLoader());
      }
      catch (ClassNotFoundException | LinkageError e) {
        throw new TengriException("The Tengri JAR shim is not on the class path: the class " + JAR_SHIM_CLASS
          + " is not found (add the jar of tengri-java-shim-jar)", e);
      }
      try {
        return (JavaPluginShim) type.getDeclaredConstructor().newInstance();
      }
      catch (ReflectiveOperationException | ClassCastException e) {
        throw new TengriException("The Tengri JAR shim " + JAR_SHIM_CLASS
          + " cannot be made: it needs a public constructor with no parameter and must implement JavaPluginShim", e);
      }
    }
  }

  private final class ShimProvider<T> implements TengriProvider<T> {

    private final Class<T> pluginInterface;

    private final String interfaceId;

    ShimProvider(Class<T> pluginInterface, String interfaceId) {
      this.pluginInterface = pluginInterface;
      this.interfaceId = interfaceId;
    }

    @Override
    public List<TengriInstance<T>> find(String criteria) {
      return running(parse(criteria));
    }

    @Override
    public Optional<TengriInstance<T>> get(String criteria, StartPolicy policy) {
      return get(criteria, policy, new PluginConfig(Map.of()));
    }

    @Override
    public Optional<TengriInstance<T>> get(String criteria, StartPolicy policy, PluginConfig config) {
      CapabilityFilter filter = parse(criteria);
      if (policy == null || config == null) {
        throw new TengriInvalidCallException("The start policy and the config are required");
      }
      if (policy != StartPolicy.ALWAYS) {
        List<TengriInstance<T>> running = running(filter);
        if (!running.isEmpty()) {
          return Optional.of(running.get(0));
        }
      }
      if (policy == StartPolicy.NEVER) {
        return Optional.empty();
      }
      return start(filter, config);
    }

    @Override
    public void stop(PluginInstance instance) {
      Tengri.this.stop(instance);
    }

    private CapabilityFilter parse(String criteria) {
      if (criteria == null || criteria.isBlank()) {
        throw new TengriInvalidCallException("The criteria is null or blank");
      }
      return CapabilityFilter.parse(criteria);
    }

    private List<TengriInstance<T>> running(CapabilityFilter filter) {
      List<TengriInstance<T>> result = new ArrayList<>();
      for (Shim shim : shims.values()) {
        List<PluginInstance> instances;
        try {
          instances = shim.shim().running();
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          throw new TengriException("The shim " + shim.name() + " cannot list its instances", e);
        }
        for (PluginInstance instance : instances) {
          if (instance.plugin() == null || !interfaceId.equals(instance.plugin().interfaceId())
            || !filter.matches(plain(instance.capabilities()))) {
            continue;
          }
          try {
            Object object = shim.shim().resolve(instance);
            result.add(new TengriInstance<>(qualify(shim, instance), pluginInterface.cast(object)));
          }
          catch (PluginInstanceNotFoundException e) {
            // the instance went away since running() was called: it is not running now
          }
        }
      }
      return result;
    }

    private Optional<TengriInstance<T>> start(CapabilityFilter filter, PluginConfig config) {
      for (Shim shim : shims.values()) {
        DiscoverResult found;
        try {
          found = shim.shim().discover(null);
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          throw new TengriException("The shim " + shim.name() + " cannot discover its plugins", e);
        }
        for (PluginRef plugin : found.plugins()) {
          if (!interfaceId.equals(plugin.interfaceId())) {
            continue;
          }
          try {
            PluginDescription description = shim.shim().describe(plugin);
            if (!filter.matches(plain(description.capabilities()))) {
              continue;
            }
            checkConfig(description.entries(), config.settings());
            PluginInstance made = shim.shim().start(plugin, config);
            Object object = shim.shim().resolve(made);
            return Optional.of(new TengriInstance<>(qualify(shim, made), pluginInterface.cast(object)));
          }
          catch (ConfigInvalidException e) {
            throw invalid(e);
          }
          catch (ShimNotConfiguredException | PluginNotFoundException | PluginFailedException
            | AuthenticationFailedException | PluginInstanceNotFoundException e) {
            throw new TengriException("The plugin " + plugin.pluginId() + " did not start", e);
          }
        }
      }
      return Optional.empty();
    }
  }
}
