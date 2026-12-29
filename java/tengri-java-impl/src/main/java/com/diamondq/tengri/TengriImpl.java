package com.diamondq.tengri;

import com.diamondq.tengri.shim.AuthenticationFailedException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.NotRestartableException;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import com.diamondq.tengri.configuration.ConfigSource;
import com.diamondq.tengri.configuration.Requester;
import com.diamondq.tengri.configuration.RequesterKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The implementation of {@link Tengri} (JH-D37). A host gets it from {@link Tengri#builder()}, which finds the
 * {@link TengriFactoryImpl} of this module with a {@code ServiceLoader}. It holds no global state: two objects share
 * nothing (JH-D6). It does not scan the class path for components, and it names no module system (JH-D4, JH-D5).
 *
 * <p>
 * It makes the shims itself (JH-D16, JH-D19, JH-D22): {@code build()} makes the embedded shim and then the Tengri
 * JAR shim by their class names, because this module declares no Maven dependency on a shim (JH-D2, JH-D37),
 * registers the embedded components of the builder (JE-D1, JE-D2), checks the shim configs (JH-D18) and calls
 * {@code configShim}. The embedded shim comes first, so {@code find} lists the embedded instances first.
 */
public final class TengriImpl
  implements Tengri {

  private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();

  /**
   * The class name of the Tengri JAR shim, which this module loads by name (JH-D19 point 2). The class is written by
   * JT-I2, in the module tengri-java-shim-jar, and its jar must be on the class path.
   */
  static final String JAR_SHIM_CLASS = "com.diamondq.tengri.shim.jar.JarShim";

  /** The name of the Tengri JAR shim, the start of its instance ids (JH-D19 point 3). */
  static final String JAR_SHIM_NAME = "jar";

  /**
   * The class name of the embedded shim, which this module loads by name (JH-D22 point 1, JE-D2 point 2). The class is
   * written by JE-I1, in the module tengri-java-shim-embedded.
   */
  static final String EMBEDDED_SHIM_CLASS = "com.diamondq.tengri.shim.embedded.EmbeddedShim";

  /** The name of the embedded shim, the start of its instance ids (JH-D19 point 3). */
  static final String EMBEDDED_SHIM_NAME = "embedded";

  private static final char NAME_SEPARATOR = ':';

  /** The contract id of the ConfigSource stores (ES-D14). */
  static final String CONFIGURATION_INTERFACE_ID = "ConfigSource";

  /**
   * The log of the lookup. It names entries and stores, and never a value (EO-D19 point 3), so a secret cannot reach it.
   */
  private static final System.Logger LOG = System.getLogger(Tengri.class.getName());

  /** A configured shim and its name. */
  private record Shim(String name, JavaShim shim) {
  }

  private final Map<String, Shim> shims;

  /** The embedded shim, or null when this object has none (the embedded shim is not on the class path). */
  private final Shim embedded;

  /** The ids of the embedded components that are registered now, guarded by itself. */
  private final java.util.Set<String> embeddedIds;

  /** Whether the host fills config from the ConfigSource stores (JH-D21 point 2). */
  private final boolean configurationLookup;

  /** The names of the shims that have had {@code configShim}: only they are asked for their instances by a lookup. */
  private final java.util.Set<String> configuredShims = java.util.concurrent.ConcurrentHashMap.newKeySet();

  private TengriImpl(Map<String, Shim> shims, Shim embedded, java.util.Set<String> embeddedIds,
    boolean configurationLookup) {
    this.shims = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(shims));
    this.embedded = embedded;
    this.configurationLookup = configurationLookup;
    this.embeddedIds = new java.util.LinkedHashSet<>(embeddedIds);
  }

  /**
   * Registers an embedded component after {@code build()} (JE-D1 point 2). The embedded shim sees it from now on.
   *
   * @param component the component
   * @throws TengriInvalidCallException when the component is null
   * @throws TengriException when the component id is already registered (JE-D1 point 3), or when this object has no
   *         embedded shim
   */
  @Override
  public void embeddedComponent(EmbeddedComponent component) {
    if (component == null) {
      throw new TengriInvalidCallException("The embedded component is null");
    }
    EmbeddedComponentRegistry registry = registry();
    synchronized (embeddedIds) {
      if (embeddedIds.contains(component.componentId())) {
        throw new TengriException("The embedded component " + component.componentId() + " is already registered");
      }
      registry.register(component);
      embeddedIds.add(component.componentId());
    }
  }

  /**
   * Removes an embedded component (JE-D1 point 2). The running instances of the component are stopped first, and then the
   * embedded shim no longer has the component. A component id that is not registered is ignored.
   *
   * @param componentId the id of the component
   * @throws TengriInvalidCallException when the component id is null
   * @throws TengriException when this object has no embedded shim, or an instance cannot be stopped
   */
  @Override
  public void removeEmbeddedComponent(String componentId) {
    if (componentId == null) {
      throw new TengriInvalidCallException("The component id is null");
    }
    EmbeddedComponentRegistry registry = registry();
    synchronized (embeddedIds) {
      if (!embeddedIds.contains(componentId)) {
        return;
      }
      try {
        for (InstanceRef instance : embedded.shim().running()) {
          if (instance.component() != null && componentId.equals(instance.component().componentId())) {
            embedded.shim().stop(instance);
          }
        }
      }
      catch (ShimNotConfiguredException | ComponentFailedException | AuthenticationFailedException e) {
        throw new TengriException("The instances of the embedded component " + componentId + " were not stopped", e);
      }
      registry.remove(componentId);
      embeddedIds.remove(componentId);
    }
  }

  private EmbeddedComponentRegistry registry() {
    if (embedded == null) {
      throw new TengriException("This object has no embedded shim: the class " + EMBEDDED_SHIM_CLASS
        + " is not on the class path (add the jar of tengri-java-shim-embedded)");
    }
    return (EmbeddedComponentRegistry) embedded.shim();
  }

  /**
   * @return a new builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Gets the finder of a contract (JH-D6, JH-D14, JH-D20).
   *
   * @param <T> the contract
   * @param componentContract the contract, which carries {@link Contract}
   * @return the finder
   * @throws TengriInvalidCallException when the argument is null, not a contract or has no {@link Contract}
   */
  @Override
  public <T> ComponentFinder<T> finder(Class<T> componentContract) {
    if (componentContract == null) {
      throw new TengriInvalidCallException("The contract is null");
    }
    if (!componentContract.isInterface()) {
      throw new TengriInvalidCallException(componentContract.getName() + " is not a contract");
    }
    Contract annotation = componentContract.getAnnotation(Contract.class);
    if (annotation == null) {
      throw new TengriInvalidCallException(componentContract.getName() + " has no @Contract annotation");
    }
    return new ShimProvider<>(componentContract, annotation.value());
  }

  /**
   * Changes the config of a running instance (JH-D19 point 4). The host checks the config against the entries that
   * {@code describe} gives for the component (JH-D18) and then calls the shim that made the instance.
   *
   * @param instance the instance, named by its instance id alone
   * @param config the new config
   * @throws TengriInvalidCallException when an argument is null
   * @throws TengriException when the config lacks a required entry (the cause is a {@link ConfigInvalidException} that
   *         names it, and the shim is not called), when the instance is not found, or when the shim fails
   */
  private void reconfigureInstance(InstanceRef instance, ComponentConfig config) {
    requireInstance(instance);
    if (config == null) {
      throw new TengriInvalidCallException("The config is null");
    }
    Located located = locate(instance);
    if (located == null) {
      throw new TengriException("The instance " + instance.instanceId() + " is not found");
    }
    try {
      // EO-D25 point 6: a child has no config to rebuild it from, and its component id is not one that describe knows
      for (InstanceRef running : located.shim.shim().running()) {
        if (running.instanceId().equals(located.instance.instanceId()) && running.parentInstanceId() != null) {
          throw new NotRestartableException(instance.instanceId());
        }
      }
      ComponentDescription description = located.shim.shim().describe(located.instance.component());
      ComponentConfig filled = fill(located.instance.component(), description.entries(), config);
      checkConfig(description.entries(), filled.settings());
      located.shim.shim().reconfigure(located.instance, filled);
    }
    catch (ConfigInvalidException e) {
      throw invalid(e);
    }
    catch (InstanceNotFoundException e) {
      throw new TengriException("The instance " + instance.instanceId() + " is not found", e);
    }
    catch (ShimNotConfiguredException | ComponentNotFoundException | ComponentFailedException | NotRestartableException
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
  private void stopInstance(InstanceRef instance) {
    requireInstance(instance);
    Located located = locate(instance);
    if (located == null) {
      return;
    }
    try {
      JavaShim shim = located.shim.shim();
      // EO-D25 point 4, JH-D31 point 4: the children of an instance stop before it, the deepest first
      List<InstanceRef> running = shim.running();
      for (InstanceRef child : descendants(running, located.instance.instanceId())) {
        shim.stop(child);
      }
      shim.stop(located.instance);
    }
    catch (ShimNotConfiguredException | ComponentFailedException | AuthenticationFailedException e) {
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
      List<InstanceRef> running;
      try {
        running = shim.shim().running();
      }
      catch (Exception e) {
        failures.add(new TengriException("The shim " + shim.name() + " cannot list its instances", e));
        running = List.of();
      }
      List<InstanceRef> order = new ArrayList<>();
      for (InstanceRef candidate : running) {
        if (candidate.parentInstanceId() == null) {
          order.addAll(descendants(running, candidate.instanceId()));
          order.add(candidate);
        }
      }
      for (InstanceRef instance : order) {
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
  private static List<InstanceRef> descendants(List<InstanceRef> running, String parentId) {
    List<InstanceRef> result = new ArrayList<>();
    for (InstanceRef candidate : running) {
      if (parentId.equals(candidate.parentInstanceId())) {
        result.addAll(descendants(running, candidate.instanceId()));
        result.add(candidate);
      }
    }
    return result;
  }

  /**
   * Gives the instance of an instance that the host knows (JH-D31 point 2): the object that a finder or a shim
   * handed out, the real object behind it, or a child. It decides whether a component that a method returned is an
   * instance already (EO-D26), and it gives a caller the instance to stop, as a child has no other way to be found.
   *
   * @param component an instance, or null
   * @return its instance, with the instance id of this object (JH-D19 point 3), or empty when the host does not know it
   */
  @Override
  public Optional<InstanceRef> instanceOf(Object component) {
    return knownInstance(component).map(InstanceEntry::ref);
  }

  /**
   * Like {@link #instanceOf(Object)}, with the instance that the host hands out for the instance, which is the
   * proxy of a component that returns instances (JH-D31 point 3). It is public (JH-D34 point 2), because the shims in other
   * modules use it to give a caller the instance itself when a method returns one that is known (EO-D26). A call on the
   * instance of an instance that has stopped raises an {@link IllegalStateException} (JH-D34 point 3).
   *
   * @param component an instance, or null
   * @return the instance and its instance, or empty when the host does not know the object
   */
  @Override
  public Optional<InstanceEntry<Object>> knownInstance(Object component) {
    if (component == null) {
      return Optional.empty();
    }
    Object real = TengriProxy.unwrap(component);
    for (Shim shim : shims.values()) {
      List<InstanceRef> instances;
      try {
        instances = shim.shim().running();
      }
      catch (ShimNotConfiguredException | AuthenticationFailedException e) {
        throw new TengriException("The shim " + shim.name() + " cannot list its instances", e);
      }
      for (InstanceRef instance : instances) {
        try {
          Object object = shim.shim().resolve(instance);
          if (object == component || TengriProxy.unwrap(object) == real) {
            return Optional.of(new InstanceEntry<>(qualify(shim, instance), object));
          }
        }
        catch (InstanceNotFoundException e) {
          // the instance went away since running() was called: it is not known now
        }
      }
    }
    return Optional.empty();
  }
  private static void requireInstance(InstanceRef instance) {
    if (instance == null) {
      throw new TengriInvalidCallException("The instance is null");
    }
  }

  /** An instance as the shim knows it (without the shim name in its id) and the shim that made it. */
  private record Located(Shim shim, InstanceRef instance) {
  }

  private Located locate(InstanceRef instance) {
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
    return new Located(shim, new InstanceRef(id.substring(at + 1), instance.component(), instance.capabilities(), null));
  }

  private static InstanceRef qualify(Shim shim, InstanceRef made) {
    String parent = made.parentInstanceId() == null ? null : shim.name() + NAME_SEPARATOR + made.parentInstanceId();
    return new InstanceRef(shim.name() + NAME_SEPARATOR + made.instanceId(), made.component(), made.capabilities(),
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
   * Fills the entries that a component config leaves without a value from the stores (EO-D19), and gives the config itself
   * when nothing is filled. The config of a ConfigSource component is never looked up (EO-D19 point 4).
   */
  private ComponentConfig fill(ComponentRef component, List<ConfigEntryDescription> entries, ComponentConfig config) {
    if (component == null || CONFIGURATION_INTERFACE_ID.equals(component.contractId())) {
      return config;
    }
    Map<String, String> filled =
      fillSettings(new Requester(RequesterKind.component, component.componentId()), entries, config.settings());
    return filled == config.settings() ? config : new ComponentConfig(filled);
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
    for (ConfigSource store : stores()) {
      Map<String, String> answer;
      try {
        answer = store.lookup(requester, missing);
      }
      catch (RuntimeException e) {
        throw new TengriException("A ConfigSource store failed to look up the entries of the " + requester.kind() + " "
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
    LOG.log(System.Logger.Level.DEBUG, "Filled the entries {0} of the {1} {2} from the ConfigSource stores",
      merged.keySet(), requester.kind(), requester.id());
    Map<String, String> result = new LinkedHashMap<>();
    if (settings != null) {
      result.putAll(settings);
    }
    result.putAll(merged);
    return result;
  }

  /** The running ConfigSource instances, the highest priority first and in the order found for equal priority. */
  private List<ConfigSource> stores() {
    record Found(ConfigSource store, long priority) {
    }
    List<Found> found = new ArrayList<>();
    for (Shim shim : shims.values()) {
      if (!configuredShims.contains(shim.name())) {
        continue;
      }
      List<InstanceRef> instances;
      try {
        instances = shim.shim().running();
      }
      catch (ShimNotConfiguredException | AuthenticationFailedException e) {
        throw new TengriException("The shim " + shim.name() + " cannot list its instances", e);
      }
      for (InstanceRef instance : instances) {
        if (instance.parentInstanceId() != null || instance.component() == null
          || !CONFIGURATION_INTERFACE_ID.equals(instance.component().contractId())) {
          continue;
        }
        CapabilityValue value = instance.capabilities() == null ? null : instance.capabilities().get("priority");
        long priority = value == null || value.number() == null ? 0 : value.number();
        try {
          found.add(new Found(ConfigSource.class.cast(shim.shim().resolve(instance)), priority));
        }
        catch (InstanceNotFoundException e) {
          // the instance went away since running() was called
        }
      }
    }
    // List.sort is stable, so equal priorities stay in the order found
    found.sort((a, b) -> Long.compare(b.priority(), a.priority()));
    List<ConfigSource> result = new ArrayList<>();
    for (Found each : found) {
      result.add(each.store());
    }
    return result;
  }

  private static TengriException invalid(ConfigInvalidException e) {
    return new TengriException("The config is not valid: " + e.entry() + ": " + e.reason(), e);
  }

  /**
   * Turns the capability values of an instance or a component into what {@link CapabilityFilter} compares, with the
   * capability {@code componentId} that the host adds (JH-D24 point 3).
   */
  private static Map<String, Object> plain(Map<String, CapabilityValue> values, String componentId) {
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
    // the host adds componentId after the values, so it is never in an answer (EO-D23 point 3)
    if (componentId != null) {
      result.put("componentId", componentId);
    }
    return result;
  }

  /**
   * Reads the {@code TYPES} of the typed capabilities record that the generator writes beside a contract, named
   * after it with the suffix {@code Capabilities} (JH-D29 point 4, JH-D33 point 2).
   *
   * @return the types, or null when the contract has no such record
   */
  @SuppressWarnings("unchecked")
  private static Map<String, String> capabilityTypes(Class<?> componentContract) {
    try {
      Class<?> record = Class.forName(componentContract.getName() + "Capabilities", false,
        componentContract.getClassLoader());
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
  public static final class Builder implements Tengri.Builder {

    private ShimConfig jarConfig;

    private final Map<String, Shim> fakes = new LinkedHashMap<>();

    private final Map<String, ShimConfig> fakeConfigs = new LinkedHashMap<>();

    private final List<EmbeddedComponent> embeddedComponents = new ArrayList<>();

    private boolean configurationLookup = true;

    private Builder() {
    }

    /**
     * Sets whether the host fills the config entries that a caller left without a value from the {@code ConfigSource}
     * instances (JH-D21 point 2, EO-D19 point 5). It is true by default. With false, the host never queries a store,
     * even when an instance exists.
     *
     * @param enabled true to look the entries up
     * @return this builder
     */
    @Override
    public Builder configurationLookup(boolean enabled) {
      this.configurationLookup = enabled;
      return this;
    }

    /**
     * Registers an embedded component (JE-D1 point 2). Repeatable. {@code build()} hands the components to the embedded shim
     * before it configures the shim. A component id used twice is an error that {@code build()} raises (JE-D1 point 3).
     *
     * @param component the component
     * @return this builder
     * @throws TengriInvalidCallException when the component is null
     */
    @Override
    public Builder embeddedComponent(EmbeddedComponent component) {
      if (component == null) {
        throw new TengriInvalidCallException("The embedded component is null");
      }
      embeddedComponents.add(component);
      return this;
    }

    /**
     * Sets the config of the Tengri JAR shim, whose {@code folder} entry names the folder of the component JARs (JH-D19
     * point 1).
     *
     * @param config the config
     * @return this builder
     * @throws TengriInvalidCallException when the config is null
     */
    @Override
    public Builder jarShimConfig(ShimConfig config) {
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
    Builder shimForTest(String name, JavaShim shim, ShimConfig config) {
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
    @Override
    public Tengri build() {
      Map<String, EmbeddedComponent> byId = new LinkedHashMap<>();
      for (EmbeddedComponent component : embeddedComponents) {
        if (byId.put(component.componentId(), component) != null) {
          throw new TengriException("The embedded component " + component.componentId() + " is registered twice");
        }
      }
      Map<String, Shim> made = new LinkedHashMap<>();
      Map<String, ShimConfig> configs = new LinkedHashMap<>();
      Shim embeddedShim;
      if (fakes.isEmpty()) {
        embeddedShim = loadOptionalShim(!byId.isEmpty());
        if (embeddedShim != null) {
          made.put(EMBEDDED_SHIM_NAME, embeddedShim);
          configs.put(EMBEDDED_SHIM_NAME, new ShimConfig(Map.of()));
        }
        made.put(JAR_SHIM_NAME, new Shim(JAR_SHIM_NAME, loadJarShim()));
        configs.put(JAR_SHIM_NAME, jarConfig == null ? new ShimConfig(Map.of()) : jarConfig);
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
        throw new TengriException("An embedded component is registered, but there is no embedded shim");
      }
      if (embeddedShim != null) {
        if (!(embeddedShim.shim() instanceof EmbeddedComponentRegistry registry)) {
          throw new TengriException("The embedded shim " + embeddedShim.shim().getClass().getName()
            + " must implement EmbeddedComponentRegistry");
        }
        // the components are registered before configShim, so that an auto start sees them (JE-D2 point 2)
        for (EmbeddedComponent component : byId.values()) {
          registry.register(component);
        }
      }
      TengriImpl tengri = new TengriImpl(made, embeddedShim, byId.keySet(), configurationLookup);
      // a shim that needs other components is given the object before configShim (JH-D24 point 1)
      for (Shim shim : made.values()) {
        if (shim.shim() instanceof TengriAware aware) {
          aware.attach(tengri);
        }
      }
      for (Shim shim : made.values()) {
        ShimConfig config = configs.get(shim.name());
        try {
          List<ConfigEntryDescription> entries = shim.shim().describeShim().entries();
          Map<String, String> settings =
            tengri.fillSettings(new Requester(RequesterKind.shim, shim.name()), entries, config.settings());
          ShimConfig filled = settings == config.settings() ? config : new ShimConfig(settings);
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
     * registered no embedded component, the object has no embedded shim; with a registered component that is an error.
     */
    private static Shim loadOptionalShim(boolean required) {
      Class<?> type;
      try {
        type = Class.forName(EMBEDDED_SHIM_CLASS, true, TengriImpl.class.getClassLoader());
      }
      catch (ClassNotFoundException | LinkageError e) {
        if (!required) {
          return null;
        }
        throw new TengriException("The embedded shim is not on the class path: the class " + EMBEDDED_SHIM_CLASS
          + " is not found (add the jar of tengri-java-shim-embedded)", e);
      }
      try {
        return new Shim(EMBEDDED_SHIM_NAME, (JavaShim) type.getDeclaredConstructor().newInstance());
      }
      catch (ReflectiveOperationException | ClassCastException e) {
        throw new TengriException("The embedded shim " + EMBEDDED_SHIM_CLASS
          + " cannot be made: it needs a public constructor with no parameter and must implement JavaShim", e);
      }
    }

    private static JavaShim loadJarShim() {
      Class<?> type;
      try {
        type = Class.forName(JAR_SHIM_CLASS, true, TengriImpl.class.getClassLoader());
      }
      catch (ClassNotFoundException | LinkageError e) {
        throw new TengriException("The Tengri JAR shim is not on the class path: the class " + JAR_SHIM_CLASS
          + " is not found (add the jar of tengri-java-shim-jar)", e);
      }
      try {
        return (JavaShim) type.getDeclaredConstructor().newInstance();
      }
      catch (ReflectiveOperationException | ClassCastException e) {
        throw new TengriException("The Tengri JAR shim " + JAR_SHIM_CLASS
          + " cannot be made: it needs a public constructor with no parameter and must implement JavaShim", e);
      }
    }
  }

  private final class ShimProvider<T> implements ComponentFinder<T> {

    private final Class<T> componentContract;

    private final String contractId;

    /** The capability types of the contract (JH-D33 point 2), or null when the contract has none. */
    private final Map<String, String> types;

    ShimProvider(Class<T> componentContract, String contractId) {
      this.componentContract = componentContract;
      this.contractId = contractId;
      this.types = capabilityTypes(componentContract);
    }

    @Override
    public List<InstanceEntry<T>> find(String filter) {
      return running(parse(filter));
    }

    @Override
    public Optional<InstanceEntry<T>> acquire(String filter, StartPolicy policy) {
      return acquire(filter, policy, new ComponentConfig(Map.of()));
    }

    @Override
    public Optional<InstanceEntry<T>> acquire(String filter, StartPolicy policy, ComponentConfig config) {
      CapabilityFilter parsed = parse(filter);
      if (policy == null || config == null) {
        throw new TengriInvalidCallException("The start policy and the config are required");
      }
      if (policy != StartPolicy.ALWAYS) {
        List<InstanceEntry<T>> running = running(parsed);
        if (!running.isEmpty()) {
          return Optional.of(running.get(0));
        }
      }
      if (policy == StartPolicy.NEVER) {
        return Optional.empty();
      }
      return start(parsed, config);
    }

    @Override
    public void stop(InstanceEntry<T> instance) {
      requireOwn(instance);
      stopInstance(instance.ref());
    }

    @Override
    public void reconfigure(InstanceEntry<T> instance, ComponentConfig config) {
      requireOwn(instance);
      if (config == null) {
        throw new TengriInvalidCallException("The config is null");
      }
      reconfigureInstance(instance.ref(), config);
    }

    @Override
    public Optional<InstanceEntry<T>> instanceOf(Object component) {
      Optional<InstanceEntry<Object>> known = knownInstance(component);
      if (known.isEmpty()) {
        return Optional.empty();
      }
      InstanceEntry<Object> entry = known.get();
      if (!contractId.equals(entry.ref().component().contractId()) || !componentContract.isInstance(entry.instance())) {
        return Optional.empty();
      }
      return Optional.of(new InstanceEntry<>(entry.ref(), componentContract.cast(entry.instance())));
    }

    /** JH-D40 point 3: a null entry, or an instance of another contract, is an invalid call. */
    private void requireOwn(InstanceEntry<T> instance) {
      if (instance == null || instance.ref() == null) {
        throw new TengriInvalidCallException("The instance is null");
      }
      if (instance.ref().component() == null || !contractId.equals(instance.ref().component().contractId())) {
        throw new TengriInvalidCallException("The instance " + instance.ref().instanceId() + " is not an instance of the contract "
          + contractId);
      }
    }

    private CapabilityFilter parse(String filter) {
      // EO-D21 point 1: a null or blank filter matches every component and every instance, and no filter is parsed
      if (filter == null || filter.isBlank()) {
        return CapabilityFilter.matchAll();
      }
      return CapabilityFilter.parse(filter);
    }

    private List<InstanceEntry<T>> running(CapabilityFilter filter) {
      List<InstanceEntry<T>> result = new ArrayList<>();
      for (Shim shim : shims.values()) {
        List<InstanceRef> instances;
        try {
          instances = shim.shim().running();
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          throw new TengriException("The shim " + shim.name() + " cannot list its instances", e);
        }
        for (InstanceRef instance : instances) {
          // EO-D25 point 5: a child is private, so find and get skip it
          if (instance.parentInstanceId() != null || instance.component() == null
            || !contractId.equals(instance.component().contractId())
            || !filter.matches(plain(instance.capabilities(), instance.component().componentId()), types)) {
            continue;
          }
          try {
            Object object = shim.shim().resolve(instance);
            result.add(new InstanceEntry<>(qualify(shim, instance), componentContract.cast(object)));
          }
          catch (InstanceNotFoundException e) {
            // the instance went away since running() was called: it is not running now
          }
        }
      }
      return result;
    }

    /** A component of the contract, with the shim that has it. It is not described yet (EO-D29 point 1). */
    private record Candidate(Shim shim, ComponentRef component) {
    }

    /** Takes the components of the contract once, in the order of the shims and of their components (EO-D29 point 1). */
    private List<Candidate> candidates() {
      List<Candidate> result = new ArrayList<>();
      for (Shim shim : shims.values()) {
        DiscoverResult found;
        try {
          found = shim.shim().discover(null);
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          throw new TengriException("The shim " + shim.name() + " cannot discover its components", e);
        }
        for (ComponentRef component : found.components()) {
          if (contractId.equals(component.contractId())) {
            result.add(new Candidate(shim, component));
          }
        }
      }
      return result;
    }

    private Optional<InstanceEntry<T>> start(CapabilityFilter filter, ComponentConfig config) {
      // EO-D29 point 2: one candidate is described at a time, and the call ends at the first instance that matches
      for (Candidate candidate : candidates()) {
        Shim shim = candidate.shim();
        ComponentRef component = candidate.component();
        try {
          ComponentDescription description;
          try {
            description = shim.shim().describe(component);
          }
          catch (ShimNotConfiguredException | ComponentNotFoundException | AuthenticationFailedException e) {
            throw new TengriException("The component " + component.componentId() + " cannot be described", e);
          }
          if (!filter.matches(plain(description.capabilities(), component.componentId()), types)) {
            continue;
          }
          ComponentConfig filled = fill(component, description.entries(), config);
          checkConfig(description.entries(), filled.settings());
          InstanceRef made = shim.shim().start(component, filled);
          // the own values of the instance are the truth (EO-D24 point 3): a mismatch stops it and tries the next
          if (!filter.matches(plain(made.capabilities(), component.componentId()), types)) {
            shim.shim().stop(made);
            continue;
          }
          Object object = shim.shim().resolve(made);
          return Optional.of(new InstanceEntry<>(qualify(shim, made), componentContract.cast(object)));
        }
        catch (ConfigInvalidException e) {
          throw invalid(e);
        }
        catch (ShimNotConfiguredException | ComponentNotFoundException | ComponentFailedException
          | AuthenticationFailedException | InstanceNotFoundException e) {
          throw new TengriException("The component " + component.componentId() + " did not start", e);
        }
      }
      return Optional.empty();
    }
  }
}
