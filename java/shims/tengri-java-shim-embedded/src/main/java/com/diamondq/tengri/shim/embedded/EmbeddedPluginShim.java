package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.EmbeddedPluginRegistry;
import com.diamondq.tengri.JavaPluginShim;
import com.diamondq.tengri.PluginCapabilities;
import com.diamondq.tengri.PluginChildren;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.NotRestartableException;
import java.util.Optional;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.CapabilityValue;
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
import com.diamondq.tengri.shim.PluginShimConfigDescription;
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
 * The embedded shim: it serves the plugins that the host registers in code, as a {@link JavaPluginShim} (JE-D2,
 * JE-D3). The Tengri object registers the plugins through {@link EmbeddedPluginRegistry} before it calls
 * {@code configShim}.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D22).
 */
public final class EmbeddedPluginShim
  implements JavaPluginShim, EmbeddedPluginRegistry, TengriAware, AutoCloseable {

  private static final Logger LOG = Logger.getLogger(EmbeddedPluginShim.class.getName());

  private static final String SEED_MAGIC = "tengri-embedded-seed-1";

  private final Object mLock = new Object();

  /** The registered plugins, by plugin id. */
  private final Map<String, EmbeddedPlugin> mPlugins = new LinkedHashMap<>();

  /** One registration or removal, in the order it happened (JE-D2 point 3). */
  private record Change(long version, PluginRef ref, boolean added) {
  }

  private final List<Change> mChanges = new ArrayList<>();

  /** Tells the seeds of this shim from those of another shim object. */
  private final String mEpoch = UUID.randomUUID().toString();

  private long mVersion;

  private boolean mConfigured;

  /** The ids of the plugins that were auto started (or tried), so that a second {@code configShim} starts none. */
  private final Set<String> mAutoStarted = new HashSet<>();

  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  private long mCounter;

  private volatile Tengri mTengri;

  /** The child instances: the plugins that a method of a marked plugin returned (EO-D25, EO-D26, JE-D4 point 2). */
  private final PluginChildren mChildren = new PluginChildren(() -> mTengri, this::nextChildId,
    this::childCapabilities);

  /** Makes a shim that has no plugin and is not configured. */
  public EmbeddedPluginShim() {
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
   * The capability values of a new child (EO-D25 point 3): its object answers {@code capabilities(parentValues)} when its
   * interface has {@code instanceCapabilities}. The object is closed when the call fails, because no child is made.
   */
  private Map<String, CapabilityValue> childCapabilities(Object child, Map<String, CapabilityValue> parentValues) {
    try {
      return PluginCapabilities.ask(child.getClass().getName(), child, parentValues);
    }
    catch (PluginFailedException | RuntimeException ex) {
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
   * Gives the object that the host gets: the stable proxy of the core API around the real object, for every plugin
   * interface, marked or not and with an {@code any} or without (JH-D41 point 1, JE-D4 point 1, JH-D35 point 2). It is
   * made once, at {@code start}; {@code restart} and {@code reconfigure} swap the real object behind it (JH-D41 point
   * 2). The real object is given as it is only when no interface of its class has the interface id of the plugin, so
   * that no proxy can be made.
   */
  private Object present(Instance inst, Object target) {
    Class<?> iface = interfaceOf(inst.plugin.interfaceId(), target.getClass());
    if (iface == null) return target;
    return wrap(iface, target, inst);
  }

  private <T> Object wrap(Class<T> iface, Object target, Instance inst) {
    // the instance is alive until it is retired, which does not take the lock of the shim: a call that runs on the
    // proxy while a swap waits for it must not wait for that lock
    return mChildren.wrap(iface, iface.cast(target), () -> inst.stopped ? null : inst.toInstance(), true);
  }

  /** Finds the interface of a class whose {@code @TengriInterface} has the interface id of the plugin. */
  private static Class<?> interfaceOf(String interfaceId, Class<?> type) {
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      if (c.isInterface()) {
        TengriInterface a = c.getAnnotation(TengriInterface.class);
        if (a != null && a.value().equals(interfaceId)) return c;
      }
      for (Class<?> i : c.getInterfaces()) {
        Class<?> found = interfaceOf(interfaceId, i);
        if (found != null) return found;
      }
    }
    return null;
  }

  // ---- the registry (JE-D2 points 1 and 2) ----

  @Override
  public void register(EmbeddedPlugin plugin) {
    if (plugin == null) throw new TengriException("The embedded plugin is null");
    synchronized (mLock) {
      if (mPlugins.containsKey(plugin.pluginId()))
        throw new TengriException("The embedded plugin " + plugin.pluginId() + " is already registered");
      // ES-D25 point 3: a descriptor that breaks a rule of the capabilities is not offered
      String broken = PluginCapabilities.check(plugin.pluginInterface(), plugin.capabilities());
      if (broken != null) {
        LOG.log(Level.WARNING, "The embedded plugin " + plugin.pluginId() + " is not offered, its capabilities break "
          + "the interface: " + broken);
        return;
      }
      mPlugins.put(plugin.pluginId(), plugin);
      mChanges.add(new Change(++mVersion, ref(plugin), true));
      if (mConfigured) autoStart(plugin);
    }
  }

  @Override
  public void remove(String pluginId) {
    synchronized (mLock) {
      EmbeddedPlugin plugin = mPlugins.remove(pluginId);
      if (plugin == null) return;
      mChanges.add(new Change(++mVersion, ref(plugin), false));
      mAutoStarted.remove(pluginId);
      for (Instance inst : new ArrayList<>(mInstances.values())) {
        if (inst.plugin == plugin) {
          mChildren.stopChildrenOf(inst.id);
          retire(inst);
        }
      }
    }
  }

  private static PluginRef ref(EmbeddedPlugin plugin) {
    return new PluginRef(plugin.pluginId(), plugin.interfaceId());
  }

  // ---- shim config (JE-D3 point 1) ----

  @Override
  public PluginShimConfigDescription describeShim() {
    return new PluginShimConfigDescription(List.of());
  }

  @Override
  public void configShim(PluginShimConfig config) throws ConfigInvalidException {
    synchronized (mLock) {
      mConfigured = true;
      for (EmbeddedPlugin plugin : new ArrayList<>(mPlugins.values()))
        autoStart(plugin);
    }
  }

  private void configured() {
    if (!mConfigured) throw new ShimNotConfiguredException();
  }

  /** Starts a plugin with {@code autoStart} once, with an empty config; a failure is a warning (JE-D3 point 4). */
  private void autoStart(EmbeddedPlugin plugin) {
    if (!plugin.autoStart() || !mAutoStarted.add(plugin.pluginId())) return;
    try {
      startInternal(plugin, new PluginConfig(Map.of()));
    }
    catch (PluginFailedException | ConfigInvalidException | RuntimeException ex) {
      LOG.log(Level.WARNING, "The embedded plugin " + plugin.pluginId() + " did not auto start: " + describe(ex));
    }
  }

  private static String describe(Exception ex) {
    if (ex instanceof PluginFailedException pf) return pf.reason();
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
      List<PluginRef> plugins = new ArrayList<>();
      List<PluginRef> removed = new ArrayList<>();
      if (since < 0) {
        for (EmbeddedPlugin plugin : mPlugins.values())
          plugins.add(ref(plugin));
        return new DiscoverResult(newSeed, plugins, removed, true);
      }
      Map<String, PluginRef> added = new LinkedHashMap<>();
      Map<String, PluginRef> gone = new LinkedHashMap<>();
      for (Change change : mChanges) {
        if (change.version() <= since) continue;
        if (change.added()) added.put(change.ref().pluginId(), change.ref());
        else {
          added.remove(change.ref().pluginId());
          gone.put(change.ref().pluginId(), change.ref());
        }
      }
      plugins.addAll(added.values());
      for (PluginRef ref : gone.values())
        if (!ref.equals(added.get(ref.pluginId()))) removed.add(ref);
      return new DiscoverResult(newSeed, plugins, removed, false);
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

  private EmbeddedPlugin find(PluginRef ref) throws PluginNotFoundException {
    if (ref == null) throw new PluginNotFoundException(null);
    EmbeddedPlugin plugin = mPlugins.get(ref.pluginId());
    if (plugin == null || !plugin.interfaceId().equals(ref.interfaceId()))
      throw new PluginNotFoundException(ref.pluginId());
    return plugin;
  }

  @Override
  public PluginDescription describe(PluginRef plugin) throws PluginNotFoundException {
    synchronized (mLock) {
      configured();
      EmbeddedPlugin found = find(plugin);
      return new PluginDescription(ref(found), List.copyOf(found.entries()), new LinkedHashMap<>(found.capabilities()));
    }
  }

  // ---- instances (JE-D3 points 2 and 3) ----

  private static final class Instance {

    final String id;

    final EmbeddedPlugin plugin;

    PluginConfig config;

    /** The real plugin object, which the factory made; null after a failed restart (JH-D42 point 4). */
    volatile Object target;

    /** The object that the host gets: the stable proxy (JH-D41), which never changes. */
    Object object;

    /** The handle that swaps the object behind the proxy, or null when no proxy could be made. */
    TengriProxy.Handle handle;

    /** Set when the instance is removed; the proxy then raises {@link IllegalStateException}. */
    volatile boolean stopped;

    /** The capability values of this instance (EO-D23 point 4): the described values, or the answer of the object. */
    volatile Map<String, CapabilityValue> capabilities;

    Instance(String id, EmbeddedPlugin plugin, PluginConfig config, Object target,
      Map<String, CapabilityValue> capabilities) {
      this.id = id;
      this.plugin = plugin;
      this.config = config;
      this.target = target;
      this.object = target;
      this.capabilities = capabilities;
    }

    PluginInstance toInstance() {
      return new PluginInstance(id, ref(plugin), new LinkedHashMap<>(capabilities), null);
    }
  }

  private static PluginConfig normalize(PluginConfig config) {
    return config == null || config.settings() == null ? new PluginConfig(Map.of()) : config;
  }

  private static void validate(EmbeddedPlugin plugin, PluginConfig config) throws ConfigInvalidException {
    for (ConfigEntryDescription e : plugin.entries()) {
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

  private static Object construct(EmbeddedPlugin plugin, PluginConfig config) throws PluginFailedException {
    Object made;
    try {
      made = plugin.factory().apply(config);
    }
    catch (RuntimeException | LinkageError ex) {
      throw new PluginFailedException(plugin.pluginId(), ex.toString());
    }
    if (made == null) throw new PluginFailedException(plugin.pluginId(), "The factory returned no object");
    return made;
  }

  private Instance startInternal(EmbeddedPlugin plugin, PluginConfig config)
    throws PluginFailedException, ConfigInvalidException {
    PluginConfig cfg = normalize(config);
    validate(plugin, cfg);
    Object object = construct(plugin, cfg);
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the object answers before start returns
      caps = PluginCapabilities.ask(plugin.pluginId(), object, plugin.capabilities());
    }
    catch (PluginFailedException | RuntimeException ex) {
      closeObject(plugin, object, plugin.pluginId());
      throw ex;
    }
    Instance inst = new Instance("i" + (++mCounter), plugin, cfg, object, caps);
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

  /** Closes the object of an instance when it is an {@link AutoCloseable} and the plugin owns it (JE-D3 point 2). */
  private static void closeObject(Instance inst) {
    closeObject(inst.plugin, inst.target, inst.id);
  }

  private static void closeObject(EmbeddedPlugin plugin, Object object, String id) {
    if (plugin.ownsObject() && object instanceof AutoCloseable c) {
      try {
        c.close();
      }
      catch (Exception ex) {
        LOG.log(Level.WARNING, "The plugin object of " + id + " did not close: " + ex);
      }
    }
  }

  private Instance instance(PluginInstance instance) throws PluginInstanceNotFoundException {
    Instance inst = instance == null ? null : mInstances.get(instance.instanceId());
    if (inst == null) throw new PluginInstanceNotFoundException(instance == null ? null : instance.instanceId());
    return inst;
  }

  @Override
  public PluginInstance start(PluginRef plugin, PluginConfig config)
    throws PluginNotFoundException, PluginFailedException, ConfigInvalidException {
    synchronized (mLock) {
      configured();
      return startInternal(find(plugin), config).toInstance();
    }
  }

  @Override
  public void stop(PluginInstance instance) {
    synchronized (mLock) {
      configured();
    }
    String id = instance == null ? null : instance.instanceId();
    // EO-D25 point 4: the children of an instance stop first, and a child stops alone
    mChildren.stopChildrenOf(id);
    if (mChildren.stop(id)) return;
    synchronized (mLock) {
      Instance inst = instance == null ? null : mInstances.get(instance.instanceId());
      if (inst == null) return;
      retire(inst);
    }
  }

  @Override
  public void restart(PluginInstance instance)
    throws PluginInstanceNotFoundException, NotRestartableException, PluginFailedException {
    // EO-D25 point 6: the shim cannot rebuild a child from a config
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    synchronized (mLock) {
      configured();
      Instance inst = instance(instance);
      restartInstance(inst);
    }
  }

  @Override
  public void reconfigure(PluginInstance instance, PluginConfig config)
    throws PluginInstanceNotFoundException, NotRestartableException, PluginFailedException, ConfigInvalidException {
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    synchronized (mLock) {
      configured();
      Instance inst = instance(instance);
      PluginConfig cfg = normalize(config);
      validate(inst.plugin, cfg);
      if (inst.target instanceof TengriReconfigurable inPlace) reconfigureInPlace(inst, inPlace, cfg);
      else replace(inst, cfg);
    }
  }

  /**
   * Gives the config to an object that takes it in place, with no swap and no wait (JH-D42 points 2 and 5). It is a
   * {@link PluginFailedException} when the method throws or the {@code capabilities} call fails, and the instance then
   * keeps its old config and values.
   */
  private void reconfigureInPlace(Instance inst, TengriReconfigurable object, PluginConfig cfg)
    throws PluginFailedException {
    Map<String, CapabilityValue> caps;
    try {
      object.reconfigure(cfg);
      // EO-D23 point 1: the object answers after a reconfigure
      caps = PluginCapabilities.ask(inst.plugin.pluginId(), inst.target, inst.plugin.capabilities());
    }
    catch (PluginFailedException ex) {
      throw ex;
    }
    catch (Exception ex) {
      throw new PluginFailedException(inst.plugin.pluginId(), ex.toString());
    }
    // EO-D28: the object has answered, so the children of the instance stop (deepest first)
    mChildren.stopChildrenOf(inst.id);
    inst.config = cfg;
    inst.capabilities = caps;
  }

  /**
   * Makes a new object with the config and swaps it in behind the proxy, and keeps the old object and config when that
   * fails before the swap (JH-D42 point 3, EO-D14 point 4).
   */
  private void replace(Instance inst, PluginConfig cfg) throws PluginFailedException {
    Object made = construct(inst.plugin, cfg);
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the new object answers after a restart and a reconfigure
      caps = PluginCapabilities.ask(inst.plugin.pluginId(), made, inst.plugin.capabilities());
    }
    catch (PluginFailedException | RuntimeException ex) {
      if (made != inst.target) closeObject(inst.plugin, made, inst.id);
      throw ex;
    }
    Object old = inst.target;
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      // JH-D41 point 4: a call that has begun finishes on the old object
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(old);
        if (made != old) closeObject(inst.plugin, made, inst.id);
        throw new PluginFailedException(inst.plugin.pluginId(),
          "The running calls did not finish within " + handle.waitLimit());
      }
    }
    // EO-D28: the new object is made and answered, so the children of the instance stop (deepest first) before it serves
    mChildren.stopChildrenOf(inst.id);
    install(inst, made);
    inst.config = cfg;
    inst.capabilities = caps;
    // a factory that returns one object gives the same object again: it is not closed under the new instance
    if (old != made) closeObject(inst.plugin, old, inst.id);
  }

  /** Puts the object of an instance behind its proxy (or, with no proxy, as the object of the host). */
  private void install(Instance inst, Object made) {
    inst.target = made;
    if (inst.handle != null) inst.handle.install(made);
    else inst.object = made;
  }

  /**
   * Restarts an instance (JH-D42 point 4): the proxy is set swapping, the running calls finish, the old object is closed,
   * and the new one is made with the config of the instance, answers {@code capabilities}, and is installed after the
   * children stop. A failure leaves the instance in {@code running()} with no object, and the proxy raises
   * {@link IllegalStateException}; {@code stop} removes it. A failure before the old object is closed (the running calls
   * do not finish in time) keeps it.
   */
  private void restartInstance(Instance inst) throws PluginFailedException {
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(inst.target);
        throw new PluginFailedException(inst.plugin.pluginId(),
          "The running calls did not finish within " + handle.waitLimit());
      }
    }
    Object old = inst.target;
    closeObject(inst.plugin, old, inst.id);
    inst.target = null;
    Object made = null;
    try {
      made = construct(inst.plugin, inst.config);
      // EO-D23 point 1: the new object answers after a restart
      Map<String, CapabilityValue> caps = PluginCapabilities.ask(inst.plugin.pluginId(), made,
        inst.plugin.capabilities());
      mChildren.stopChildrenOf(inst.id);
      install(inst, made);
      inst.capabilities = caps;
    }
    catch (PluginFailedException | RuntimeException ex) {
      if (made != null && made != old) closeObject(inst.plugin, made, inst.id);
      if (handle != null) handle.install(null);
      throw ex;
    }
  }

  @Override
  public List<PluginInstance> running() {
    synchronized (mLock) {
      configured();
      List<PluginInstance> result = new ArrayList<>();
      for (Instance inst : mInstances.values())
        result.add(inst.toInstance());
      result.addAll(mChildren.running());
      return result;
    }
  }

  @Override
  public Object resolve(PluginInstance instance) throws PluginInstanceNotFoundException {
    synchronized (mLock) {
      configured();
      Optional<Object> child = mChildren.resolve(instance == null ? null : instance.instanceId());
      if (child.isPresent()) return child.get();
      return instance(instance).object;
    }
  }

  /** Stops every instance, which closes the objects that the shim owns; the children stop first (EO-D25 point 4). */
  @Override
  public void close() {
    mChildren.closeAll();
    synchronized (mLock) {
      for (Instance inst : new ArrayList<>(mInstances.values()))
        retire(inst);
    }
  }
}
