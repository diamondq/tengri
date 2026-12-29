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
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import com.diamondq.tengri.configuration.Configuration;
import com.diamondq.tengri.configuration.Requester;
import com.diamondq.tengri.configuration.RequesterKind;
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
 * It makes the plugin shims itself (JH-D16, JH-D19, JH-D22): {@code build()} makes the embedded shim and then the Tengri
 * JAR shim by their class names, because the core API declares no Maven dependency on a shim (JH-D2), registers the
 * embedded plugins of the builder (JE-D1, JE-D2), checks the shim configs (JH-D18) and calls {@code configShim}. The
 * embedded shim comes first, so {@code find} lists the embedded instances first.
 */
public final class Tengri
  implements AutoCloseable {

  private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();

  /**
   * The class name of the Tengri JAR shim, which the core API loads by name (JH-D19 point 2). The class is written by
   * JT-I2, in the module tengri-java-shim-jar, and its jar must be on the class path.
   */
  static final String JAR_SHIM_CLASS = "com.diamondq.tengri.shim.jar.JarPluginShim";

  /** The name of the Tengri JAR shim, the start of its instance ids (JH-D19 point 3). */
  static final String JAR_SHIM_NAME = "jar";

  /**
   * The class name of the embedded shim, which the core API loads by name (JH-D22 point 1, JE-D2 point 2). The class is
   * written by JE-I1, in the module tengri-java-shim-embedded.
   */
  static final String EMBEDDED_SHIM_CLASS = "com.diamondq.tengri.shim.embedded.EmbeddedPluginShim";

  /** The name of the embedded shim, the start of its instance ids (JH-D19 point 3). */
  static final String EMBEDDED_SHIM_NAME = "embedded";

  private static final char NAME_SEPARATOR = ':';

  /** The interface id of the Configuration stores (ES-D14). */
  static final String CONFIGURATION_INTERFACE_ID = "Configuration";

  /**
   * The log of the lookup. It names entries and stores, and never a value (EO-D19 point 3), so a secret cannot reach it.
   */
  private static final System.Logger LOG = System.getLogger(Tengri.class.getName());

  /** A configured shim and its name. */
  private record Shim(String name, JavaPluginShim shim) {
  }

  private final Map<String, Shim> shims;

  /** The embedded shim, or null when this object has none (the embedded shim is not on the class path). */
  private final Shim embedded;

  /** The ids of the embedded plugins that are registered now, guarded by itself. */
  private final java.util.Set<String> embeddedIds;

  /** Whether the host fills config from the Configuration stores (JH-D21 point 2). */
  private final boolean configurationLookup;

  /** The names of the shims that have had {@code configShim}: only they are asked for their instances by a lookup. */
  private final java.util.Set<String> configuredShims = java.util.concurrent.ConcurrentHashMap.newKeySet();

  private Tengri(Map<String, Shim> shims, Shim embedded, java.util.Set<String> embeddedIds,
    boolean configurationLookup) {
    this.shims = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(shims));
    this.embedded = embedded;
    this.configurationLookup = configurationLookup;
    this.embeddedIds = new java.util.LinkedHashSet<>(embeddedIds);
  }

  /**
   * Registers an embedded plugin after {@code build()} (JE-D1 point 2). The embedded shim sees it from now on.
   *
   * @param plugin the plugin
   * @throws TengriInvalidCallException when the plugin is null
   * @throws TengriException when the plugin id is already registered (JE-D1 point 3), or when this object has no
   *         embedded shim
   */
  public void embeddedPlugin(EmbeddedPlugin plugin) {
    if (plugin == null) {
      throw new TengriInvalidCallException("The embedded plugin is null");
    }
    EmbeddedPluginRegistry registry = registry();
    synchronized (embeddedIds) {
      if (embeddedIds.contains(plugin.pluginId())) {
        throw new TengriException("The embedded plugin " + plugin.pluginId() + " is already registered");
      }
      registry.register(plugin);
      embeddedIds.add(plugin.pluginId());
    }
  }

  /**
   * Removes an embedded plugin (JE-D1 point 2). The running instances of the plugin are stopped first, and then the
   * embedded shim no longer has the plugin. A plugin id that is not registered is ignored.
   *
   * @param pluginId the id of the plugin
   * @throws TengriInvalidCallException when the plugin id is null
   * @throws TengriException when this object has no embedded shim, or an instance cannot be stopped
   */
  public void removeEmbeddedPlugin(String pluginId) {
    if (pluginId == null) {
      throw new TengriInvalidCallException("The plugin id is null");
    }
    EmbeddedPluginRegistry registry = registry();
    synchronized (embeddedIds) {
      if (!embeddedIds.contains(pluginId)) {
        return;
      }
      try {
        for (PluginInstance instance : embedded.shim().running()) {
          if (instance.plugin() != null && pluginId.equals(instance.plugin().pluginId())) {
            embedded.shim().stop(instance);
          }
        }
      }
      catch (ShimNotConfiguredException | PluginFailedException | AuthenticationFailedException e) {
        throw new TengriException("The instances of the embedded plugin " + pluginId + " were not stopped", e);
      }
      registry.remove(pluginId);
      embeddedIds.remove(pluginId);
    }
  }

  private EmbeddedPluginRegistry registry() {
    if (embedded == null) {
      throw new TengriException("This object has no embedded shim: the class " + EMBEDDED_SHIM_CLASS
        + " is not on the class path (add the jar of tengri-java-shim-embedded)");
    }
    return (EmbeddedPluginRegistry) embedded.shim();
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
      // EO-D25 point 6: a child has no config to rebuild it from, and its plugin id is not one that describe knows
      for (PluginInstance running : located.shim.shim().running()) {
        if (running.instanceId().equals(located.instance.instanceId()) && running.parentInstanceId() != null) {
          throw new NotRestartableException(instance.instanceId());
        }
      }
      PluginDescription description = located.shim.shim().describe(located.instance.plugin());
      PluginConfig filled = fill(located.instance.plugin(), description.entries(), config);
      checkConfig(description.entries(), filled.settings());
      located.shim.shim().reconfigure(located.instance, filled);
    }
    catch (ConfigInvalidException e) {
      throw invalid(e);
    }
    catch (PluginInstanceNotFoundException e) {
      throw new TengriException("The instance " + instance.instanceId() + " is not found", e);
    }
    catch (ShimNotConfiguredException | PluginNotFoundException | PluginFailedException | NotRestartableException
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
      JavaPluginShim shim = located.shim.shim();
      // EO-D25 point 4, JH-D31 point 4: the children of an instance stop before it, the deepest first
      List<PluginInstance> running = shim.running();
      for (PluginInstance child : descendants(running, located.instance.instanceId())) {
        shim.stop(child);
      }
      shim.stop(located.instance);
    }
    catch (ShimNotConfiguredException | PluginFailedException | AuthenticationFailedException e) {
      throw new TengriException("The instance " + instance.instanceId() + " was not stopped", e);
    }
  }

  /**
   * Closes the host (JH-D34 point 1): stops every running instance of every shim, the children of an instance before it
   * (EO-D25 point 4), and then closes each shim that is {@link AutoCloseable}. An instance that fails to stop does not
   * prevent the others from stopping: the failures are collected and raised at the end as one {@link TengriException}
   * (the first failure is its cause, the others are suppressed). A second call does nothing.
   *
   * @throws TengriException when an instance did not stop or a shim did not close
   */
  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) {
      return;
    }
    List<Exception> failures = new ArrayList<>();
    for (Shim shim : shims.values()) {
      List<PluginInstance> running;
      try {
        running = shim.shim().running();
      }
      catch (Exception e) {
        failures.add(new TengriException("The shim " + shim.name() + " cannot list its instances", e));
        running = List.of();
      }
      List<PluginInstance> order = new ArrayList<>();
      for (PluginInstance candidate : running) {
        if (candidate.parentInstanceId() == null) {
          order.addAll(descendants(running, candidate.instanceId()));
          order.add(candidate);
        }
      }
      for (PluginInstance instance : order) {
        try {
          shim.shim().stop(instance);
        }
        catch (Exception e) {
          failures.add(new TengriException("The instance " + shim.name() + NAME_SEPARATOR + instance.instanceId()
            + " was not stopped", e));
        }
      }
      if (shim.shim() instanceof AutoCloseable closeable) {
        try {
          closeable.close();
        }
        catch (Exception e) {
          failures.add(new TengriException("The shim " + shim.name() + " did not close", e));
        }
      }
    }
    if (!failures.isEmpty()) {
      TengriException result = new TengriException("The host did not close cleanly: " + failures.size() + " failure"
        + (failures.size() == 1 ? "" : "s"), failures.get(0));
      for (int i = 1; i < failures.size(); i++) {
        result.addSuppressed(failures.get(i));
      }
      throw result;
    }
  }

  /** The descendants of an instance among the running ones of its shim, the deepest first. */
  private static List<PluginInstance> descendants(List<PluginInstance> running, String parentId) {
    List<PluginInstance> result = new ArrayList<>();
    for (PluginInstance candidate : running) {
      if (parentId.equals(candidate.parentInstanceId())) {
        result.addAll(descendants(running, candidate.instanceId()));
        result.add(candidate);
      }
    }
    return result;
  }

  /**
   * Gives the instance of a plugin object that the host knows (JH-D31 point 2): the object that a provider or a shim
   * handed out, the real object behind it, or a child. It decides whether a plugin that a method returned is an
   * instance already (EO-D26), and it gives a caller the instance to stop, as a child has no other way to be found.
   *
   * @param plugin a plugin object, or null
   * @return its instance, with the instance id of this object (JH-D19 point 3), or empty when the host does not know it
   */
  public Optional<PluginInstance> instanceOf(Object plugin) {
    return knownInstance(plugin).map(TengriInstance::instance);
  }

  /**
   * Like {@link #instanceOf(Object)}, with the plugin object that the host hands out for the instance, which is the
   * proxy of a plugin that returns plugins (JH-D31 point 3). It is public (JH-D34 point 2), because the shims in other
   * modules use it to give a caller the instance itself when a method returns one that is known (EO-D26). A call on the
   * plugin object of an instance that has stopped raises an {@link IllegalStateException} (JH-D34 point 3).
   *
   * @param plugin a plugin object, or null
   * @return the instance and its plugin object, or empty when the host does not know the object
   */
  public Optional<TengriInstance<Object>> knownInstance(Object plugin) {
    if (plugin == null) {
      return Optional.empty();
    }
    Object real = TengriProxy.unwrap(plugin);
    for (Shim shim : shims.values()) {
      List<PluginInstance> instances;
      try {
        instances = shim.shim().running();
      }
      catch (ShimNotConfiguredException | AuthenticationFailedException e) {
        throw new TengriException("The shim " + shim.name() + " cannot list its instances", e);
      }
      for (PluginInstance instance : instances) {
        try {
          Object object = shim.shim().resolve(instance);
          if (object == plugin || TengriProxy.unwrap(object) == real) {
            return Optional.of(new TengriInstance<>(qualify(shim, instance), object));
          }
        }
        catch (PluginInstanceNotFoundException e) {
          // the instance went away since running() was called: it is not known now
        }
      }
    }
    return Optional.empty();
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
    // an operation names an instance by its id alone (EO-D17 point 3), so the parent that a caller passes is ignored
    return new Located(shim, new PluginInstance(id.substring(at + 1), instance.plugin(), instance.capabilities(), null));
  }

  private static PluginInstance qualify(Shim shim, PluginInstance made) {
    String parent = made.parentInstanceId() == null ? null : shim.name() + NAME_SEPARATOR + made.parentInstanceId();
    return new PluginInstance(shim.name() + NAME_SEPARATOR + made.instanceId(), made.plugin(), made.capabilities(),
      parent);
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

  /**
   * Fills the entries that a plugin config leaves without a value from the stores (EO-D19), and gives the config itself
   * when nothing is filled. The config of a Configuration plugin is never looked up (EO-D19 point 4).
   */
  private PluginConfig fill(PluginRef plugin, List<ConfigEntryDescription> entries, PluginConfig config) {
    if (plugin == null || CONFIGURATION_INTERFACE_ID.equals(plugin.interfaceId())) {
      return config;
    }
    Map<String, String> filled =
      fillSettings(new Requester(RequesterKind.plugin, plugin.pluginId()), entries, config.settings());
    return filled == config.settings() ? config : new PluginConfig(filled);
  }

  /**
   * The order of a value is the caller, then a store, then the default of the entry (EO-D19 point 1): this adds the
   * answer of the stores for each entry that the caller left without a value, and the default stays with the entry.
   * The answers of all the instances are merged, the highest {@code priority} first and, for equal priority, in the
   * order found, and the first value wins (EO-D19 point 2). Nothing is cached (point 3).
   *
   * @return the settings themselves when nothing is filled
   */
  private Map<String, String> fillSettings(Requester requester, List<ConfigEntryDescription> entries,
    Map<String, String> settings) {
    if (!configurationLookup || entries == null) {
      return settings;
    }
    List<com.diamondq.tengri.configuration.ConfigEntryDescription> missing = new ArrayList<>();
    for (ConfigEntryDescription entry : entries) {
      if (settings == null || settings.get(entry.name()) == null) {
        missing.add(new com.diamondq.tengri.configuration.ConfigEntryDescription(entry.name(), entry.description(),
          com.diamondq.tengri.configuration.ConfigEntryKind.valueOf(entry.kind().name()), entry.required(),
          entry.secret(), entry.defaultValue()));
      }
    }
    if (missing.isEmpty()) {
      return settings;
    }
    Map<String, String> merged = new LinkedHashMap<>();
    for (Configuration store : stores()) {
      Map<String, String> answer;
      try {
        answer = store.lookup(requester, missing);
      }
      catch (RuntimeException e) {
        throw new TengriException("A Configuration store failed to look up the entries of the " + requester.kind() + " "
          + requester.id(), e);
      }
      if (answer == null) {
        continue;
      }
      for (com.diamondq.tengri.configuration.ConfigEntryDescription entry : missing) {
        String value = answer.get(entry.name());
        if (value != null) {
          merged.putIfAbsent(entry.name(), value);
        }
      }
    }
    if (merged.isEmpty()) {
      return settings;
    }
    // only the names of the entries are logged, never a value (EO-D19 point 3)
    LOG.log(System.Logger.Level.DEBUG, "Filled the entries {0} of the {1} {2} from the Configuration stores",
      merged.keySet(), requester.kind(), requester.id());
    Map<String, String> result = new LinkedHashMap<>();
    if (settings != null) {
      result.putAll(settings);
    }
    result.putAll(merged);
    return result;
  }

  /** The running Configuration instances, the highest priority first and in the order found for equal priority. */
  private List<Configuration> stores() {
    record Found(Configuration store, long priority) {
    }
    List<Found> found = new ArrayList<>();
    for (Shim shim : shims.values()) {
      if (!configuredShims.contains(shim.name())) {
        continue;
      }
      List<PluginInstance> instances;
      try {
        instances = shim.shim().running();
      }
      catch (ShimNotConfiguredException | AuthenticationFailedException e) {
        throw new TengriException("The shim " + shim.name() + " cannot list its instances", e);
      }
      for (PluginInstance instance : instances) {
        if (instance.parentInstanceId() != null || instance.plugin() == null
          || !CONFIGURATION_INTERFACE_ID.equals(instance.plugin().interfaceId())) {
          continue;
        }
        CapabilityValue value = instance.capabilities() == null ? null : instance.capabilities().get("priority");
        long priority = value == null || value.number() == null ? 0 : value.number();
        try {
          found.add(new Found(Configuration.class.cast(shim.shim().resolve(instance)), priority));
        }
        catch (PluginInstanceNotFoundException e) {
          // the instance went away since running() was called
        }
      }
    }
    // List.sort is stable, so equal priorities stay in the order found
    found.sort((a, b) -> Long.compare(b.priority(), a.priority()));
    List<Configuration> result = new ArrayList<>();
    for (Found each : found) {
      result.add(each.store());
    }
    return result;
  }

  private static TengriException invalid(ConfigInvalidException e) {
    return new TengriException("The config is not valid: " + e.entry() + ": " + e.reason(), e);
  }

  /**
   * Turns the capability values of an instance or a plugin into what {@link CapabilityFilter} compares, with the
   * capability {@code pluginId} that the host adds (JH-D24 point 3).
   */
  private static Map<String, Object> plain(Map<String, CapabilityValue> values, String pluginId) {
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
    // the host adds pluginId after the values, so it is never in an answer (EO-D23 point 3)
    if (pluginId != null) {
      result.put("pluginId", pluginId);
    }
    return result;
  }

  /**
   * Reads the {@code TYPES} of the typed capabilities record that the generator writes beside a plugin interface, named
   * after it with the suffix {@code Capabilities} (JH-D29 point 4, JH-D33 point 2).
   *
   * @return the types, or null when the interface has no such record
   */
  @SuppressWarnings("unchecked")
  private static Map<String, String> capabilityTypes(Class<?> pluginInterface) {
    try {
      Class<?> record = Class.forName(pluginInterface.getName() + "Capabilities", false,
        pluginInterface.getClassLoader());
      Object types = record.getField("TYPES").get(null);
      return types instanceof Map<?, ?> ? Map.copyOf((Map<String, String>) types) : null;
    }
    catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
      return null;
    }
  }

  /**
   * The builder of a {@link Tengri} object.
   */
  public static final class Builder {

    private PluginShimConfig jarConfig;

    private final Map<String, Shim> fakes = new LinkedHashMap<>();

    private final Map<String, PluginShimConfig> fakeConfigs = new LinkedHashMap<>();

    private final List<EmbeddedPlugin> embeddedPlugins = new ArrayList<>();

    private boolean configurationLookup = true;

    private Builder() {
    }

    /**
     * Sets whether the host fills the config entries that a caller left without a value from the {@code Configuration}
     * instances (JH-D21 point 2, EO-D19 point 5). It is true by default. With false, the host never queries a store,
     * even when an instance exists.
     *
     * @param enabled true to look the entries up
     * @return this builder
     */
    public Builder configurationLookup(boolean enabled) {
      this.configurationLookup = enabled;
      return this;
    }

    /**
     * Registers an embedded plugin (JE-D1 point 2). Repeatable. {@code build()} hands the plugins to the embedded shim
     * before it configures the shim. A plugin id used twice is an error that {@code build()} raises (JE-D1 point 3).
     *
     * @param plugin the plugin
     * @return this builder
     * @throws TengriInvalidCallException when the plugin is null
     */
    public Builder embeddedPlugin(EmbeddedPlugin plugin) {
      if (plugin == null) {
        throw new TengriInvalidCallException("The embedded plugin is null");
      }
      embeddedPlugins.add(plugin);
      return this;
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
      Map<String, EmbeddedPlugin> byId = new LinkedHashMap<>();
      for (EmbeddedPlugin plugin : embeddedPlugins) {
        if (byId.put(plugin.pluginId(), plugin) != null) {
          throw new TengriException("The embedded plugin " + plugin.pluginId() + " is registered twice");
        }
      }
      Map<String, Shim> made = new LinkedHashMap<>();
      Map<String, PluginShimConfig> configs = new LinkedHashMap<>();
      Shim embeddedShim;
      if (fakes.isEmpty()) {
        embeddedShim = loadOptionalShim(!byId.isEmpty());
        if (embeddedShim != null) {
          made.put(EMBEDDED_SHIM_NAME, embeddedShim);
          configs.put(EMBEDDED_SHIM_NAME, new PluginShimConfig(Map.of()));
        }
        made.put(JAR_SHIM_NAME, new Shim(JAR_SHIM_NAME, loadJarShim()));
        configs.put(JAR_SHIM_NAME, jarConfig == null ? new PluginShimConfig(Map.of()) : jarConfig);
      } else {
        // the embedded shim comes first, so that find lists the embedded instances first (JH-D22 point 2)
        embeddedShim = fakes.get(EMBEDDED_SHIM_NAME);
        if (embeddedShim != null) {
          made.put(EMBEDDED_SHIM_NAME, embeddedShim);
        }
        made.putAll(fakes);
        configs.putAll(fakeConfigs);
      }
      if (embeddedShim == null && !byId.isEmpty()) {
        throw new TengriException("An embedded plugin is registered, but there is no embedded shim");
      }
      if (embeddedShim != null) {
        if (!(embeddedShim.shim() instanceof EmbeddedPluginRegistry registry)) {
          throw new TengriException("The embedded shim " + embeddedShim.shim().getClass().getName()
            + " must implement EmbeddedPluginRegistry");
        }
        // the plugins are registered before configShim, so that an auto start sees them (JE-D2 point 2)
        for (EmbeddedPlugin plugin : byId.values()) {
          registry.register(plugin);
        }
      }
      Tengri tengri = new Tengri(made, embeddedShim, byId.keySet(), configurationLookup);
      // a shim that needs other plugins is given the object before configShim (JH-D24 point 1)
      for (Shim shim : made.values()) {
        if (shim.shim() instanceof TengriAware aware) {
          aware.attach(tengri);
        }
      }
      for (Shim shim : made.values()) {
        PluginShimConfig config = configs.get(shim.name());
        try {
          List<ConfigEntryDescription> entries = shim.shim().describeShim().entries();
          Map<String, String> settings =
            tengri.fillSettings(new Requester(RequesterKind.shim, shim.name()), entries, config.settings());
          PluginShimConfig filled = settings == config.settings() ? config : new PluginShimConfig(settings);
          checkConfig(entries, filled.settings());
          shim.shim().configShim(filled);
          tengri.configuredShims.add(shim.name());
        }
        catch (ConfigInvalidException e) {
          throw invalid(e);
        }
      }
      return tengri;
    }

    /**
     * Loads the embedded shim by name (JH-D22 point 1). When its class is not on the class path and the host
     * registered no embedded plugin, the object has no embedded shim; with a registered plugin that is an error.
     */
    private static Shim loadOptionalShim(boolean required) {
      Class<?> type;
      try {
        type = Class.forName(EMBEDDED_SHIM_CLASS, true, Tengri.class.getClassLoader());
      }
      catch (ClassNotFoundException | LinkageError e) {
        if (!required) {
          return null;
        }
        throw new TengriException("The embedded shim is not on the class path: the class " + EMBEDDED_SHIM_CLASS
          + " is not found (add the jar of tengri-java-shim-embedded)", e);
      }
      try {
        return new Shim(EMBEDDED_SHIM_NAME, (JavaPluginShim) type.getDeclaredConstructor().newInstance());
      }
      catch (ReflectiveOperationException | ClassCastException e) {
        throw new TengriException("The embedded shim " + EMBEDDED_SHIM_CLASS
          + " cannot be made: it needs a public constructor with no parameter and must implement JavaPluginShim", e);
      }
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

    /** The capability types of the interface (JH-D33 point 2), or null when the interface has none. */
    private final Map<String, String> types;

    ShimProvider(Class<T> pluginInterface, String interfaceId) {
      this.pluginInterface = pluginInterface;
      this.interfaceId = interfaceId;
      this.types = capabilityTypes(pluginInterface);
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
      // EO-D21 point 1: a null or blank criteria matches every plugin and every instance, and no filter is parsed
      if (criteria == null || criteria.isBlank()) {
        return CapabilityFilter.matchAll();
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
          // EO-D25 point 5: a child is private, so find and get skip it
          if (instance.parentInstanceId() != null || instance.plugin() == null
            || !interfaceId.equals(instance.plugin().interfaceId())
            || !filter.matches(plain(instance.capabilities(), instance.plugin().pluginId()), types)) {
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

    /** A plugin of the interface, with the shim that has it. It is not described yet (EO-D29 point 1). */
    private record Candidate(Shim shim, PluginRef plugin) {
    }

    /** Takes the plugins of the interface once, in the order of the shims and of their plugins (EO-D29 point 1). */
    private List<Candidate> candidates() {
      List<Candidate> result = new ArrayList<>();
      for (Shim shim : shims.values()) {
        DiscoverResult found;
        try {
          found = shim.shim().discover(null);
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          throw new TengriException("The shim " + shim.name() + " cannot discover its plugins", e);
        }
        for (PluginRef plugin : found.plugins()) {
          if (interfaceId.equals(plugin.interfaceId())) {
            result.add(new Candidate(shim, plugin));
          }
        }
      }
      return result;
    }

    private Optional<TengriInstance<T>> start(CapabilityFilter filter, PluginConfig config) {
      // EO-D29 point 2: one candidate is described at a time, and the call ends at the first instance that matches
      for (Candidate candidate : candidates()) {
        Shim shim = candidate.shim();
        PluginRef plugin = candidate.plugin();
        try {
          PluginDescription description;
          try {
            description = shim.shim().describe(plugin);
          }
          catch (ShimNotConfiguredException | PluginNotFoundException | AuthenticationFailedException e) {
            throw new TengriException("The plugin " + plugin.pluginId() + " cannot be described", e);
          }
          if (!filter.matches(plain(description.capabilities(), plugin.pluginId()), types)) {
            continue;
          }
          PluginConfig filled = fill(plugin, description.entries(), config);
          checkConfig(description.entries(), filled.settings());
          PluginInstance made = shim.shim().start(plugin, filled);
          // the own values of the instance are the truth (EO-D24 point 3): a mismatch stops it and tries the next
          if (!filter.matches(plain(made.capabilities(), plugin.pluginId()), types)) {
            shim.shim().stop(made);
            continue;
          }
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
      return Optional.empty();
    }
  }
}
