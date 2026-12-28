package com.diamondq.tengri.shim.embedded;

import com.diamondq.tengri.EmbeddedPlugin;
import com.diamondq.tengri.EmbeddedPluginRegistry;
import com.diamondq.tengri.JavaPluginShim;
import com.diamondq.tengri.PluginChildren;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInterface;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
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
      return askCapabilities(child.getClass().getName(), child, parentValues);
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
   * Gives the object that the host gets: the proxy of the core API around the real object when the plugin interface
   * carries {@code @TengriReturnsPlugin} (JE-D4 point 1) or has an {@code any} in a method (JH-D35 point 2), and the
   * real object otherwise.
   */
  private Object present(Instance inst, Object target) {
    Class<?> iface = interfaceOf(inst.plugin.interfaceId(), target.getClass());
    if (iface == null) return target;
    return wrap(iface, target, inst);
  }

  private <T> Object wrap(Class<T> iface, Object target, Instance inst) {
    // JH-D35 point 2: a direct call checks the tag of its any, also for an interface that is not marked
    return mChildren.wrap(iface, iface.cast(target), () -> {
      synchronized (mLock) {
        return mInstances.get(inst.id) == inst ? inst.toInstance() : null;
      }
    }, true);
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
          mInstances.remove(inst.id);
          closeObject(inst);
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

    /** The real plugin object, which the factory made. */
    Object target;

    /** The object that the host gets: the proxy of a marked interface (JE-D4 point 1), else the target. */
    Object object;

    /** The capability values of this instance (EO-D23 point 4): the described values, or the answer of the object. */
    Map<String, CapabilityValue> capabilities;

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
      caps = askCapabilities(plugin.pluginId(), object, plugin.capabilities());
    }
    catch (PluginFailedException | RuntimeException ex) {
      closeObject(plugin, object, plugin.pluginId());
      throw ex;
    }
    Instance inst = new Instance("i" + (++mCounter), plugin, cfg, object, caps);
    inst.object = present(inst, object);
    mInstances.put(inst.id, inst);
    return inst;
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

  /**
   * Asks the plugin object for its own capability values (EO-D23, JE-D4 point 3) when its interface has
   * {@code instanceCapabilities}: a method {@code capabilities} with the typed record of the capabilities as its
   * parameter. The call carries the described values of the plugin, and the answer replaces the whole set. With no
   * answer (null or an empty Optional), or with no such method, the described values stand.
   *
   * @param pluginId the plugin id, for an error
   * @param object the real plugin object
   * @param passed the values to pass: the described values of the plugin, or those of the parent of a child (EO-D25
   *        point 3)
   * @return the values of the instance
   * @throws PluginFailedException when the described values do not fit the typed record, or the call fails
   */
  private static Map<String, CapabilityValue> askCapabilities(String pluginId, Object object,
    Map<String, CapabilityValue> passed) throws PluginFailedException {
    Map<String, CapabilityValue> described = new LinkedHashMap<>(passed);
    Method method = null;
    for (Method m : object.getClass().getMethods())
      if (m.getName().equals("capabilities") && m.getParameterCount() == 1 && !m.isBridge() && hasValues(m
        .getParameterTypes()[0])) method = m;
    if (method == null) return described;
    try {
      method.setAccessible(true);
      Object typed = method.getParameterTypes()[0].getMethod("fromValues", Map.class).invoke(null, new LinkedHashMap<>(
        described));
      Object answer = method.invoke(object, typed);
      if (answer instanceof java.util.Optional<?> o) answer = o.orElse(null);
      if (answer == null) return described;
      Object values = answer.getClass().getMethod("toValues").invoke(answer);
      Map<String, CapabilityValue> result = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : ((Map<?, ?>) values).entrySet())
        result.put((String) e.getKey(), (CapabilityValue) e.getValue());
      return result;
    }
    catch (InvocationTargetException ex) {
      throw new PluginFailedException(pluginId, "The capabilities of the instance failed: " + ex.getCause());
    }
    catch (ReflectiveOperationException | RuntimeException ex) {
      throw new PluginFailedException(pluginId, "The capabilities of the instance cannot be asked: " + ex);
    }
  }

  /** True for the typed record of capabilities that the schema generator writes (JH-D29): it has {@code fromValues}. */
  private static boolean hasValues(Class<?> type) {
    try {
      Method m = type.getMethod("fromValues", Map.class);
      return Modifier.isStatic(m.getModifiers()) && type.getMethod("toValues") != null;
    }
    catch (NoSuchMethodException ex) {
      return false;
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
      Instance inst = instance == null ? null : mInstances.remove(instance.instanceId());
      if (inst == null) return;
      closeObject(inst);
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
      replace(inst, inst.config);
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
      replace(inst, cfg);
    }
  }

  /** Makes a new object with the config, and keeps the old object and config when that fails (EO-D14 point 4). */
  private void replace(Instance inst, PluginConfig cfg) throws PluginFailedException {
    Object made = construct(inst.plugin, cfg);
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the new object answers after a restart and a reconfigure
      caps = askCapabilities(inst.plugin.pluginId(), made, inst.plugin.capabilities());
    }
    catch (PluginFailedException | RuntimeException ex) {
      if (made != inst.target) closeObject(inst.plugin, made, inst.id);
      throw ex;
    }
    // EO-D28: the new object is made and answered, so the children of the instance stop (deepest first) before it serves
    mChildren.stopChildrenOf(inst.id);
    Object old = inst.target;
    inst.target = made;
    inst.object = present(inst, made);
    inst.config = cfg;
    inst.capabilities = caps;
    // a factory that returns one object gives the same object again: it is not closed under the new instance
    if (old != made) closeObject(inst.plugin, old, inst.id);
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
      for (Instance inst : new ArrayList<>(mInstances.values())) {
        mInstances.remove(inst.id);
        closeObject(inst);
      }
    }
  }
}
