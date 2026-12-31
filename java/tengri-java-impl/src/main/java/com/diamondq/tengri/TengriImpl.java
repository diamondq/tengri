package com.diamondq.tengri;

import com.diamondq.tengri.shim.AuthenticationFailedException;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverFailedException;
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
import com.diamondq.tengri.configsource.ConfigSource;
import com.diamondq.tengri.configsource.Requester;
import com.diamondq.tengri.configsource.RequesterKind;
import java.time.Duration;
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
 * JAR shim by their class names, because this module declares no Maven dependency on a shim (JH-D37),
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

  /** The contract id of the ConfigSource stores (ES-D14), the full id of the contract (ES-D30, JH-D46). */
  static final String CONFIGURATION_INTERFACE_ID = "com.diamondq.tengri.configsource.ConfigSource";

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

  /** Whether the host fills config from the ConfigSource stores (JH-D21 point 2). */
  private final boolean configurationLookup;

  /** The names of the shims that have had {@code configShim}: only they are asked for their instances by a lookup. */
  private final java.util.Set<String> configuredShims = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /** The handle that started each instance, by instance id (EO-D41 point 1). The host's own starts are not in it. */
  private final Map<String, HandleState> startedBy = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * The edges from a component instance to the providers that the host acquired for its declared dependencies
   * (EO-D42 point 3), by the instance id of the consumer, and the instance ids of the providers in the order of the
   * entries. The order of the close (JH-D53) reads them.
   */
  private final Map<String, List<String>> dependencies = new java.util.concurrent.ConcurrentHashMap<>();

  /** The order in which the instances that the host started finished starting, by instance id of the host (JH-D53 point 1). */
  private final Map<String, Long> startOrder = new java.util.concurrent.ConcurrentHashMap<>();

  private final java.util.concurrent.atomic.AtomicLong startCounter = new java.util.concurrent.atomic.AtomicLong();

  /** The handles that are open: their acquire edges are read by the order of the close (JH-D53 point 2). */
  private final java.util.Set<HandleState> openHandles = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /** The handles that the current thread made while a shim starts an instance, so that the host learns their owner. */
  private final ThreadLocal<List<HandleState>> handlesMade = new ThreadLocal<>();

  /** The ids of the instances that were handed over: any holder may stop and reconfigure them (EO-D41 point 2). */
  private final java.util.Set<String> handedOver = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /** The one limit of the two waits (JH-D57 point 2): the start of another caller, and a call on a swapping proxy. */
  private final Duration waitLimit;

  /** The state of the starts in progress, by contract id (EO-D40 point 2, JH-D52 point 2). Its monitor guards it. */
  private final Map<String, ContractState> contractStates = new java.util.concurrent.ConcurrentHashMap<>();

  /** The starts in progress that the current thread asked for, in order: the call chain of EO-D40 point 4. */
  private final ThreadLocal<List<Reservation>> chain = ThreadLocal.withInitial(ArrayList::new);

  /** The listener of the host (JH-D59 point 2): the one of the builder, or the logging one, and it never throws. */
  private final TengriListener listener;

  /** The listener when the builder sets none (JH-D54 point 2): {@code startFailed} is an error, {@code unreadable} a warning. */
  private static final TengriListener LOGGING_LISTENER = new TengriListener() {

    @Override
    public void startFailed(String componentId, Throwable error) {
      LOG.log(System.Logger.Level.ERROR, "The component " + componentId + " did not start, and the next candidate was tried",
        error);
    }

    @Override
    public void unreadable(String source, Throwable error) {
      LOG.log(System.Logger.Level.WARNING, "The source " + source + " cannot be read now and will be read again", error);
    }
  };

  /** Hands each report to a listener and logs an error that it throws (JH-D59 point 3). */
  private record SafeListener(TengriListener delegate) implements TengriListener {

    @Override
    public void startFailed(String componentId, Throwable error) {
      try {
        delegate.startFailed(componentId, error);
      }
      catch (Throwable thrown) {
        LOG.log(System.Logger.Level.ERROR, "The listener threw from startFailed", thrown);
      }
    }

    @Override
    public void unreadable(String source, Throwable error) {
      try {
        delegate.unreadable(source, error);
      }
      catch (Throwable thrown) {
        LOG.log(System.Logger.Level.ERROR, "The listener threw from unreadable", thrown);
      }
    }
  }

  @Override
  public TengriListener listener() {
    return listener;
  }

  private TengriImpl(Map<String, Shim> shims, Shim embedded,
    boolean configurationLookup, Duration waitLimit, TengriListener listener) {
    this.listener = new SafeListener(listener == null ? LOGGING_LISTENER : listener);
    this.shims = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(shims));
    this.embedded = embedded;
    this.configurationLookup = configurationLookup;
    this.waitLimit = waitLimit;
  }

  /**
   * An instance that is starting (EO-D40 point 2): reserved before its code runs, with the handle and the thread that
   * asked (JH-D52 point 2). It is not listed by {@code find} and not handed out before its start returns. {@code done} and
   * {@code failure} are guarded by the monitor of its {@link ContractState}.
   */
  private static String describe(ClassLoader loader) {
    return loader == null ? "the bootstrap loader" : loader.getClass().getName() + "@" + Integer.toHexString(
      System.identityHashCode(loader));
  }

  /** JH-D55 point 3: a result that is not an instance of the contract class of the caller. */
  private static final class ContractMismatchException extends TengriException {

    private static final long serialVersionUID = 1L;

    ContractMismatchException(String message) {
      super(message);
    }
  }

  private static final class Reservation {

    final String shimName;

    final String componentId;

    final Thread thread = Thread.currentThread();

    /** The handle that asked, or null for the host itself. */
    final HandleState owner;

    /** The descriptor values of the component, which decide whether another caller's filter waits for it. */
    final Map<String, Object> described;

    boolean done;

    Throwable failure;

    Reservation(String shimName, String componentId, HandleState owner, Map<String, Object> described) {
      this.shimName = shimName;
      this.componentId = componentId;
      this.owner = owner;
      this.described = described;
    }

    String label() {
      return shimName + NAME_SEPARATOR + componentId;
    }
  }

  /** The reservations of one contract. */
  private static final class ContractState {

    final List<Reservation> reservations = new ArrayList<>();
  }

  /**
   * Resolves an instance of a shim, and gives the proxy that a shim made the wait limit of the builder (JH-D57 point 2).
   */
  private Object resolveWithLimit(Shim shim, InstanceRef instance) throws InstanceNotFoundException {
    Object object = shim.shim().resolve(instance);
    TengriProxy.handle(object).ifPresent(handle -> handle.waitLimit(waitLimit));
    return object;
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
    // JH-D52 point 1: register may auto start the component, so no lock of this object is held. The shim is the only
    // record of the registrations: it refuses a taken id by itself, and the stop of the instance of an exported object
    // removes the component there (JE-D10), so this object keeps no list of ids that could go stale.
    registry.register(component);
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
    // JH-D52 point 1: stop closes component code, so it runs outside the lock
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
    return finderFor(componentContract, null);
  }

  private <T> ComponentFinder<T> finderFor(Class<T> componentContract, HandleState owner) {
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
    return new ShimProvider<>(componentContract, annotation.value(), owner);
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
    List<String> providers = new ArrayList<>();
    List<String> startedProviders = new ArrayList<>();
    boolean reconfigured = false;
    try {
      ComponentDescription description = located.shim.shim().describe(located.instance.component());
      ComponentConfig filled = fill(located.instance.component(), description.entries(), config);
      // EO-D51 point 3: a declared dependency that the new config leaves out is filled as a start does (EO-D42 point 1)
      filled = fillDependencies(description.entries(), filled, providers, startedProviders);
      checkConfig(description.entries(), filled.settings());
      located.shim.shim().reconfigure(located.instance, filled);
      if (providers.isEmpty()) {
        dependencies.remove(instance.instanceId());
      }
      else {
        dependencies.put(instance.instanceId(), List.copyOf(providers));
      }
      reconfigured = true;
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
    finally {
      if (!reconfigured) {
        // EO-D51 point 3: the instance keeps its old object and config, and the providers that this call started stop
        stopProviders(startedProviders, null);
      }
    }
  }

  /**
   * Restarts an instance through the shim that made it (EO-D44, JH-D66 point 3). The host passes no config, fills no
   * entry and acquires or starts no provider (JH-D71): the shim holds the config of the instance.
   *
   * @param instance the instance, named by its instance id alone
   * @throws TengriInvalidCallException when the instance is null
   * @throws TengriException when the instance is not found, or when the shim fails (the cause is the error of the shim)
   */
  private void restartInstance(InstanceRef instance) {
    requireInstance(instance);
    Located located = locate(instance);
    if (located == null) {
      throw new TengriException("The instance " + instance.instanceId() + " is not found");
    }
    try {
      located.shim.shim().restart(located.instance);
    }
    catch (InstanceNotFoundException e) {
      forget(instance.instanceId());
      throw new TengriException("The instance " + instance.instanceId() + " is not found", e);
    }
    catch (ComponentFailedException e) {
      // JH-D69 point 1: a restart that failed after the old object closed removed the instance
      if (locate(instance) == null) {
        forget(instance.instanceId());
      }
      throw new TengriException("The instance " + instance.instanceId() + " was not restarted", e);
    }
    catch (ShimNotConfiguredException | NotRestartableException | AuthenticationFailedException | ConfigInvalidException e) {
      throw new TengriException("The instance " + instance.instanceId() + " was not restarted", e);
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
      // EO-D35 point 3, JH-D49 point 2: no other instance stops with it
      located.shim.shim().stop(located.instance);
    }
    catch (ShimNotConfiguredException | ComponentFailedException | AuthenticationFailedException e) {
      throw new TengriException("The instance " + instance.instanceId() + " was not stopped", e);
    }
    finally {
      forget(instance.instanceId());
    }
  }

  /** The record of who started an instance ends with the instance (EO-D41). */
  private void forget(String instanceId) {
    if (instanceId != null) {
      startedBy.remove(instanceId);
      handedOver.remove(instanceId);
      dependencies.remove(instanceId);
      startOrder.remove(instanceId);
    }
  }

  /**
   * The providers that the host acquired for the declared dependencies of an instance, as instance ids of the host
   * (EO-D42 point 3).
   *
   * @param instanceId the instance id of the consumer
   * @return the instance ids of the providers, empty when it has none
   */
  List<String> providersOf(String instanceId) {
    List<String> result = dependencies.get(instanceId);
    return result == null ? List.of() : List.copyOf(result);
  }

  /** The result of an acquire: the instance, and whether this call started it (EO-D51 point 2). */
  private record Acquired<T>(Optional<InstanceEntry<T>> entry, boolean started) {
  }

  /**
   * The state of one handle (JH-D51): it works until its control is closed, and then every call raises an
   * {@link IllegalStateException} (JH-D51 point 4, EO-D34 point 4).
   */
  private final class HandleState implements TengriHandle {

    private volatile boolean ended;

    /** The instance id of the instance that holds this handle, once its start has returned (JH-D53 point 2). */
    private volatile String ownerId;

    /** The instance ids of the providers that this handle acquired, also the ones that already ran (JH-D53 point 1). */
    private final java.util.Set<String> acquired = java.util.concurrent.ConcurrentHashMap.newKeySet();

    void live() {
      if (ended) {
        throw new IllegalStateException("The handle of this instance is closed: its close() has returned");
      }
    }

    @Override
    public <T> ComponentFinder<T> finder(Class<T> componentContract) {
      live();
      return finderFor(componentContract, this);
    }

    @Override
    public void handOver(Object instance) {
      live();
      if (instance == null) {
        throw new TengriInvalidCallException("The instance is null");
      }
      Optional<InstanceEntry<Object>> known = knownInstance(instance);
      if (known.isEmpty()) {
        throw new TengriInvalidCallException("The host does not know this instance");
      }
      String id = known.get().ref().instanceId();
      if (startedBy.get(id) != this) {
        throw new TengriInvalidCallException("The instance " + id + " was not started by this handle (EO-D41 point 2)");
      }
      handedOver.add(id);
    }

    /** The entries of the instance, which the shim gives (JH-D68). */
    private volatile List<ConfigEntryDescription> entries = List.of();

    /** What the config gave for one valued {@code instance} entry: the value, and the proxy or null when it was gone. */
    private record Resolved(String value, Object proxy) {
    }

    /** The valued {@code instance} entries of the bound config, by name (JH-D70 point 1). */
    private volatile Map<String, Resolved> resolved = Map.of();

    void bind(List<ConfigEntryDescription> newEntries, ComponentConfig newConfig) {
      List<ConfigEntryDescription> boundEntries = newEntries == null ? List.of() : List.copyOf(newEntries);
      ComponentConfig boundConfig = newConfig == null ? new ComponentConfig(Map.of()) : newConfig;
      Map<String, String> settings = boundConfig.settings() == null ? Map.of() : boundConfig.settings();
      Map<String, Resolved> found = new java.util.HashMap<>();
      for (ConfigEntryDescription each : boundEntries) {
        if (each.kind() != ConfigEntryKind.instance) {
          continue;
        }
        String value = settings.get(each.name());
        if (value == null) {
          value = each.defaultValue();
        }
        if (value != null) {
          Optional<InstanceEntry<Object>> provider = instanceById(value);
          found.put(each.name(), new Resolved(value, provider.isEmpty() ? null : provider.get().instance()));
        }
      }
      entries = boundEntries;
      resolved = Map.copyOf(found);
    }

    @Override
    public <T> T dependency(String entry, Class<T> contract) {
      live();
      if (entry == null || contract == null) {
        throw new TengriInvalidCallException("The entry or the contract is null");
      }
      ConfigEntryDescription described = null;
      for (ConfigEntryDescription each : entries) {
        if (entry.equals(each.name())) {
          described = each;
          break;
        }
      }
      if (described == null || described.kind() != ConfigEntryKind.instance) {
        throw new TengriInvalidCallException("The entry " + entry + " is not an instance entry of this component");
      }
      Contract annotation = contract.isInterface() ? contract.getAnnotation(Contract.class) : null;
      if (annotation == null || !annotation.value().equals(described.contractId())) {
        throw new TengriInvalidCallException(contract.getName() + " is not the contract " + described.contractId()
          + " of the entry " + entry);
      }
      Resolved bound = resolved.get(entry);
      if (bound == null) {
        return null;
      }
      String value = bound.value();
      Object proxy = bound.proxy();
      if (proxy == null) {
        throw new IllegalStateException("The instance " + value + " of the entry " + entry + " is gone");
      }
      if (!contract.isInstance(proxy)) {
        throw new ContractMismatchException("The instance " + value + " of the contract " + described.contractId()
          + " is not an instance of " + contract.getName() + " (loader " + describe(contract.getClassLoader())
          + "). A contract that components share is a class of the host class path (JH-D55 point 1)");
      }
      return contract.cast(proxy);
    }

    /** EO-D41 point 1: an instance that this handle started, or one that was handed over. */
    boolean controls(String instanceId) {
      return startedBy.get(instanceId) == this || handedOver.contains(instanceId);
    }
  }

  /**
   * Makes the handle of a new component instance (JH-D51 point 1).
   *
   * @return the control of a new handle
   */
  @Override
  public TengriHandleControl newHandle() {
    HandleState state = new HandleState();
    openHandles.add(state);
    List<HandleState> during = handlesMade.get();
    if (during != null) {
      during.add(state);
    }
    return new TengriHandleControl() {

      @Override
      public TengriHandle handle() {
        return state;
      }

      @Override
      public void bind(List<ConfigEntryDescription> entries, ComponentConfig config) {
        state.bind(entries, config);
      }

      @Override
      public void close() {
        state.ended = true;
        openHandles.remove(state);
      }
    };
  }

  /**
   * Orders the instances for the close (JH-D53 points 1 and 2): a consumer before the providers that it acquired through
   * its handle or was given in config. The reverse of the order in which the instances finished starting breaks the
   * ties; an instance that the host did not start counts as started before all the others. When only cycles are left,
   * the next one in that reverse order goes first.
   */
  private List<Located> closeOrder(List<Located> all) {
    // the reverse of the start across all shims: the later start comes first, and the order of listing breaks the rest
    List<Located> pending = new ArrayList<>(all);
    java.util.Collections.reverse(pending);
    pending.sort(java.util.Comparator.comparingLong((Located l) -> startOrder.getOrDefault(qualify(l.shim, l.instance).instanceId(), 0L))
      .reversed());
    // providers by consumer
    Map<String, java.util.Set<String>> providers = new java.util.HashMap<>();
    for (Map.Entry<String, List<String>> edge : dependencies.entrySet()) {
      providers.computeIfAbsent(edge.getKey(), k -> new java.util.HashSet<>()).addAll(edge.getValue());
    }
    for (HandleState handle : openHandles) {
      String consumer = handle.ownerId;
      if (consumer != null) {
        providers.computeIfAbsent(consumer, k -> new java.util.HashSet<>()).addAll(handle.acquired);
      }
    }
    List<Located> result = new ArrayList<>();
    while (!pending.isEmpty()) {
      Located next = null;
      for (Located candidate : pending) {
        String id = qualify(candidate.shim, candidate.instance).instanceId();
        boolean consumed = false;
        for (Located other : pending) {
          if (other != candidate && providers.getOrDefault(qualify(other.shim, other.instance).instanceId(),
            java.util.Set.of()).contains(id)) {
            consumed = true;
            break;
          }
        }
        if (!consumed) {
          next = candidate;
          break;
        }
      }
      if (next == null) {
        next = pending.get(0);
      }
      pending.remove(next);
      result.add(next);
    }
    return result;
  }

  /**
   * Closes the host (JH-D34 point 1): stops every running instance of every shim (EO-D35 point 3), and then closes each shim that is {@link AutoCloseable}. An instance that fails to stop does not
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
    // JH-D53 point 1: the consumers stop before their providers, across all shims
    List<Located> all = new ArrayList<>();
    for (Shim shim : shims.values()) {
      try {
        for (InstanceRef instance : shim.shim().running()) {
          all.add(new Located(shim, instance));
        }
      }
      catch (Exception e) {
        failures.add(new TengriException("The shim " + shim.name() + " cannot list its instances", e));
      }
    }
    for (Located each : closeOrder(all)) {
      try {
        each.shim.shim().stop(each.instance);
      }
      catch (Exception e) {
        failures.add(new TengriException("The instance " + each.shim.name() + NAME_SEPARATOR
          + each.instance.instanceId() + " was not stopped", e));
      }
    }
    for (Shim shim : shims.values()) {
      if (shim.shim() instanceof AutoCloseable closeable) {
        try {
          closeable.close();
        }
        catch (Exception e) {
          failures.add(new TengriException("The shim " + shim.name() + " did not close", e));
        }
      }
    }
    startedBy.clear();
    handedOver.clear();
    dependencies.clear();
    startOrder.clear();
    openHandles.clear();
    if (!failures.isEmpty()) {
      TengriException result = new TengriException("The host did not close cleanly: " + failures.size() + " failure"
        + (failures.size() == 1 ? "" : "s"), failures.get(0));
      for (int i = 1; i < failures.size(); i++) {
        result.addSuppressed(failures.get(i));
      }
      throw result;
    }
  }

  /**
   * Gives the instance of an instance that the host knows (JH-D31 point 2): the object that a finder or a shim
   * handed out, or the real object behind it. It decides whether a component that crosses a proxy is an instance that the
   * host knows (EO-D34 point 3, EO-D36 point 1), and it gives a caller the instance to stop.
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
   * proxy of the instance (EO-D34 point 2). It is public (JH-D34 point 2), because the shims in other
   * modules use it to hand over the proxy of a known instance (EO-D34 point 3, JH-D49 point 1). A call on the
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
    // JE-D6 point 2: instances of an exported object share one real object, so the proxy that the caller holds wins over
    // the first instance with the same real object
    InstanceEntry<Object> sameReal = null;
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
          Object object = resolveWithLimit(shim, instance);
          if (object == component) {
            return Optional.of(new InstanceEntry<>(qualify(shim, instance), object));
          }
          if (sameReal == null && TengriProxy.unwrap(object) == real) {
            sameReal = new InstanceEntry<>(qualify(shim, instance), object);
          }
        }
        catch (InstanceNotFoundException e) {
          // the instance went away since running() was called: it is not known now
        }
      }
    }
    return Optional.ofNullable(sameReal);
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
    // an operation names an instance by its id alone (EO-D17 point 3), so the values that a caller passes are ignored
    return new Located(shim, new InstanceRef(id.substring(at + 1), instance.component(), instance.capabilities()));
  }

  private static InstanceRef qualify(Shim shim, InstanceRef made) {
    return new InstanceRef(shim.name() + NAME_SEPARATOR + made.instanceId(), made.component(), made.capabilities());
  }

  /**
   * Gives a running instance by its instance id, the id of the host (JH-D19 point 3): the instance and its proxy.
   *
   * @param instanceId the instance id, or null
   * @return the instance and its proxy, or empty when no running instance has that id
   */
  @Override
  public Optional<InstanceEntry<Object>> instanceById(String instanceId) {
    if (instanceId == null) {
      return Optional.empty();
    }
    Located located = locate(new InstanceRef(instanceId, null, Map.of()));
    if (located == null) {
      return Optional.empty();
    }
    try {
      for (InstanceRef running : located.shim.shim().running()) {
        if (running.instanceId().equals(located.instance.instanceId())) {
          return Optional.of(new InstanceEntry<>(qualify(located.shim, running), resolveWithLimit(located.shim, running)));
        }
      }
    }
    catch (ShimNotConfiguredException | AuthenticationFailedException e) {
      throw new TengriException("The shim " + located.shim.name() + " cannot list its instances", e);
    }
    catch (InstanceNotFoundException e) {
      // the instance went away since running() was called: it is not running now
    }
    return Optional.empty();
  }

  /**
   * Checks a config against config entries (JH-D18 point 2): an entry that is required, has no default and has no
   * value is an error. An entry of kind {@code instance} that has a value (or a default) must name a running instance of
   * its contract, and the entry must give the contract (ES-D36 points 1 and 2); the shim then hands the component the
   * proxy of that instance (EO-D34 point 1).
   */
  void checkConfig(List<ConfigEntryDescription> entries, Map<String, String> settings) throws ConfigInvalidException {
    if (entries == null) {
      return;
    }
    for (ConfigEntryDescription entry : entries) {
      String value = settings == null ? null : settings.get(entry.name());
      if (entry.required() && entry.defaultValue() == null && value == null) {
        throw new ConfigInvalidException(entry.name(), "The required entry " + entry.name() + " has no value");
      }
      if (entry.kind() == ConfigEntryKind.instance) {
        checkInstanceEntry(entry, value == null ? entry.defaultValue() : value);
      }
      else if (value != null) {
        checkKind(entry, value);
      }
    }
  }

  /** The decimal of ES-D38 point 2: an optional sign, digits and an optional decimal point, with no exponent. */
  private static final java.util.regex.Pattern DECIMAL = java.util.regex.Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)");

  /** EO-D43 point 1: a value reads as the kind of its entry, or the host raises ConfigInvalid that names the entry. */
  private static void checkKind(ConfigEntryDescription entry, String value) throws ConfigInvalidException {
    switch (entry.kind()) {
      case flag -> {
        if (!value.equals("true") && !value.equals("false"))
          throw new ConfigInvalidException(entry.name(), "Not true or false: " + value);
      }
      case number -> {
        try {
          Long.parseLong(value.trim());
        }
        catch (NumberFormatException ex) {
          throw new ConfigInvalidException(entry.name(), "Not a whole number: " + value);
        }
      }
      case decimal -> {
        try {
          if (!DECIMAL.matcher(value).matches()) throw new NumberFormatException();
          new java.math.BigDecimal(value);
        }
        catch (NumberFormatException ex) {
          throw new ConfigInvalidException(entry.name(), "Not a decimal number: " + value);
        }
      }
      case texts -> {
        try {
          ConfigTexts.decode(value);
        }
        catch (TengriInvalidCallException ex) {
          throw new ConfigInvalidException(entry.name(), "Not a list of texts: " + ex.getMessage());
        }
      }
      default -> {
      }
    }
  }

  /** ES-D36 points 1 and 2: the value of an entry of kind instance is the id of a running instance of its contract. */
  private void checkInstanceEntry(ConfigEntryDescription entry, String value) throws ConfigInvalidException {
    if (entry.contractId() == null || entry.contractId().isBlank()) {
      throw new ConfigInvalidException(entry.name(), "The entry " + entry.name()
        + " is of kind instance and does not give the contract id of the instance");
    }
    if (value == null) {
      return;
    }
    Optional<InstanceEntry<Object>> found = instanceById(value);
    if (found.isEmpty()) {
      throw new ConfigInvalidException(entry.name(),
        "The value " + value + " of the entry " + entry.name() + " is not a running instance");
    }
    if (found.get().ref().component() == null || !entry.contractId().equals(found.get().ref().component().contractId())) {
      throw new ConfigInvalidException(entry.name(), "The instance " + value + " of the entry " + entry.name()
        + " is not an instance of the contract " + entry.contractId());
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
    List<ConfigEntryDescription> missing = new ArrayList<>();
    for (ConfigEntryDescription entry : entries) {
      if (settings == null || settings.get(entry.name()) == null) {
        missing.add(entry);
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
      for (ConfigEntryDescription entry : missing) {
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

  /**
   * Fills the declared dependencies of a component before it starts (EO-D42 point 1): an entry of kind {@code instance}
   * that has a {@code filter} and no value, from the caller, a store or a default, gets the proxy of an instance of its
   * contract that matches the filter. The host acquires it with {@code IF_NONE}, or {@code ALWAYS} when {@code shared} is
   * false, so a provider starts before its consumer. A value of the caller wins, and an entry with no filter stays as
   * ES-D36 says.
   *
   * @param providers receives the instance ids of the providers that were acquired, in the order of the entries
   * @return the config itself when nothing is filled
   * @throws ConfigInvalidException for a provider that is missing, which names the entry (EO-D42 point 2)
   * @throws TengriException for a provider that fails to start, with the failures of EO-D39, and for a cycle (EO-D40)
   */
  private ComponentConfig fillDependencies(List<ConfigEntryDescription> entries, ComponentConfig config,
    List<String> providers, List<String> started) throws ConfigInvalidException {
    if (entries == null) {
      return config;
    }
    Map<String, String> result = null;
    for (ConfigEntryDescription entry : entries) {
      if (entry.kind() != ConfigEntryKind.instance || entry.filter() == null || entry.filter().isBlank()) {
        continue;
      }
      if (config.settings() != null && config.settings().get(entry.name()) != null || entry.defaultValue() != null) {
        continue;
      }
      if (entry.contractId() == null || entry.contractId().isBlank()) {
        throw new ConfigInvalidException(entry.name(), "The entry " + entry.name()
          + " is of kind instance and does not give the contract id of the instance");
      }
      StartPolicy policy = entry.shared() == null || entry.shared() ? StartPolicy.IF_NONE : StartPolicy.ALWAYS;
      Acquired<Object> acquired;
      try {
        acquired = new ShimProvider<>(Object.class, entry.contractId(), null).acquireTracked(entry.filter(), policy,
          new ComponentConfig(Map.of()));
      }
      catch (TengriInvalidCallException e) {
        throw new ConfigInvalidException(entry.name(), "The filter " + entry.filter() + " of the entry " + entry.name()
          + " is not valid: " + e.getMessage());
      }
      Optional<InstanceEntry<Object>> provider = acquired.entry();
      if (provider.isEmpty()) {
        throw new ConfigInvalidException(entry.name(), "No component of the contract " + entry.contractId()
          + " matches the filter " + entry.filter() + " of the entry " + entry.name());
      }
      if (result == null) {
        result = new LinkedHashMap<>();
        if (config.settings() != null) {
          result.putAll(config.settings());
        }
      }
      result.put(entry.name(), provider.get().ref().instanceId());
      String providerId = provider.get().ref().instanceId();
      providers.add(providerId);
      // EO-D51 point 2: a provider that this call started is the one that a failure stops; one that already ran stays
      if (acquired.started()) {
        started.add(providerId);
      }
    }
    return result == null ? config : new ComponentConfig(result);
  }

  /**
   * Stops the providers that a failed start or reconfigure started (EO-D51 points 2 and 3), the last started first, as the
   * creator stops what it made (EO-D35). A provider that fails to stop is added as suppressed to the failure.
   */
  private void stopProviders(List<String> started, Throwable failure) {
    for (int i = started.size() - 1; i >= 0; i--) {
      try {
        stopInstance(new InstanceRef(started.get(i), null, Map.of()));
      }
      catch (RuntimeException e) {
        if (failure != null) {
          failure.addSuppressed(e);
        }
        else {
          LOG.log(System.Logger.Level.WARNING, "A provider that a start made did not stop: " + started.get(i), e);
        }
      }
    }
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
        if (instance.component() == null || !CONFIGURATION_INTERFACE_ID.equals(instance.component().contractId())) {
          continue;
        }
        CapabilityValue value = instance.capabilities() == null ? null : instance.capabilities().get("priority");
        long priority = value == null || value.number() == null ? 0 : value.number();
        try {
          found.add(new Found(ConfigSource.class.cast(resolveWithLimit(shim, instance)), priority));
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
   * after it with the suffix {@code Capabilities} (JH-D43 point 2, JH-D33 point 2).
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

    private final List<TengriImpl> built = new ArrayList<>();

    private boolean configurationLookup = true;

    private Duration waitLimit = TengriProxy.DEFAULT_WAIT_LIMIT;

    private TengriListener listener;

    private Builder() {
    }

    /**
     * Sets the listener of what the host passes over (JH-D54, JH-D59 point 1).
     *
     * @param listener the listener
     * @return this builder
     * @throws TengriInvalidCallException when the listener is null
     */
    @Override
    public Builder listener(TengriListener listener) {
      if (listener == null) {
        throw new TengriInvalidCallException("The listener is null");
      }
      this.listener = listener;
      return this;
    }

    /**
     * Sets the one limit of the two waits (JH-D57): the wait of {@code IF_NONE} for the start of another caller (EO-D40
     * point 3) and the wait of a call on a swapping proxy (JH-D41 point 5). It is 5 seconds when not called.
     *
     * @param limit the limit
     * @return this builder
     * @throws TengriInvalidCallException when the limit is null or negative
     */
    @Override
    public Builder waitLimit(Duration limit) {
      if (limit == null || limit.isNegative()) {
        throw new TengriInvalidCallException("The wait limit must not be null or negative");
      }
      this.waitLimit = limit;
      return this;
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
     * Registers the component and returns the export that withdraws it, before or after {@code build()} (JE-D7 point 2).
     *
     * @param component the component
     * @return the export
     * @throws TengriInvalidCallException when the component is null, or its id is already registered with this builder
     */
    @Override
    public synchronized TengriExport exportComponent(EmbeddedComponent component) {
      if (component == null) {
        throw new TengriInvalidCallException("The embedded component is null");
      }
      String id = component.componentId();
      for (EmbeddedComponent other : embeddedComponents) {
        if (other.componentId().equals(id)) {
          throw new TengriInvalidCallException("The embedded component " + id + " is registered twice");
        }
        // JE-D9 point 1: an object is held by one registration
        if (component.heldObject() != null && other.heldObject() == component.heldObject()) {
          throw new TengriInvalidCallException("The object of the embedded component " + id
            + " is already held by the embedded component " + other.componentId());
        }
      }
      embeddedComponents.add(component);
      return new TengriExport(id, () -> {
        List<TengriImpl> targets;
        synchronized (this) {
          embeddedComponents.remove(component);
          targets = new ArrayList<>(built);
        }
        for (TengriImpl tengri : targets) {
          try {
            tengri.removeEmbeddedComponent(id);
          }
          catch (TengriException e) {
            // already withdrawn from this object, or the object is closed
          }
        }
      });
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
      TengriImpl tengri = new TengriImpl(made, embeddedShim, configurationLookup, waitLimit, listener);
      synchronized (this) {
        built.add(tengri);
      }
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
          tengri.checkConfig(entries, filled.settings());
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

    /** The handle whose finder this is, or null for the finder of the host (JH-D51 point 4). */
    private final HandleState owner;

    ShimProvider(Class<T> componentContract, String contractId, HandleState owner) {
      this.owner = owner;
      this.componentContract = componentContract;
      this.contractId = contractId;
      this.types = capabilityTypes(componentContract);
    }

    @Override
    public List<InstanceEntry<T>> find(String filter) {
      live();
      return running(parse(filter));
    }

    @Override
    public Optional<InstanceEntry<T>> acquire(String filter, StartPolicy policy) {
      live();
      return acquire(filter, policy, new ComponentConfig(Map.of()));
    }

    @Override
    public Optional<InstanceEntry<T>> acquire(String filter, StartPolicy policy, ComponentConfig config) {
      Optional<InstanceEntry<T>> result = acquireTracked(filter, policy, config).entry();
      if (owner != null && result.isPresent()) {
        // JH-D53 point 2: the edge from the instance of the handle to the provider, also one that already ran
        owner.acquired.add(result.get().ref().instanceId());
      }
      return result;
    }

    /** An acquire that also says whether this call started the instance, so a failure can stop what it made (EO-D51). */
    private Acquired<T> acquireTracked(String filter, StartPolicy policy, ComponentConfig config) {
      live();
      CapabilityFilter parsed = parse(filter);
      if (policy == null || config == null) {
        throw new TengriInvalidCallException("The start policy and the config are required");
      }
      if (policy != StartPolicy.ALWAYS) {
        List<InstanceEntry<T>> running = running(parsed);
        if (!running.isEmpty()) {
          return new Acquired<>(Optional.of(running.get(0)), false);
        }
      }
      if (policy == StartPolicy.NEVER) {
        return new Acquired<>(Optional.empty(), false);
      }
      return start(parsed, config, policy == StartPolicy.IF_NONE);
    }

    @Override
    public void stop(InstanceEntry<T> instance) {
      live();
      requireOwn(instance);
      checkControl(instance.ref());
      stopInstance(instance.ref());
    }

    @Override
    public void reconfigure(InstanceEntry<T> instance, ComponentConfig config) {
      live();
      requireOwn(instance);
      if (config == null) {
        throw new TengriInvalidCallException("The config is null");
      }
      checkControl(instance.ref());
      reconfigureInstance(instance.ref(), config);
    }

    @Override
    public void restart(InstanceEntry<T> instance) {
      live();
      requireOwn(instance);
      checkControl(instance.ref());
      restartInstance(instance.ref());
    }

    @Override
    public List<ComponentEntry> components(String filter) {
      live();
      CapabilityFilter parsed = parse(filter);
      List<ComponentEntry> result = new ArrayList<>();
      // EO-D46 point 4: a component that cannot be described is left out and reported, as acquire passes it over
      List<TengriException> passedOver = new ArrayList<>();
      List<String> passedOverIds = new ArrayList<>();
      for (Candidate candidate : candidates()) {
        ComponentRef component = candidate.component();
        ComponentDescription description;
        try {
          description = candidate.shim().shim().describe(component);
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          throw new TengriException("The component " + component.componentId() + " cannot be described", e);
        }
        catch (ComponentNotFoundException | ComponentFailedException e) {
          passedOver.add(new TengriException("The component " + component.componentId() + " cannot be described", e));
          passedOverIds.add(component.componentId());
          continue;
        }
        catch (TengriException e) {
          passedOver.add(e);
          passedOverIds.add(component.componentId());
          continue;
        }
        // EO-D46 point 2: the filter is applied to the described values, as acquire applies it
        if (parsed.matches(plain(description.capabilities(), component.componentId()), types)) {
          result.add(new ComponentEntry(component, description));
        }
      }
      report(passedOver, passedOverIds);
      return result;
    }

    @Override
    public Optional<InstanceEntry<T>> instanceOf(Object component) {
      live();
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

    /**
     * JH-D55 point 3: the result of a shim is an instance of the class that the caller passed, or the call raises a
     * {@link TengriException} that names the contract and the two loaders, not a raw {@code ClassCastException}.
     */
    private T resultOf(Object object, InstanceRef ref) {
      if (componentContract.isInstance(object)) {
        return componentContract.cast(object);
      }
      Class<?> actual = object == null ? null : object.getClass();
      throw new ContractMismatchException("The instance " + ref.instanceId() + " of the contract " + contractId
        + " is not an instance of " + componentContract.getName() + " (loader " + describe(componentContract.getClassLoader())
        + "): it is " + (actual == null ? "null" : actual.getName() + " (loader " + describe(actual.getClassLoader()) + ")")
        + ". A contract that components share is a class of the host class path (JH-D55 point 1)");
    }

    private void live() {
      if (owner != null) {
        owner.live();
      }
    }

    /**
     * EO-D41 point 1: the finder of a handle controls an instance that the handle started, or one that was handed over,
     * and raises {@link TengriInvalidCallException} for any other instance that runs, one that the host started
     * included. The finder of the host controls every instance. An instance that is gone passes, so that a {@code stop}
     * of it raises no error (EO-D14 point 4).
     */
    private void checkControl(InstanceRef ref) {
      if (owner == null || owner.controls(ref.instanceId()) || instanceById(ref.instanceId()).isEmpty()) {
        return;
      }
      throw new TengriInvalidCallException("The instance " + ref.instanceId()
        + " was not started by this handle and was not handed over (EO-D41 point 1)");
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
          if (instance.component() == null || !contractId.equals(instance.component().contractId())
            || !filter.matches(plain(instance.capabilities(), instance.component().componentId()), types)) {
            continue;
          }
          try {
            Object object = resolveWithLimit(shim, instance);
            result.add(new InstanceEntry<>(qualify(shim, instance), resultOf(object, instance)));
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
        catch (ShimNotConfiguredException | AuthenticationFailedException | DiscoverFailedException e) {
          throw new TengriException("The shim " + shim.name() + " cannot discover its components", e);
        }
        // EO-D39 point 1: within a shim, the components follow the order of their ids
        List<ComponentRef> ordered = new ArrayList<>(found.components());
        ordered.sort(java.util.Comparator.comparing(ComponentRef::componentId));
        for (ComponentRef component : ordered) {
          if (contractId.equals(component.contractId())) {
            result.add(new Candidate(shim, component));
          }
        }
      }
      return result;
    }

    /**
     * Reserves the start of a candidate (EO-D40 points 1, 2 and 4), with the check of the running instances in one step
     * for {@code IF_NONE}. No lock is held after it returns, so none is held while the code of the component runs
     * (JH-D52 point 1).
     *
     * @return the running instance that {@code IF_NONE} found, or empty when the start is reserved
     * @throws TengriException for a cycle (the chain is named), for a wait that passed the limit, and for the failure of
     *         the start that another caller was making
     */
    private Optional<InstanceEntry<T>> reserve(Reservation reservation, CapabilityFilter filter, boolean ifNone) {
      ContractState state = contractStates.computeIfAbsent(contractId, key -> new ContractState());
      long deadline = System.nanoTime() + waitLimit.toNanos();
      synchronized (state) {
        while (true) {
          if (ifNone) {
            List<InstanceEntry<T>> found = running(filter);
            if (!found.isEmpty()) {
              return Optional.of(found.get(0));
            }
          }
          // EO-D40 point 4: the same call chain is starting this component, and it asks for it again
          List<Reservation> mine = chain.get();
          for (int i = 0; i < mine.size(); i++) {
            if (mine.get(i).label().equals(reservation.label())) {
              StringBuilder names = new StringBuilder();
              for (Reservation each : mine.subList(i, mine.size())) {
                names.append(each.label()).append(" -> ");
              }
              names.append(reservation.label());
              throw new TengriException("The component " + reservation.label() + " is a cycle: " + names
                + " (a component cannot ask for itself in its own start, directly or through others)");
            }
          }
          Reservation other = null;
          if (ifNone) {
            for (Reservation each : state.reservations) {
              if (each.thread != reservation.thread && !each.done && filter.matches(each.described, types)) {
                other = each;
                break;
              }
            }
          }
          if (other == null) {
            state.reservations.add(reservation);
            mine.add(reservation);
            return Optional.empty();
          }
          // EO-D40 point 3: another caller's start is in progress, so wait for it, up to the limit
          try {
            long remaining = deadline - System.nanoTime();
            while (!other.done && remaining > 0) {
              java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(state, remaining);
              remaining = deadline - System.nanoTime();
            }
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TengriException("The wait for the start of " + other.label() + " was interrupted", e);
          }
          if (!other.done) {
            throw new TengriException("The start of " + other.label() + " by another caller did not finish within "
              + waitLimit);
          }
          if (other.failure != null) {
            throw new TengriException("The start of " + other.label() + " by another caller failed", other.failure);
          }
          // the start has finished: look again, and the instance is running now
        }
      }
    }

    /** Ends a reservation, with the failure of its start or none, and wakes the callers that wait for it. */
    private void release(Reservation reservation, Throwable failure) {
      ContractState state = contractStates.get(contractId);
      synchronized (state) {
        reservation.done = true;
        reservation.failure = failure;
        state.reservations.remove(reservation);
        state.notifyAll();
      }
      List<Reservation> mine = chain.get();
      mine.remove(reservation);
      if (mine.isEmpty()) {
        chain.remove();
      }
    }

    private Acquired<T> start(CapabilityFilter filter, ComponentConfig config, boolean ifNone) {
      // EO-D39 point 3: the failures that were passed over, in the order of the candidates
      List<TengriException> passedOver = new ArrayList<>();
      List<String> passedOverIds = new ArrayList<>();
      // EO-D29 point 2: one candidate is described at a time, and the call ends at the first instance that matches
      for (Candidate candidate : candidates()) {
        Shim shim = candidate.shim();
        ComponentRef component = candidate.component();
        try {
          ComponentDescription description;
          try {
            description = shim.shim().describe(component);
          }
          catch (ComponentNotFoundException e) {
            throw new TengriException("The component " + component.componentId() + " cannot be described", e);
          }
          Map<String, Object> described = plain(description.capabilities(), component.componentId());
          if (!filter.matches(described, types)) {
            continue;
          }
          Reservation reservation = new Reservation(shim.name(), component.componentId(), owner, described);
          Optional<InstanceEntry<T>> existing = reserve(reservation, filter, ifNone);
          if (existing.isPresent()) {
            report(passedOver, passedOverIds);
            return new Acquired<>(existing, false);
          }
          Optional<InstanceEntry<T>> started;
          try {
            started = startReserved(shim, component, description, filter, config);
          }
          catch (Throwable failure) {
            release(reservation, failure);
            throw failure;
          }
          release(reservation, null);
          if (started.isEmpty()) {
            continue;
          }
          report(passedOver, passedOverIds);
          return new Acquired<>(started, true);
        }
        catch (ConfigInvalidException e) {
          // EO-D39 point 4: the next candidate would refuse the same config
          throw invalid(e);
        }
        catch (ShimNotConfiguredException | AuthenticationFailedException e) {
          // EO-D39 point 4: a shim that is not configured, or fails to authenticate, fails the call
          throw new TengriException("The component " + component.componentId() + " did not start", e);
        }
        catch (TengriInvalidCallException | ContractMismatchException e) {
          throw e;
        }
        catch (ComponentNotFoundException | ComponentFailedException | InstanceNotFoundException e) {
          passedOver.add(new TengriException("The component " + component.componentId() + " did not start", e));
          passedOverIds.add(component.componentId());
        }
        catch (TengriException e) {
          // a description that failed, a cycle, or a wait that failed (EO-D39 point 2)
          passedOver.add(e);
          passedOverIds.add(component.componentId());
        }
      }
      if (!passedOver.isEmpty()) {
        TengriException result = new TengriException("No component of the contract " + contractId + " started: "
          + passedOver.size() + " failure" + (passedOver.size() == 1 ? "" : "s"), passedOver.get(0));
        for (int i = 1; i < passedOver.size(); i++) {
          result.addSuppressed(passedOver.get(i));
        }
        throw result;
      }
      return new Acquired<>(Optional.empty(), false);
    }

    /** Reports each failure that the call passed over to the listener (EO-D39 point 3, JH-D54 point 1). */
    private void report(List<TengriException> passedOver, List<String> ids) {
      for (int i = 0; i < passedOver.size(); i++) {
        listener.startFailed(ids.get(i), passedOver.get(i));
      }
    }

    /** Starts a reserved candidate. The result is empty when the values of the new instance do not match the filter. */
    private Optional<InstanceEntry<T>> startReserved(Shim shim, ComponentRef component, ComponentDescription description,
      CapabilityFilter filter, ComponentConfig config) throws ConfigInvalidException, ShimNotConfiguredException,
      ComponentNotFoundException, ComponentFailedException, AuthenticationFailedException, InstanceNotFoundException {
      ComponentConfig filled = fill(component, description.entries(), config);
      // EO-D42 point 1: a declared dependency is acquired, so it starts before the component does
      List<String> providers = new ArrayList<>();
      // EO-D51 point 2: the providers that this start made, which a failure of the start stops
      List<String> startedProviders = new ArrayList<>();
      try {
        filled = fillDependencies(description.entries(), filled, providers, startedProviders);
        checkConfig(description.entries(), filled.settings());
        Optional<InstanceEntry<T>> result = startFilled(shim, component, filter, filled, providers);
        if (result.isEmpty()) {
          stopProviders(startedProviders, null);
        }
        return result;
      }
      catch (Exception e) {
        stopProviders(startedProviders, e);
        throw e;
      }
    }

    private Optional<InstanceEntry<T>> startFilled(Shim shim, ComponentRef component, CapabilityFilter filter,
      ComponentConfig filled, List<String> providers) throws ConfigInvalidException, ShimNotConfiguredException, ComponentNotFoundException,
      ComponentFailedException, AuthenticationFailedException, InstanceNotFoundException {
      List<HandleState> previousHandles = handlesMade.get();
      List<HandleState> madeHandles = new ArrayList<>();
      handlesMade.set(madeHandles);
      boolean finished = false;
      try {
        Optional<InstanceEntry<T>> result = startMade(shim, component, filter, filled, providers, previousHandles,
          madeHandles);
        finished = result.isPresent();
        return result;
      }
      finally {
        if (!finished) {
          // a start that did not give an instance leaves no handle open (EO-D51)
          for (HandleState handle : madeHandles) {
            handle.ended = true;
            openHandles.remove(handle);
          }
        }
      }
    }

    private Optional<InstanceEntry<T>> startMade(Shim shim, ComponentRef component, CapabilityFilter filter,
      ComponentConfig filled, List<String> providers, List<HandleState> previousHandles, List<HandleState> madeHandles)
      throws ConfigInvalidException, ShimNotConfiguredException, ComponentNotFoundException, ComponentFailedException,
      AuthenticationFailedException, InstanceNotFoundException {
      InstanceRef made;
      try {
        made = shim.shim().start(component, filled);
      }
      finally {
        if (previousHandles == null) {
          handlesMade.remove();
        }
        else {
          handlesMade.set(previousHandles);
        }
      }
      // the own values of the instance are the truth (EO-D24 point 3): a mismatch stops it and tries the next
      if (!filter.matches(plain(made.capabilities(), component.componentId()), types)) {
        shim.shim().stop(made);
        return Optional.empty();
      }
      Object object = resolveWithLimit(shim, made);
      InstanceRef qualified = qualify(shim, made);
      T typed;
      try {
        typed = resultOf(object, made);
      }
      catch (ContractMismatchException e) {
        // EO-D51 point 1: an instance that the check of JH-D55 refuses is stopped, and is not left in running()
        try {
          stopInstance(qualified);
        }
        catch (RuntimeException stopFailure) {
          e.addSuppressed(stopFailure);
        }
        throw e;
      }
      startOrder.put(qualified.instanceId(), startCounter.incrementAndGet());
      for (HandleState handle : madeHandles) {
        handle.ownerId = qualified.instanceId();
      }
      if (!providers.isEmpty()) {
        // EO-D42 point 3: the edge from the component to its providers, for the order of the close (JH-D53)
        dependencies.put(qualified.instanceId(), List.copyOf(providers));
      }
      if (owner != null) {
        // EO-D41 point 1: the handle records what it starts
        startedBy.put(qualified.instanceId(), owner);
      }
      return Optional.of(new InstanceEntry<>(qualified, typed));
    }
  }
}
