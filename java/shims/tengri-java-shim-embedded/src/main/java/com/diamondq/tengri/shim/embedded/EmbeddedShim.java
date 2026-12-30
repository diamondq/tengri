package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.EmbeddedComponentRegistry;
import com.diamondq.tengri.JavaShim;
import com.diamondq.tengri.ComponentCapabilities;
import com.diamondq.tengri.InstanceChildren;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.NotRestartableException;
import java.util.Optional;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The embedded shim: it serves the components that the host registers in code, as a {@link JavaShim} (JE-D2,
 * JE-D3). The Tengri object registers the components through {@link EmbeddedComponentRegistry} before it calls
 * {@code configShim}.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D22).
 */
public final class EmbeddedShim
  implements JavaShim, EmbeddedComponentRegistry, TengriAware, AutoCloseable {

  private static final Logger LOG = Logger.getLogger(EmbeddedShim.class.getName());

  private static final String SEED_MAGIC = "tengri-embedded-seed-1";

  private final Object mLock = new Object();

  /** The registered components, by component id. */
  private final Map<String, EmbeddedComponent> mComponents = new LinkedHashMap<>();

  /** One registration or removal, in the order it happened (JE-D2 point 3). */
  private record Change(long version, ComponentRef ref, boolean added) {
  }

  private final List<Change> mChanges = new ArrayList<>();

  /** Tells the seeds of this shim from those of another shim object. */
  private final String mEpoch = UUID.randomUUID().toString();

  private long mVersion;

  private boolean mConfigured;

  /** The ids of the components that were auto started (or tried), so that a second {@code configShim} starts none. */
  private final Set<String> mAutoStarted = new HashSet<>();

  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  private long mCounter;

  private volatile Tengri mTengri;

  /** The child instances: the components that a method of a marked component returned (EO-D35, EO-D26, JE-D4 point 2). */
  private final InstanceChildren mChildren = new InstanceChildren(() -> mTengri, this::nextChildId,
    this::childCapabilities);

  /** Makes a shim that has no component and is not configured. */
  public EmbeddedShim() {
  }

  @Override
  public void attach(Tengri tengri) {
    mTengri = tengri;
  }

  private String nextChildId() {
    synchronized (mLock) {
      return "c" + (++mCounter);
    }
  }

  /**
   * The capability values of a new child (EO-D36 point 4): its object answers {@code reported(parentValues)} when it
   * implements {@code TengriCapabilityReporter} (EO-D33, JH-D43). The object is closed when the call fails, because no child is made.
   */
  private Map<String, CapabilityValue> childCapabilities(Object child, Map<String, CapabilityValue> parentValues) {
    try {
      return ComponentCapabilities.ask(child.getClass().getName(), child, parentValues);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (child instanceof AutoCloseable closeable) {
        try {
          closeable.close();
        }
        catch (Exception closeFailure) {
          LOG.log(Level.WARNING, "The child " + child.getClass().getName() + " was not closed: " + closeFailure);
        }
      }
      if (ex instanceof RuntimeException runtime) throw runtime;
      throw new TengriException(ex.getMessage(), ex);
    }
  }

  /**
   * Gives the object that the host gets: the stable proxy of the core API around the real object, for every component
   * contract, marked or not and with an {@code any} or without (JH-D41 point 1, JE-D4 point 1, JH-D35 point 2). It is
   * made once, at {@code start}; {@code restart} and {@code reconfigure} swap the real object behind it (JH-D41 point
   * 2). The real object is given as it is only when no contract of its class has the contract id of the component, so
   * that no proxy can be made.
   */
  private Object present(Instance inst, Object target) {
    Class<?> iface = interfaceOf(inst.component.contractId(), target.getClass());
    if (iface == null) return target;
    return wrap(iface, target, inst);
  }

  private <T> Object wrap(Class<T> iface, Object target, Instance inst) {
    // the instance is alive until it is retired, which does not take the lock of the shim: a call that runs on the
    // proxy while a swap waits for it must not wait for that lock
    return mChildren.wrap(iface, iface.cast(target), () -> inst.stopped ? null : inst.toInstance(), true);
  }

  /** Finds the contract of a class whose {@code @Contract} has the contract id of the component. */
  private static Class<?> interfaceOf(String contractId, Class<?> type) {
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      if (c.isInterface()) {
        Contract a = c.getAnnotation(Contract.class);
        if (a != null && a.value().equals(contractId)) return c;
      }
      for (Class<?> i : c.getInterfaces()) {
        Class<?> found = interfaceOf(contractId, i);
        if (found != null) return found;
      }
    }
    return null;
  }

  // ---- the registry (JE-D2 points 1 and 2) ----

  @Override
  public void register(EmbeddedComponent component) {
    if (component == null) throw new TengriException("The embedded component is null");
    synchronized (mLock) {
      if (mComponents.containsKey(component.componentId()))
        throw new TengriException("The embedded component " + component.componentId() + " is already registered");
      // ES-D25 point 3: a descriptor that breaks a rule of the capabilities is not offered
      String broken = ComponentCapabilities.check(component.componentContract(), component.capabilities());
      if (broken != null) {
        LOG.log(Level.WARNING, "The embedded component " + component.componentId() + " is not offered, its capabilities break "
          + "the contract: " + broken);
        return;
      }
      mComponents.put(component.componentId(), component);
      mChanges.add(new Change(++mVersion, ref(component), true));
      if (mConfigured) autoStart(component);
    }
  }

  @Override
  public void remove(String componentId) {
    synchronized (mLock) {
      EmbeddedComponent component = mComponents.remove(componentId);
      if (component == null) return;
      mChanges.add(new Change(++mVersion, ref(component), false));
      mAutoStarted.remove(componentId);
      for (Instance inst : new ArrayList<>(mInstances.values())) {
        if (inst.component == component) {
          mChildren.stopChildrenOf(inst.id);
          retire(inst);
        }
      }
    }
  }

  private static ComponentRef ref(EmbeddedComponent component) {
    return new ComponentRef(component.componentId(), component.contractId());
  }

  // ---- shim config (JE-D3 point 1) ----

  @Override
  public ShimConfigDescription describeShim() {
    return new ShimConfigDescription(List.of());
  }

  @Override
  public void configShim(ShimConfig config) throws ConfigInvalidException {
    synchronized (mLock) {
      mConfigured = true;
      for (EmbeddedComponent component : new ArrayList<>(mComponents.values()))
        autoStart(component);
    }
  }

  private void configured() {
    if (!mConfigured) throw new ShimNotConfiguredException();
  }

  /** Starts a component with {@code autoStart} once, with an empty config; a failure is a warning (JE-D3 point 4). */
  private void autoStart(EmbeddedComponent component) {
    if (!component.autoStart() || !mAutoStarted.add(component.componentId())) return;
    try {
      startInternal(component, new ComponentConfig(Map.of()));
    }
    catch (ComponentFailedException | ConfigInvalidException | RuntimeException ex) {
      LOG.log(Level.WARNING, "The embedded component " + component.componentId() + " did not auto start: " + describe(ex));
    }
  }

  private static String describe(Exception ex) {
    if (ex instanceof ComponentFailedException pf) return pf.reason();
    if (ex instanceof ConfigInvalidException ci) return ci.entry() + ": " + ci.reason();
    return ex.toString();
  }

  // ---- discover and describe (JE-D2 point 3, JE-D3 point 1) ----

  @Override
  public DiscoverResult discover(String seed) {
    synchronized (mLock) {
      configured();
      String newSeed = SEED_MAGIC + ":" + mEpoch + ":" + mVersion;
      long since = decodeSeed(seed);
      List<ComponentRef> components = new ArrayList<>();
      List<ComponentRef> removed = new ArrayList<>();
      if (since < 0) {
        for (EmbeddedComponent component : mComponents.values())
          components.add(ref(component));
        return new DiscoverResult(newSeed, components, removed, true);
      }
      Map<String, ComponentRef> added = new LinkedHashMap<>();
      Map<String, ComponentRef> gone = new LinkedHashMap<>();
      for (Change change : mChanges) {
        if (change.version() <= since) continue;
        if (change.added()) added.put(change.ref().componentId(), change.ref());
        else {
          added.remove(change.ref().componentId());
          gone.put(change.ref().componentId(), change.ref());
        }
      }
      components.addAll(added.values());
      for (ComponentRef ref : gone.values())
        if (!ref.equals(added.get(ref.componentId()))) removed.add(ref);
      return new DiscoverResult(newSeed, components, removed, false);
    }
  }

  /** Reads a seed; -1 means that it is absent, not a seed of this shim object, or from the future. */
  private long decodeSeed(String seed) {
    if (seed == null || seed.isEmpty()) return -1;
    String[] parts = seed.split(":", -1);
    if (parts.length != 3 || !parts[0].equals(SEED_MAGIC) || !parts[1].equals(mEpoch)) return -1;
    try {
      long version = Long.parseLong(parts[2]);
      return version < 0 || version > mVersion ? -1 : version;
    }
    catch (NumberFormatException ex) {
      return -1;
    }
  }

  private EmbeddedComponent find(ComponentRef ref) throws ComponentNotFoundException {
    if (ref == null) throw new ComponentNotFoundException(null);
    EmbeddedComponent component = mComponents.get(ref.componentId());
    if (component == null || !component.contractId().equals(ref.contractId()))
      throw new ComponentNotFoundException(ref.componentId());
    return component;
  }

  @Override
  public ComponentDescription describe(ComponentRef component) throws ComponentNotFoundException {
    synchronized (mLock) {
      configured();
      EmbeddedComponent found = find(component);
      return new ComponentDescription(ref(found), List.copyOf(found.entries()), new LinkedHashMap<>(found.capabilities()));
    }
  }

  // ---- instances (JE-D3 points 2 and 3) ----

  private static final class Instance {

    final String id;

    final EmbeddedComponent component;

    ComponentConfig config;

    /** The real instance, which the factory made; null after a failed restart (JH-D42 point 4). */
    volatile Object target;

    /** The object that the host gets: the stable proxy (JH-D41), which never changes. */
    Object object;

    /** The handle that swaps the object behind the proxy, or null when no proxy could be made. */
    TengriProxy.Handle handle;

    /** Set when the instance is removed; the proxy then raises {@link IllegalStateException}. */
    volatile boolean stopped;

    /** The capability values of this instance (EO-D23 point 4): the described values, or the answer of the object. */
    volatile Map<String, CapabilityValue> capabilities;

    Instance(String id, EmbeddedComponent component, ComponentConfig config, Object target,
      Map<String, CapabilityValue> capabilities) {
      this.id = id;
      this.component = component;
      this.config = config;
      this.target = target;
      this.object = target;
      this.capabilities = capabilities;
    }

    InstanceRef toInstance() {
      return new InstanceRef(id, ref(component), new LinkedHashMap<>(capabilities), null);
    }
  }

  private static ComponentConfig normalize(ComponentConfig config) {
    return config == null || config.settings() == null ? new ComponentConfig(Map.of()) : config;
  }

  private static void validate(EmbeddedComponent component, ComponentConfig config) throws ConfigInvalidException {
    for (ConfigEntryDescription e : component.entries()) {
      String v = config.settings().get(e.name());
      if (v == null) {
        if (e.required() && e.defaultValue() == null)
          throw new ConfigInvalidException(e.name(), "The entry is required and has no default");
        continue;
      }
      if (e.kind() == ConfigEntryKind.flag && !v.equals("true") && !v.equals("false"))
        throw new ConfigInvalidException(e.name(), "Not true or false: " + v);
      if (e.kind() == ConfigEntryKind.number) {
        try {
          Long.parseLong(v.trim());
        }
        catch (NumberFormatException ex) {
          throw new ConfigInvalidException(e.name(), "Not a whole number: " + v);
        }
      }
    }
  }

  private static Object construct(EmbeddedComponent component, ComponentConfig config) throws ComponentFailedException {
    Object made;
    try {
      made = component.factory().apply(config);
    }
    catch (RuntimeException | LinkageError ex) {
      throw new ComponentFailedException(component.componentId(), ex.toString());
    }
    if (made == null) throw new ComponentFailedException(component.componentId(), "The factory returned no object");
    return made;
  }

  private Instance startInternal(EmbeddedComponent component, ComponentConfig config)
    throws ComponentFailedException, ConfigInvalidException {
    ComponentConfig cfg = normalize(config);
    validate(component, cfg);
    Object object = construct(component, cfg);
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the object answers before start returns
      caps = ComponentCapabilities.ask(component.componentId(), object, component.capabilities());
    }
    catch (ComponentFailedException | RuntimeException ex) {
      closeObject(component, object, component.componentId());
      throw ex;
    }
    Instance inst = new Instance("i" + (++mCounter), component, cfg, object, caps);
    inst.object = present(inst, object);
    inst.handle = TengriProxy.handle(inst.object).orElse(null);
    mInstances.put(inst.id, inst);
    return inst;
  }

  /** Removes an instance: its proxy is stopped (JH-D41 point 6), and its object is closed. Call it with the lock. */
  private void retire(Instance inst) {
    mInstances.remove(inst.id);
    inst.stopped = true;
    if (inst.handle != null) inst.handle.stop();
    closeObject(inst);
  }

  /** Closes the object of an instance when it is an {@link AutoCloseable} and the component owns it (JE-D3 point 2). */
  private static void closeObject(Instance inst) {
    closeObject(inst.component, inst.target, inst.id);
  }

  private static void closeObject(EmbeddedComponent component, Object object, String id) {
    if (component.ownsObject() && object instanceof AutoCloseable c) {
      try {
        c.close();
      }
      catch (Exception ex) {
        LOG.log(Level.WARNING, "The instance of " + id + " did not close: " + ex);
      }
    }
  }

  private Instance instance(InstanceRef instance) throws InstanceNotFoundException {
    Instance inst = instance == null ? null : mInstances.get(instance.instanceId());
    if (inst == null) throw new InstanceNotFoundException(instance == null ? null : instance.instanceId());
    return inst;
  }

  @Override
  public InstanceRef start(ComponentRef component, ComponentConfig config)
    throws ComponentNotFoundException, ComponentFailedException, ConfigInvalidException {
    synchronized (mLock) {
      configured();
      return startInternal(find(component), config).toInstance();
    }
  }

  @Override
  public void stop(InstanceRef instance) {
    synchronized (mLock) {
      configured();
    }
    String id = instance == null ? null : instance.instanceId();
    // EO-D35 point 3: the children of an instance stop first, and a child stops alone
    mChildren.stopChildrenOf(id);
    if (mChildren.stop(id)) return;
    synchronized (mLock) {
      Instance inst = instance == null ? null : mInstances.get(instance.instanceId());
      if (inst == null) return;
      retire(inst);
    }
  }

  @Override
  public void restart(InstanceRef instance)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException {
    // EO-D35 point 2: the shim cannot rebuild a child from a config
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    synchronized (mLock) {
      configured();
      Instance inst = instance(instance);
      restartInstance(inst);
    }
  }

  @Override
  public void reconfigure(InstanceRef instance, ComponentConfig config)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException, ConfigInvalidException {
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    synchronized (mLock) {
      configured();
      Instance inst = instance(instance);
      ComponentConfig cfg = normalize(config);
      validate(inst.component, cfg);
      if (inst.target instanceof TengriReconfigurable inPlace) reconfigureInPlace(inst, inPlace, cfg);
      else replace(inst, cfg);
    }
  }

  /**
   * Gives the config to an object that takes it in place, with no swap and no wait (JH-D42 points 2 and 5). It is a
   * {@link ComponentFailedException} when the method throws or the {@code reported} call fails, and the instance then
   * keeps its old config and values.
   */
  private void reconfigureInPlace(Instance inst, TengriReconfigurable object, ComponentConfig cfg)
    throws ComponentFailedException {
    Map<String, CapabilityValue> caps;
    try {
      object.reconfigure(cfg);
      // EO-D23 point 1: the object answers after a reconfigure
      caps = ComponentCapabilities.ask(inst.component.componentId(), inst.target, inst.component.capabilities());
    }
    catch (ComponentFailedException ex) {
      throw ex;
    }
    catch (Exception ex) {
      throw new ComponentFailedException(inst.component.componentId(), ex.toString());
    }
    // EO-D35 point 3: the object has answered, so the children of the instance stop (deepest first)
    mChildren.stopChildrenOf(inst.id);
    inst.config = cfg;
    inst.capabilities = caps;
  }

  /**
   * Makes a new object with the config and swaps it in behind the proxy, and keeps the old object and config when that
   * fails before the swap (JH-D42 point 3, EO-D14 point 4).
   */
  private void replace(Instance inst, ComponentConfig cfg) throws ComponentFailedException {
    Object made = construct(inst.component, cfg);
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the new object answers after a restart and a reconfigure
      caps = ComponentCapabilities.ask(inst.component.componentId(), made, inst.component.capabilities());
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (made != inst.target) closeObject(inst.component, made, inst.id);
      throw ex;
    }
    Object old = inst.target;
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      // JH-D41 point 4: a call that has begun finishes on the old object
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(old);
        if (made != old) closeObject(inst.component, made, inst.id);
        throw new ComponentFailedException(inst.component.componentId(),
          "The running calls did not finish within " + handle.waitLimit());
      }
    }
    // EO-D35 point 3: the new object is made and answered, so the children of the instance stop (deepest first) before it serves
    mChildren.stopChildrenOf(inst.id);
    install(inst, made);
    inst.config = cfg;
    inst.capabilities = caps;
    // a factory that returns one object gives the same object again: it is not closed under the new instance
    if (old != made) closeObject(inst.component, old, inst.id);
  }

  /** Puts the object of an instance behind its proxy (or, with no proxy, as the object of the host). */
  private void install(Instance inst, Object made) {
    inst.target = made;
    if (inst.handle != null) inst.handle.install(made);
    else inst.object = made;
  }

  /**
   * Restarts an instance (JH-D42 point 4): the proxy is set swapping, the running calls finish, the old object is closed,
   * and the new one is made with the config of the instance, answers {@code reported}, and is installed after the
   * children stop. A failure leaves the instance in {@code running()} with no object, and the proxy raises
   * {@link IllegalStateException}; {@code stop} removes it. A failure before the old object is closed (the running calls
   * do not finish in time) keeps it.
   */
  private void restartInstance(Instance inst) throws ComponentFailedException {
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(inst.target);
        throw new ComponentFailedException(inst.component.componentId(),
          "The running calls did not finish within " + handle.waitLimit());
      }
    }
    Object old = inst.target;
    closeObject(inst.component, old, inst.id);
    inst.target = null;
    Object made = null;
    try {
      made = construct(inst.component, inst.config);
      // EO-D23 point 1: the new object answers after a restart
      Map<String, CapabilityValue> caps = ComponentCapabilities.ask(inst.component.componentId(), made,
        inst.component.capabilities());
      mChildren.stopChildrenOf(inst.id);
      install(inst, made);
      inst.capabilities = caps;
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (made != null && made != old) closeObject(inst.component, made, inst.id);
      if (handle != null) handle.install(null);
      throw ex;
    }
  }

  @Override
  public List<InstanceRef> running() {
    synchronized (mLock) {
      configured();
      List<InstanceRef> result = new ArrayList<>();
      for (Instance inst : mInstances.values())
        result.add(inst.toInstance());
      result.addAll(mChildren.running());
      return result;
    }
  }

  @Override
  public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
    synchronized (mLock) {
      configured();
      Optional<Object> child = mChildren.resolve(instance == null ? null : instance.instanceId());
      if (child.isPresent()) return child.get();
      return instance(instance).object;
    }
  }

  /** Stops every instance, which closes the objects that the shim owns; the children stop first (EO-D35 point 3). */
  @Override
  public void close() {
    mChildren.closeAll();
    synchronized (mLock) {
      for (Instance inst : new ArrayList<>(mInstances.values()))
        retire(inst);
    }
  }
}
