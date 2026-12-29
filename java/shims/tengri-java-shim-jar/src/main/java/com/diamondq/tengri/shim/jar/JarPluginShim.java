package com.diamondq.tengri.shim.jar;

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
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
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
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The Tengri JAR shim: it loads the plugin JARs of a folder and serves their plugins as a {@link JavaPluginShim}
 * (JT-D1, JT-D3 to JT-D7).
 *
 * <p>
 * A JAR lists its plugins in the main-section header {@code Tengri-Plugins}. For each id, the headers
 * {@code Tengri-Plugin-<id>-Interface}, {@code -InterfaceId}, {@code -Class}, {@code -Capabilities}, {@code -Config},
 * {@code -Config-<n>-Kind} (and {@code -Description}, {@code -Required}, {@code -Secret}, {@code -Default}) and
 * {@code -AutoStart} describe it. A plugin with a missing or malformed header is skipped with a logged warning. Each
 * JAR has its own class loader whose parent is the class loader of this shim; it is opened with the first instance of
 * a plugin of the JAR and closed with the last. The entry class has a public constructor with one {@link PluginConfig}
 * parameter.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D19).
 */
public final class JarPluginShim
  implements JavaPluginShim, TengriAware, AutoCloseable {

  /** The main-section header that lists the plugin ids (JT-D3). */
  public static final String HEADER_PLUGINS = "Tengri-Plugins";

  /** The name of the one config entry of the shim (JT-D6). */
  public static final String ENTRY_FOLDER = "folder";

  private static final Logger LOG = Logger.getLogger(JarPluginShim.class.getName());

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]+");

  private static final String SEED_MAGIC = "tengri-jar-seed-1";

  private final Object mLock = new Object();

  /** The folder, or null while the shim is not configured. */
  private Path mFolder;

  private boolean mAutoStartDone;

  private final Map<String, List<PluginDef>> mJarCache = new HashMap<>();

  private final Map<String, Loader> mLoaders = new HashMap<>();

  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  private long mCounter;

  private volatile Tengri mTengri;

  /** The child instances: the plugins that a method of a marked plugin returned (EO-D25, EO-D26, JT-D8 point 2). */
  private final PluginChildren mChildren = new PluginChildren(() -> mTengri, this::nextChildId,
    this::childCapabilities);

  /** Makes a shim that is not configured. */
  public JarPluginShim() {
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
      closeObject(child, child.getClass().getName());
      if (ex instanceof RuntimeException runtime) throw runtime;
      throw new TengriException(ex.getMessage(), ex);
    }
  }

  /**
   * Gives the object that the host gets: the stable proxy of the core API around the real object, for every plugin
   * interface, marked or not and with an {@code any} or without (JH-D41 point 1, JT-D8 point 1, JH-D35 point 2). It is
   * made once, at {@code start}; {@code restart} and {@code reconfigure} swap the real object behind it (JH-D41 point
   * 2). The real object is given as it is only when no interface of its class has the interface id of the plugin, so
   * that no proxy can be made.
   */
  private Object present(Instance inst, Object target) {
    Class<?> iface = interfaceOf(inst.def.interfaceId, target.getClass());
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

  // ---- shim config ----

  @Override
  public PluginShimConfigDescription describeShim() {
    return new PluginShimConfigDescription(List.of(new ConfigEntryDescription(ENTRY_FOLDER,
      "The folder whose *.jar files (not those of its sub-folders) are scanned for plugins", ConfigEntryKind.text, true,
      false, null)));
  }

  @Override
  public void configShim(PluginShimConfig config) throws ConfigInvalidException {
    String value = config == null || config.settings() == null ? null : config.settings().get(ENTRY_FOLDER);
    if (value == null || value.isBlank()) throw new ConfigInvalidException(ENTRY_FOLDER, "The folder is missing");
    Path folder;
    try {
      folder = Path.of(value.trim()).toAbsolutePath().normalize();
    }
    catch (InvalidPathException ex) {
      throw new ConfigInvalidException(ENTRY_FOLDER, "The folder is not a valid path: " + value);
    }
    if (!Files.isDirectory(folder)) throw new ConfigInvalidException(ENTRY_FOLDER, "Not a folder: " + value);
    synchronized (mLock) {
      mFolder = folder;
      if (mAutoStartDone) return;
      mAutoStartDone = true;
      for (PluginDef def : scan(false).plugins.values()) {
        if (!def.autoStart) continue;
        try {
          startInternal(def, new PluginConfig(Map.of()));
        }
        catch (PluginFailedException | ConfigInvalidException | RuntimeException ex) {
          LOG.log(Level.WARNING, "The plugin " + def.id + " did not auto start: " + describe(ex));
        }
      }
    }
  }

  private static String describe(Exception ex) {
    if (ex instanceof PluginFailedException pf) return pf.reason();
    if (ex instanceof ConfigInvalidException ci) return ci.entry() + ": " + ci.reason();
    return ex.toString();
  }

  private Path folder() {
    Path f = mFolder;
    if (f == null) throw new ShimNotConfiguredException();
    return f;
  }

  // ---- scanning ----

  private record JarInfo(String name, Path path, long modified, long size) {

    String key() {
      return name + "|" + modified + "|" + size;
    }
  }

  private record PluginDef(String id, String interfaceId, String interfaceName, String className,
    Map<String, CapabilityValue> capabilities, List<ConfigEntryDescription> entries, boolean autoStart, JarInfo jar) {

    PluginRef ref() {
      return new PluginRef(id, interfaceId);
    }
  }

  private static final class Scan {

    final Map<String, JarInfo> jars = new LinkedHashMap<>();

    final Map<String, PluginDef> plugins = new LinkedHashMap<>();
  }

  private Scan scan(boolean warnDuplicates) {
    Path folder = folder();
    List<Path> files = new ArrayList<>();
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.jar")) {
      for (Path p : stream)
        if (Files.isRegularFile(p)) files.add(p);
    }
    catch (IOException ex) {
      LOG.log(Level.WARNING, "Cannot read the plugin folder " + folder, ex);
    }
    Collections.sort(files);
    Scan result = new Scan();
    Set<String> keys = new LinkedHashSet<>();
    for (Path file : files) {
      JarInfo info;
      try {
        info = new JarInfo(file.getFileName().toString(), file, Files.getLastModifiedTime(file).toMillis(),
          Files.size(file));
      }
      catch (IOException ex) {
        LOG.log(Level.WARNING, "Cannot read the plugin JAR " + file, ex);
        continue;
      }
      result.jars.put(info.name(), info);
      keys.add(info.key());
      List<PluginDef> defs = mJarCache.get(info.key());
      if (defs == null) {
        defs = loadJar(info);
        mJarCache.put(info.key(), defs);
      }
      for (PluginDef def : defs) {
        PluginDef first = result.plugins.get(def.id);
        if (first == null) result.plugins.put(def.id, def);
        else if (warnDuplicates)
          warn(file, "the plugin id '" + def.id + "' is already defined by the JAR " + first.jar.name()
            + ", which wins; this one is skipped");
      }
    }
    mJarCache.keySet().retainAll(keys);
    return result;
  }

  private List<PluginDef> loadJar(JarInfo jar) {
    Attributes main;
    try (JarFile jf = new JarFile(jar.path().toFile())) {
      Manifest mf = jf.getManifest();
      if (mf == null) return List.of();
      main = mf.getMainAttributes();
    }
    catch (IOException ex) {
      LOG.log(Level.WARNING, "Cannot read the plugin JAR " + jar.path(), ex);
      return List.of();
    }
    String list = main.getValue(HEADER_PLUGINS);
    if (list == null) return List.of();
    List<PluginDef> result = new ArrayList<>();
    List<String> seen = new ArrayList<>();
    URLClassLoader loader = null;
    try {
      for (String raw : list.split(",", -1)) {
        String id = raw.trim();
        if (!ID.matcher(id).matches()) {
          warn(jar.path(), "the plugin id '" + id + "' is malformed");
          continue;
        }
        if (seen.contains(id)) {
          warn(jar.path(), "the plugin id '" + id + "' is listed twice");
          continue;
        }
        seen.add(id);
        PluginDef def;
        try {
          def = parsePlugin(jar, main, id);
        }
        catch (IllegalArgumentException ex) {
          warn(jar.path(), "plugin " + id + ": " + ex.getMessage());
          continue;
        }
        if (loader == null) {
          try {
            loader = new URLClassLoader(new URL[] {jar.path().toUri().toURL()}, JarPluginShim.class.getClassLoader());
          }
          catch (IOException ex) {
            LOG.log(Level.WARNING, "Cannot open the plugin JAR " + jar.path(), ex);
            return result;
          }
        }
        try {
          check(def, loader);
        }
        catch (IllegalArgumentException | ReflectiveOperationException | LinkageError ex) {
          warn(jar.path(), "plugin " + id + " cannot be loaded: " + ex);
          continue;
        }
        result.add(def);
      }
    }
    finally {
      if (loader != null) {
        try {
          loader.close();
        }
        catch (IOException ex) {
          // nothing to do
        }
      }
    }
    return result;
  }

  private static void check(PluginDef def, ClassLoader loader)
    throws ClassNotFoundException, NoSuchMethodException {
    Class<?> iface = Class.forName(def.interfaceName, false, loader);
    Class<?> impl = Class.forName(def.className, false, loader);
    if (!iface.isAssignableFrom(impl))
      throw new IllegalArgumentException(def.className + " does not implement " + def.interfaceName);
    if (!Modifier.isPublic(impl.getModifiers())) throw new IllegalArgumentException(def.className + " is not public");
    impl.getConstructor(PluginConfig.class);
    // ES-D25 point 3: a descriptor that breaks a rule of the capabilities is not offered
    String broken = PluginCapabilities.check(iface, def.capabilities);
    if (broken != null) throw new IllegalArgumentException("the capabilities break the interface: " + broken);
  }

  private PluginDef parsePlugin(JarInfo jar, Attributes main, String id) {
    String prefix = "Tengri-Plugin-" + id + "-";
    String ifaceName = trimmed(main.getValue(prefix + "Interface"));
    String className = trimmed(main.getValue(prefix + "Class"));
    String interfaceId = trimmed(main.getValue(prefix + "InterfaceId"));
    if (ifaceName == null) throw new IllegalArgumentException("no Interface header");
    if (className == null) throw new IllegalArgumentException("no Class header");
    if (interfaceId == null) throw new IllegalArgumentException("no InterfaceId header");
    Map<String, CapabilityValue> caps = parseCapabilities(main.getValue(prefix + "Capabilities"));
    List<ConfigEntryDescription> entries = parseEntries(main, prefix);
    boolean autoStart = "true".equals(trimmed(main.getValue(prefix + "AutoStart")));
    return new PluginDef(id, interfaceId, ifaceName, className, caps, entries, autoStart, jar);
  }

  private static List<ConfigEntryDescription> parseEntries(Attributes main, String prefix) {
    String list = trimmed(main.getValue(prefix + "Config"));
    List<ConfigEntryDescription> result = new ArrayList<>();
    if (list == null) return result;
    Set<String> names = new LinkedHashSet<>();
    for (String raw : list.split(",", -1)) {
      String name = raw.trim();
      if (!ID.matcher(name).matches()) throw new IllegalArgumentException("the config entry name '" + name
        + "' is malformed");
      if (!names.add(name)) throw new IllegalArgumentException("the config entry '" + name + "' is listed twice");
      String p = prefix + "Config-" + name + "-";
      String kindText = trimmed(main.getValue(p + "Kind"));
      if (kindText == null) throw new IllegalArgumentException("the config entry '" + name + "' has no Kind");
      ConfigEntryKind kind;
      try {
        kind = ConfigEntryKind.valueOf(kindText);
      }
      catch (IllegalArgumentException ex) {
        throw new IllegalArgumentException("the config entry '" + name + "' has an unknown Kind '" + kindText + "'");
      }
      String description = trimmed(main.getValue(p + "Description"));
      if (description == null)
        throw new IllegalArgumentException("the config entry '" + name + "' has no Description");
      boolean required = bool(main.getValue(p + "Required"), name, "Required");
      boolean secret = bool(main.getValue(p + "Secret"), name, "Secret");
      String def = main.getValue(p + "Default");
      result.add(new ConfigEntryDescription(name, description, kind, required, secret, def));
    }
    return result;
  }

  private static boolean bool(String value, String entry, String header) {
    String t = trimmed(value);
    if (t == null || t.equals("false")) return false;
    if (t.equals("true")) return true;
    throw new IllegalArgumentException("the config entry '" + entry + "' has a " + header + " that is not true or "
      + "false: '" + t + "'");
  }

  private static String trimmed(String s) {
    if (s == null) return null;
    String t = s.trim();
    return t.isEmpty() ? null : t;
  }

  private static void warn(Path jar, String message) {
    LOG.log(Level.WARNING, "Plugin JAR {0}: {1}", new Object[] {jar, message});
  }

  /**
   * Reads the value of a {@code Capabilities} header (JT-D3).
   *
   * @param text the header value, or null
   * @return the capability values, empty for null or blank
   * @throws IllegalArgumentException when an entry is not {@code name=value} with a non-empty name
   */
  static Map<String, CapabilityValue> parseCapabilities(String text) {
    Map<String, CapabilityValue> result = new LinkedHashMap<>();
    if (text == null || text.isBlank()) return result;
    for (String entry : text.split(",", -1)) {
      int eq = entry.indexOf('=');
      String name = eq < 0 ? "" : entry.substring(0, eq).trim();
      if (name.isEmpty()) throw new IllegalArgumentException("the capability '" + entry.trim() + "' is malformed");
      String value = entry.substring(eq + 1).trim();
      CapabilityValue parsed;
      if (value.equals("true")) parsed = new CapabilityValue(Boolean.TRUE, null, null, null);
      else if (value.equals("false")) parsed = new CapabilityValue(Boolean.FALSE, null, null, null);
      else {
        CapabilityValue v;
        try {
          v = new CapabilityValue(null, Long.valueOf(value), null, null);
        }
        catch (NumberFormatException ex) {
          v = new CapabilityValue(null, null, value, null);
        }
        parsed = v;
      }
      result.put(name, parsed);
    }
    return result;
  }

  // ---- discover and describe ----

  @Override
  public DiscoverResult discover(String seed) {
    synchronized (mLock) {
      Scan scan = scan(true);
      String newSeed = encodeSeed(folder(), scan);
      Seed old = decodeSeed(seed, folder());
      List<PluginRef> plugins = new ArrayList<>();
      List<PluginRef> removed = new ArrayList<>();
      if (old == null) {
        for (PluginDef def : scan.plugins.values())
          plugins.add(def.ref());
        return new DiscoverResult(newSeed, plugins, removed, true);
      }
      for (PluginDef def : scan.plugins.values()) {
        SeedPlugin before = old.plugins.get(def.id);
        if (before == null || !before.equals(new SeedPlugin(def.id, def.interfaceId, def.jar.key())))
          plugins.add(def.ref());
        if (before != null && !before.interfaceId.equals(def.interfaceId))
          removed.add(new PluginRef(before.id, before.interfaceId));
      }
      for (SeedPlugin before : old.plugins.values())
        if (!scan.plugins.containsKey(before.id)) removed.add(new PluginRef(before.id, before.interfaceId));
      return new DiscoverResult(newSeed, plugins, removed, false);
    }
  }

  private record SeedPlugin(String id, String interfaceId, String jarKey) {
  }

  private record Seed(Map<String, SeedPlugin> plugins) {
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  private static String dec(String s) {
    return URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  private static String encodeSeed(Path folder, Scan scan) {
    StringBuilder sb = new StringBuilder(SEED_MAGIC).append('\n');
    sb.append("F\t").append(enc(folder.toString())).append('\n');
    for (JarInfo jar : scan.jars.values())
      sb.append("J\t").append(enc(jar.name())).append('\t').append(jar.modified()).append('\t').append(jar.size())
        .append('\n');
    for (PluginDef def : scan.plugins.values())
      sb.append("P\t").append(enc(def.id)).append('\t').append(enc(def.interfaceId)).append('\t')
        .append(enc(def.jar.key())).append('\n');
    return sb.toString();
  }

  /** Reads a seed; a null result means the seed is unknown or stale (for another folder, or not a seed). */
  private static Seed decodeSeed(String seed, Path folder) {
    if (seed == null || seed.isEmpty()) return null;
    try {
      String[] lines = seed.split("\n", -1);
      if (lines.length < 2 || !lines[0].equals(SEED_MAGIC)) return null;
      String[] f = lines[1].split("\t", -1);
      if (f.length != 2 || !f[0].equals("F") || !dec(f[1]).equals(folder.toString())) return null;
      Map<String, SeedPlugin> plugins = new LinkedHashMap<>();
      for (int i = 2; i < lines.length; i++) {
        if (lines[i].isEmpty()) continue;
        String[] c = lines[i].split("\t", -1);
        if (c[0].equals("P") && c.length == 4) {
          String id = dec(c[1]);
          plugins.put(id, new SeedPlugin(id, dec(c[2]), dec(c[3])));
        }
        else if (!(c[0].equals("J") && c.length == 4)) return null;
      }
      return new Seed(plugins);
    }
    catch (RuntimeException ex) {
      return null;
    }
  }

  private PluginDef find(PluginRef plugin) throws PluginNotFoundException {
    if (plugin == null) throw new PluginNotFoundException(null);
    PluginDef def = scan(false).plugins.get(plugin.pluginId());
    if (def == null || !def.interfaceId.equals(plugin.interfaceId())) throw new PluginNotFoundException(plugin.pluginId());
    return def;
  }

  @Override
  public PluginDescription describe(PluginRef plugin) throws PluginNotFoundException {
    synchronized (mLock) {
      folder();
      PluginDef def = find(plugin);
      return new PluginDescription(def.ref(), List.copyOf(def.entries), new LinkedHashMap<>(def.capabilities));
    }
  }

  // ---- instances ----

  /** An open class loader and the number of instances that use it. */
  private static final class Loader {

    final URLClassLoader loader;

    int count;

    Loader(URLClassLoader loader) {
      this.loader = loader;
    }
  }

  private static final class Instance {

    final String id;

    final PluginDef def;

    /** The capability values of this instance (EO-D23 point 4): the described values, or the answer of the object. */
    volatile Map<String, CapabilityValue> capabilities;

    PluginConfig config;

    /** The real plugin object, which the constructor made; null after a failed restart (JH-D42 point 4). */
    volatile Object target;

    /** The object that the host gets: the stable proxy (JH-D41), which never changes. */
    Object object;

    /** The handle that swaps the object behind the proxy, or null when no proxy could be made. */
    TengriProxy.Handle handle;

    /** Set when the instance is removed; the proxy then raises {@link IllegalStateException}. */
    volatile boolean stopped;

    Instance(String id, PluginDef def, PluginConfig config, Object target, Map<String, CapabilityValue> capabilities) {
      this.id = id;
      this.def = def;
      this.capabilities = capabilities;
      this.config = config;
      this.target = target;
      this.object = target;
    }

    PluginInstance toInstance() {
      return new PluginInstance(id, def.ref(), new LinkedHashMap<>(capabilities), null);
    }
  }

  private static PluginConfig normalize(PluginConfig config) {
    return config == null || config.settings() == null ? new PluginConfig(Map.of()) : config;
  }

  private static void validate(PluginDef def, PluginConfig config) throws ConfigInvalidException {
    for (ConfigEntryDescription e : def.entries) {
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

  private Loader acquire(JarInfo jar) throws PluginFailedException {
    Loader l = mLoaders.get(jar.key());
    if (l == null) {
      try {
        l = new Loader(new URLClassLoader(new URL[] {jar.path().toUri().toURL()}, JarPluginShim.class.getClassLoader()));
      }
      catch (IOException ex) {
        throw new PluginFailedException(null, "Cannot open the plugin JAR " + jar.path() + ": " + ex);
      }
      mLoaders.put(jar.key(), l);
    }
    l.count++;
    return l;
  }

  private void release(JarInfo jar) {
    Loader l = mLoaders.get(jar.key());
    if (l == null) return;
    if (--l.count > 0) return;
    mLoaders.remove(jar.key());
    try {
      l.loader.close();
    }
    catch (IOException ex) {
      LOG.log(Level.WARNING, "Cannot close the class loader of " + jar.path(), ex);
    }
  }

  private Object construct(PluginDef def, Loader loader, PluginConfig config) throws PluginFailedException {
    try {
      Class<?> impl = Class.forName(def.className, true, loader.loader);
      return impl.getConstructor(PluginConfig.class).newInstance(config);
    }
    catch (InvocationTargetException ex) {
      Throwable cause = ex.getCause() == null ? ex : ex.getCause();
      throw new PluginFailedException(def.id, cause.toString());
    }
    catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
      throw new PluginFailedException(def.id, ex.toString());
    }
  }

  private Instance startInternal(PluginDef def, PluginConfig config)
    throws PluginFailedException, ConfigInvalidException {
    PluginConfig cfg = normalize(config);
    validate(def, cfg);
    Loader loader = acquire(def.jar);
    Object object;
    try {
      object = construct(def, loader, cfg);
    }
    catch (PluginFailedException | RuntimeException ex) {
      release(def.jar);
      throw ex;
    }
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the object answers before start returns
      caps = PluginCapabilities.ask(def.id, object, def.capabilities);
    }
    catch (PluginFailedException | RuntimeException ex) {
      closeObject(object, def.id);
      release(def.jar);
      throw ex;
    }
    Instance inst = new Instance("i" + (++mCounter), def, cfg, object, caps);
    inst.object = present(inst, object);
    inst.handle = TengriProxy.handle(inst.object).orElse(null);
    mInstances.put(inst.id, inst);
    return inst;
  }

  private static void closeObject(Object object, String id) {
    if (object instanceof AutoCloseable c) {
      try {
        c.close();
      }
      catch (Exception ex) {
        LOG.log(Level.WARNING, "The plugin object of " + id + " did not close: " + ex);
      }
    }
  }

  /**
   * Removes an instance: its proxy is stopped (JH-D41 point 6), its object is closed and its class loader is released.
   * Call it with the lock.
   */
  private void retire(Instance inst) {
    mInstances.remove(inst.id);
    inst.stopped = true;
    if (inst.handle != null) inst.handle.stop();
    closeObject(inst.target, inst.id);
    release(inst.def.jar);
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
      folder();
      return startInternal(find(plugin), config).toInstance();
    }
  }

  @Override
  public void stop(PluginInstance instance) {
    synchronized (mLock) {
      folder();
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
      folder();
      restartInstance(instance(instance));
    }
  }

  @Override
  public void reconfigure(PluginInstance instance, PluginConfig config)
    throws PluginInstanceNotFoundException, NotRestartableException, PluginFailedException, ConfigInvalidException {
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    synchronized (mLock) {
      folder();
      Instance inst = instance(instance);
      PluginConfig cfg = normalize(config);
      validate(inst.def, cfg);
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
      caps = PluginCapabilities.ask(inst.def.id, inst.target, inst.def.capabilities);
    }
    catch (PluginFailedException ex) {
      throw ex;
    }
    catch (Exception ex) {
      throw new PluginFailedException(inst.def.id, ex.toString());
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
    Loader loader = mLoaders.get(inst.def.jar.key());
    Object made = construct(inst.def, loader, cfg);
    Map<String, CapabilityValue> caps;
    try {
      // EO-D23 point 1: the new object answers after a restart and a reconfigure, from the described values
      caps = PluginCapabilities.ask(inst.def.id, made, inst.def.capabilities);
    }
    catch (PluginFailedException | RuntimeException ex) {
      closeObject(made, inst.id);
      throw ex;
    }
    Object old = inst.target;
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      // JH-D41 point 4: a call that has begun finishes on the old object
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(old);
        closeObject(made, inst.id);
        throw new PluginFailedException(inst.def.id, "The running calls did not finish within " + handle.waitLimit());
      }
    }
    // EO-D28: the new object is made and has answered, so the children of the instance stop (deepest first) before it
    // serves a call
    mChildren.stopChildrenOf(inst.id);
    install(inst, made);
    inst.config = cfg;
    inst.capabilities = caps;
    closeObject(old, inst.id);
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
        throw new PluginFailedException(inst.def.id, "The running calls did not finish within " + handle.waitLimit());
      }
    }
    closeObject(inst.target, inst.id);
    inst.target = null;
    Object made = null;
    try {
      Loader loader = mLoaders.get(inst.def.jar.key());
      made = construct(inst.def, loader, inst.config);
      // EO-D23 point 1: the new object answers after a restart
      Map<String, CapabilityValue> caps = PluginCapabilities.ask(inst.def.id, made, inst.def.capabilities);
      mChildren.stopChildrenOf(inst.id);
      install(inst, made);
      inst.capabilities = caps;
    }
    catch (PluginFailedException | RuntimeException ex) {
      if (made != null) closeObject(made, inst.id);
      if (handle != null) handle.install(null);
      throw ex;
    }
  }

  @Override
  public List<PluginInstance> running() {
    synchronized (mLock) {
      folder();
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
      folder();
      Optional<Object> child = mChildren.resolve(instance == null ? null : instance.instanceId());
      if (child.isPresent()) return child.get();
      return instance(instance).object;
    }
  }

  /** Stops every instance, which closes the class loaders. */
  @Override
  public void close() {
    mChildren.closeAll();
    synchronized (mLock) {
      for (Instance inst : new ArrayList<>(mInstances.values())) {
        retire(inst);
      }
    }
  }

  /**
   * @return the number of class loaders that are open now (for tests)
   */
  int openLoaders() {
    synchronized (mLock) {
      return mLoaders.size();
    }
  }
}
