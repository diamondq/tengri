package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.EmbeddedComponentRegistry;
import com.diamondq.tengri.JavaShim;
import com.diamondq.tengri.ComponentCapabilities;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.TengriHandleControl;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.NotRestartableException;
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
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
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

  /** The faults of the auto starts that failed (JE-D8 point 1), by component id. */
  private final Map<String, Fault> mAutoFaults = new HashMap<>();

  private record Fault(String reason, Throwable cause) {
  }

  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  private long mCounter;

  private volatile Tengri mTengri;

  /** Makes a shim that has no component and is not configured. */
  public EmbeddedShim() {
  }

  @Override
  public void attach(Tengri tengri) {
    mTengri = tengri;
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
    // proxy while a swap waits for it must not wait for that lock. A component that a call takes or gives is turned
    // into the proxy of its instance when the host knows it, and a component that the host does not know fails the
    // call (EO-D36, JH-D49 point 1).
    return TengriProxy.wrap(iface, iface.cast(target), () -> !inst.stopped, TengriProxy.known(() -> mTengri), true);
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
    boolean configured;
    synchronized (mLock) {
      if (mComponents.containsKey(component.componentId()))
        throw new TengriInvalidCallException("The embedded component " + component.componentId() + " is already registered");
      // JE-D9 point 1: an object is held by one registration
      if (component.heldObject() != null) {
        for (EmbeddedComponent other : mComponents.values()) {
          if (other.heldObject() == component.heldObject())
            throw new TengriInvalidCallException("The object of the embedded component " + component.componentId()
              + " is already held by the embedded component " + other.componentId());
        }
      }
      // JE-D8 point 3, ES-D25 point 3: a descriptor that breaks a rule of the capabilities is a fault of the host's code
      String broken = ComponentCapabilities.check(component.componentContract(), component.capabilities());
      if (broken != null)
        throw new TengriInvalidCallException("The embedded component " + component.componentId()
          + " has capabilities that break the contract: " + broken);
      mComponents.put(component.componentId(), component);
      mChanges.add(new Change(++mVersion, ref(component), true));
      configured = mConfigured;
    }
    // JH-D52 point 1: the start of the component runs its code, so it runs outside the lock
    if (configured) autoStart(component);
  }

  @Override
  public void remove(String componentId) {
    List<Instance> gone = new ArrayList<>();
    synchronized (mLock) {
      EmbeddedComponent component = mComponents.get(componentId);
      if (component == null) return;
      unregister(component, gone);
    }
    for (Instance inst : gone)
      finishQuietly(inst);
  }

  /**
   * Takes a component out of the registry and detaches its instances into {@code gone} (JE-D1 point 2). Call it with the
   * lock, and then {@link #finishQuietly} the instances outside it.
   */
  private void unregister(EmbeddedComponent component, List<Instance> gone) {
    String componentId = component.componentId();
    mComponents.remove(componentId);
    mChanges.add(new Change(++mVersion, ref(component), false));
    mAutoStarted.remove(componentId);
    mAutoFaults.remove(componentId);
    for (Instance inst : new ArrayList<>(mInstances.values())) {
      if (inst.component == component) {
        detach(inst);
        gone.add(inst);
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
    List<EmbeddedComponent> all;
    synchronized (mLock) {
      mConfigured = true;
      all = new ArrayList<>(mComponents.values());
    }
    // JH-D52 point 1: the starts run component code, so they run outside the lock
    for (EmbeddedComponent component : all)
      autoStart(component);
  }

  private void configured() {
    if (!mConfigured) throw new ShimNotConfiguredException();
  }

  /** Starts a component with {@code autoStart} once, with an empty config; a failure is a warning (JE-D3 point 4). */
  private void autoStart(EmbeddedComponent component) {
    if (!component.autoStart()) return;
    synchronized (mLock) {
      if (!mAutoStarted.add(component.componentId())) return;
    }
    try {
      startInternal(component, new ComponentConfig(Map.of()));
    }
    catch (ComponentFailedException | ConfigInvalidException | RuntimeException ex) {
      String text = "it did not auto start: " + describe(ex);
      if (isIoFailure(ex)) {
        // JE-D8 point 2: an I/O failure is transient, so the component stays as it is and the next start tries again
        LOG.log(Level.WARNING, "The embedded component " + component.componentId() + " " + text);
        return;
      }
      // JE-D8 point 1: any other failure is a fault of the component: it stays listed, and describe and start raise
      synchronized (mLock) {
        if (mComponents.get(component.componentId()) == component) mAutoFaults.put(component.componentId(), new Fault(text, ex.getCause() != null ? ex.getCause() : ex));
      }
      LOG.log(Level.WARNING, "The embedded component " + component.componentId() + " " + text);
    }
  }

  /** A failure that the shim can tell apart as an I/O failure: an {@link IOException} in the chain of causes. */
  private static boolean isIoFailure(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof IOException || t instanceof UncheckedIOException) return true;
      if (t.getCause() == t) break;
    }
    return false;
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
  public ComponentDescription describe(ComponentRef component) throws ComponentNotFoundException, ComponentFailedException {
    synchronized (mLock) {
      configured();
      EmbeddedComponent found = find(component);
      checkFault(found);
      return new ComponentDescription(ref(found), List.copyOf(found.entries()), new LinkedHashMap<>(found.capabilities()));
    }
  }

  /** JE-D8 point 1: a component whose auto start failed raises the fault. Call it with the lock. */
  private void checkFault(EmbeddedComponent component) throws ComponentFailedException {
    Fault fault = mAutoFaults.get(component.componentId());
    if (fault != null) throw new ComponentFailedException(component.componentId(), fault.reason(), null, fault.cause());
  }

  // ---- instances (JE-D3 points 2 and 3) ----

  private static final class Instance {

    final String id;

    final EmbeddedComponent component;

    ComponentConfig config;

    /** The real instance, which the factory made; null while a restart has closed the old one (a failed one removes the instance, JH-D69). */
    volatile Object target;

    /** The object that the host gets: the stable proxy (JH-D41), which never changes. */
    Object object;

    /** The handle that swaps the object behind the proxy, or null when no proxy could be made. */
    TengriProxy.Handle handle;

    /** Set when the instance is removed; the proxy then raises {@link IllegalStateException}. */
    volatile boolean stopped;

    /** Set while a restart or a reconfigure runs the code of the component. Guarded by the lock of the shim. */
    boolean busy;

    /** The control of the handle of this instance (JH-D51 point 3), or null when no object has needed one. */
    TengriHandleControl control;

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
      return new InstanceRef(id, ref(component), new LinkedHashMap<>(capabilities));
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


  /**
   * Gives an object that implements {@link TengriHandleAware} the handle of its instance (JH-D51 points 2 and 3): it is
   * called on the real object, after the object is made and before {@code start} returns, and again with the same handle
   * after a {@code restart}. The handle is made once, for the first object that needs it.
   *
   * @return the control of the handle of the instance, or null while no object has needed one
   */
  private TengriHandleControl attachHandle(EmbeddedComponent component, Object object, TengriHandleControl existing,
    ComponentConfig config) throws ComponentFailedException {
    String id = component.componentId();
    if (!(TengriProxy.unwrap(object) instanceof TengriHandleAware aware)) return existing;
    TengriHandleControl control = existing;
    if (control == null) {
      Tengri tengri = mTengri;
      if (tengri == null)
        throw new ComponentFailedException(id, "The component needs a handle, and the shim has no Tengri object");
      control = tengri.newHandle();
    }
    // JH-D68: the object reads its dependencies from the config that it is made with
    control.bind(component.entries(), config);
    try {
      aware.attach(control.handle());
    }
    catch (RuntimeException ex) {
      if (existing == null) control.close();
      throw new ComponentFailedException(id, ex.toString());
    }
    return control;
  }

  /** JH-D68: the handle reads the config of the instance again, after a change that did not commit. */
  private static void rebind(Instance inst) {
    if (inst.control != null) inst.control.bind(inst.component.entries(), inst.config);
  }

  /**
   * JE-D9 points 2 and 3: the instance that an object is already behind, other than {@code self}, or null. Call it with
   * the lock.
   */
  private Instance holder(Object object, Instance self) {
    for (Instance other : mInstances.values())
      if (other != self && other.target == object) return other;
    return null;
  }

  /** JE-D10 point 3 of the message: it names the component, the object and the running instance that holds it. */
  private static ComponentFailedException heldBy(EmbeddedComponent component, Object object, Instance other) {
    String reason = "The object is already behind the running instance " + other.id;
    String message = "The component " + component.componentId() + " did not start: its object "
      + object.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(object))
      + " is already behind the running instance " + other.id;
    return new ComponentFailedException(component.componentId(), reason, message, null);
  }

  /** JE-D9 points 2 and 3: refuses an object that is behind another running instance. */
  private void checkNotHeld(EmbeddedComponent component, Object object, Instance self) throws ComponentFailedException {
    synchronized (mLock) {
      Instance other = holder(object, self);
      if (other != null) throw heldBy(component, object, other);
    }
  }

  private static Object construct(EmbeddedComponent component, ComponentConfig config) throws ComponentFailedException {
    Object made;
    try {
      made = component.factory().apply(config);
    }
    catch (RuntimeException | LinkageError ex) {
      throw new ComponentFailedException(component.componentId(), ex.toString(), null, ex);
    }
    if (made == null) throw new ComponentFailedException(component.componentId(), "The factory returned no object");
    return made;
  }

  private Instance startInternal(EmbeddedComponent component, ComponentConfig config)
    throws ComponentFailedException, ConfigInvalidException {
    ComponentConfig cfg = normalize(config);
    validate(component, cfg);
    Object object = construct(component, cfg);
    // JE-D9: the object is not ours to close when another instance holds it
    checkNotHeld(component, object, null);
    Map<String, CapabilityValue> caps;
    TengriHandleControl control = null;
    try {
      // JH-D51 point 2: the object gets its handle before start returns
      control = attachHandle(component, object, null, cfg);
      // EO-D23 point 1: the object answers before start returns
      caps = ComponentCapabilities.ask(component.componentId(), object, component.capabilities());
    }
    catch (ComponentFailedException | RuntimeException ex) {
      closeObject(component, object, component.componentId());
      if (control != null) control.close();
      throw ex;
    }
    Instance inst;
    synchronized (mLock) {
      // the component may have been removed while its code ran
      Instance other = holder(object, null);
      if (other != null) {
        // another start made the same object behind it in the meantime
        if (control != null) control.close();
        throw heldBy(component, object, other);
      }
      if (mComponents.get(component.componentId()) == component) {
        inst = new Instance("i" + (++mCounter), component, cfg, object, caps);
        inst.control = control;
        inst.object = present(inst, object);
        inst.handle = TengriProxy.handle(inst.object).orElse(null);
        mInstances.put(inst.id, inst);
        return inst;
      }
    }
    closeObject(component, object, component.componentId());
    if (control != null) control.close();
    throw new ComponentFailedException(component.componentId(), "The component was removed while it started");
  }

  /**
   * Removes an instance from the shim: its proxy is stopped (JH-D41 point 6). Bookkeeping only: call it with the lock, and
   * then {@link #finish} outside it.
   */
  private void detach(Instance inst) {
    mInstances.remove(inst.id);
    inst.stopped = true;
    if (inst.handle != null) inst.handle.stop();
  }

  /**
   * Detaches an instance as {@code stop} does: the end of the instance of an exported object ends the export, as removing
   * the component does (JE-D10 point 1), and the other instances of it go into {@code others}. Call it with the lock.
   */
  private void detachWithExport(Instance inst, List<Instance> others) {
    detach(inst);
    EmbeddedComponent component = inst.component;
    if (component.heldObject() != null && mComponents.get(component.componentId()) == component)
      unregister(component, others);
  }

  /** Closes the object of a detached instance, which runs component code, so call it without the lock. */
  private void finish(Instance inst) throws ComponentFailedException {
    try {
      closeOrFail(inst.component, inst.target, inst.id);
    }
    finally {
      // JH-D51 point 4: the handle works until the close() of the object has returned, or has failed
      if (inst.control != null) inst.control.close();
    }
  }

  /** Finishes an instance when nobody waits for the failure: it is logged. */
  private void finishQuietly(Instance inst) {
    try {
      finish(inst);
    }
    catch (ComponentFailedException ex) {
      LOG.log(Level.WARNING, "The instance of " + inst.id + " did not close: " + ex.reason());
    }
  }

  /** Marks an instance as busy with a restart or a reconfigure: a second one at the same time fails. Call it with the lock. */
  private static void beginOperation(Instance inst) throws ComponentFailedException {
    if (inst.busy)
      throw new ComponentFailedException(inst.component.componentId(),
        "The instance is being restarted or reconfigured by another call");
    inst.busy = true;
  }

  private void endOperation(Instance inst) {
    synchronized (mLock) {
      inst.busy = false;
    }
  }

  /**
   * Closes a stray object (a failed start or restart), which the component owns
   * (JE-D3 point 2): a failure is logged, because no stop is waiting for it.
   */
  private static void closeObject(EmbeddedComponent component, Object object, String id) {
    try {
      closeOrFail(component, object, id);
    }
    catch (ComponentFailedException ex) {
      LOG.log(Level.WARNING, "The instance of " + id + " did not close: " + ex.reason());
    }
  }

  /** JH-D53 point 3: a close() that throws is a ComponentFailed, and the instance is gone all the same. */
  private static void closeOrFail(EmbeddedComponent component, Object object, String id) throws ComponentFailedException {
    if (component.ownsObject() && object instanceof AutoCloseable c) {
      try {
        c.close();
      }
      catch (Exception ex) {
        throw new ComponentFailedException(id, "close() failed: " + ex);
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
    EmbeddedComponent found;
    synchronized (mLock) {
      configured();
      found = find(component);
      checkFault(found);
    }
    // JH-D52 point 1: the constructor, attach and reported run outside the lock
    return startInternal(found, config).toInstance();
  }

  @Override
  public void stop(InstanceRef instance) throws ComponentFailedException {
    Instance inst;
    List<Instance> others = new ArrayList<>();
    synchronized (mLock) {
      configured();
      inst = instance == null ? null : mInstances.get(instance.instanceId());
      if (inst == null) return;
      detachWithExport(inst, others);
    }
    // JH-D52 point 1: close() of the object runs outside the lock
    try {
      finish(inst);
    }
    finally {
      for (Instance other : others)
        finishQuietly(other);
    }
  }

  @Override
  public void restart(InstanceRef instance)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException {
    Instance inst;
    synchronized (mLock) {
      configured();
      inst = instance(instance);
      beginOperation(inst);
    }
    try {
      restartInstance(inst);
    }
    finally {
      endOperation(inst);
    }
  }

  @Override
  public void reconfigure(InstanceRef instance, ComponentConfig config)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException, ConfigInvalidException {
    Instance inst;
    ComponentConfig cfg;
    synchronized (mLock) {
      configured();
      inst = instance(instance);
      cfg = normalize(config);
      validate(inst.component, cfg);
      beginOperation(inst);
    }
    try {
      if (inst.target instanceof TengriReconfigurable inPlace) reconfigureInPlace(inst, inPlace, cfg);
      else replace(inst, cfg);
    }
    finally {
      endOperation(inst);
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
    // JH-D68: the object reads its dependencies from the new config while it takes it
    if (inst.control != null) inst.control.bind(inst.component.entries(), cfg);
    try {
      object.reconfigure(cfg);
      // EO-D23 point 1: the object answers after a reconfigure
      caps = ComponentCapabilities.ask(inst.component.componentId(), inst.target, inst.component.capabilities());
    }
    catch (ComponentFailedException ex) {
      rebind(inst);
      throw ex;
    }
    catch (Exception ex) {
      rebind(inst);
      throw new ComponentFailedException(inst.component.componentId(), ex.toString());
    }
    synchronized (mLock) {
      inst.config = cfg;
      inst.capabilities = caps;
    }
  }

  /**
   * Makes a new object with the config and swaps it in behind the proxy, and keeps the old object and config when that
   * fails before the swap (JH-D42 point 3, EO-D14 point 4).
   */
  private void replace(Instance inst, ComponentConfig cfg) throws ComponentFailedException {
    Object made = construct(inst.component, cfg);
    checkNotHeld(inst.component, made, inst);
    Map<String, CapabilityValue> caps;
    TengriHandleControl control = inst.control;
    try {
      // JH-D51 point 3: a new object gets the same handle
      control = attachHandle(inst.component, made, inst.control, cfg);
      // EO-D23 point 1: the new object answers after a restart and a reconfigure
      caps = ComponentCapabilities.ask(inst.component.componentId(), made, inst.component.capabilities());
    }
    catch (ComponentFailedException | RuntimeException ex) {
      rebind(inst);
      if (made != inst.target) closeObject(inst.component, made, inst.id);
      if (control != null && inst.control == null) control.close();
      throw ex;
    }
    Object old = inst.target;
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      // JH-D41 point 4: a call that has begun finishes on the old object
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(old);
        rebind(inst);
        if (made != old) closeObject(inst.component, made, inst.id);
        throw new ComponentFailedException(inst.component.componentId(),
          "The running calls did not finish within " + handle.waitLimit());
      }
    }
    boolean gone;
    synchronized (mLock) {
      gone = inst.stopped;
      if (!gone) {
        install(inst, made);
        inst.control = control;
        inst.config = cfg;
        inst.capabilities = caps;
      }
    }
    if (gone) {
      // the instance was stopped while the new object was made, and its stop closed the old object
      rebind(inst);
      if (made != old) closeObject(inst.component, made, inst.id);
      if (control != null && inst.control == null) control.close();
      throw new ComponentFailedException(inst.component.componentId(), "The instance was stopped during the call");
    }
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
   * and the new one is made with the config of the instance, answers {@code reported}, and is installed. A failure after
   * the old object is closed removes the instance as {@code stop} does (JH-D69 point 1), and its proxy raises
   * {@link IllegalStateException}. A failure before the old object is closed (the running calls do not finish in time)
   * keeps the old object and the instance (JH-D69 point 3).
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
      Object built = construct(inst.component, inst.config);
      // JE-D9 point 2: an object that another instance holds is not ours to close, so it is not kept in made
      checkNotHeld(inst.component, built, inst);
      made = built;
      // JH-D51 point 3: the new object gets the same handle
      TengriHandleControl control = attachHandle(inst.component, made, inst.control, inst.config);
      // EO-D23 point 1: the new object answers after a restart
      Map<String, CapabilityValue> caps = ComponentCapabilities.ask(inst.component.componentId(), made,
        inst.component.capabilities());
      boolean gone;
      synchronized (mLock) {
        gone = inst.stopped;
        if (!gone) {
          inst.control = control;
          install(inst, made);
          inst.capabilities = caps;
        }
      }
      // the catch below closes the new object
      if (gone) throw new ComponentFailedException(inst.component.componentId(), "The instance was stopped during the call");
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (made != null && made != old) closeObject(inst.component, made, inst.id);
      removeAfterFailedRestart(inst);
      throw ex;
    }
  }

  /**
   * Removes the instance of a restart that failed after the old object was closed, as {@code stop} does (JH-D69 point 1):
   * it leaves {@code running()}, its proxy is stopped, and its handle and children are closed. An instance that a
   * {@code stop} has removed already is left to that stop.
   */
  private void removeAfterFailedRestart(Instance inst) {
    List<Instance> others = new ArrayList<>();
    synchronized (mLock) {
      if (inst.stopped) return;
      detachWithExport(inst, others);
    }
    // JH-D52 point 1: close() runs outside the lock
    finishQuietly(inst);
    for (Instance other : others)
      finishQuietly(other);
  }

  @Override
  public List<InstanceRef> running() {
    synchronized (mLock) {
      configured();
      List<InstanceRef> result = new ArrayList<>();
      for (Instance inst : mInstances.values())
        result.add(inst.toInstance());
      return result;
    }
  }

  @Override
  public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
    synchronized (mLock) {
      configured();
      return instance(instance).object;
    }
  }

  /** Stops every instance, which closes the objects that the shim owns; the creator of a component owns it (EO-D35 point 3). */
  @Override
  public void close() {
    List<Instance> gone = new ArrayList<>();
    synchronized (mLock) {
      for (Instance inst : new ArrayList<>(mInstances.values())) {
        detach(inst);
        gone.add(inst);
      }
    }
    // JH-D52 point 1: close() of the objects runs outside the lock
    for (Instance inst : gone)
      finishQuietly(inst);
  }
}
