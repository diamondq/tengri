package com.diamondq.tengri.shim.jar;

import com.diamondq.tengri.JavaShim;
import com.diamondq.tengri.ComponentCapabilities;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.TengriHandleControl;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.shim.NotRestartableException;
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
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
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
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The Tengri JAR shim: it loads the component JARs of a folder and serves their components as a {@link JavaShim}
 * (JT-D1, JT-D3 to JT-D7).
 *
 * <p>
 * A JAR lists its components in the main-section header {@code Tengri-Components}. For each id, the headers
 * {@code Tengri-Component-<id>-Interface}, {@code -ContractId}, {@code -Class}, {@code -Capabilities}, {@code -Config},
 * {@code -Config-<n>-Kind} (and {@code -Description}, {@code -Required}, {@code -Secret}, {@code -Default}) and
 * {@code -AutoStart} describe it. A component with a missing or malformed header, or another fault, is still listed, and
 * its {@code describe} and {@code start} raise {@link ComponentFailedException}; a malformed list of ids or a missing
 * {@code ContractId} makes {@code discover} raise {@link DiscoverFailedException}; a JAR that cannot be read is
 * reported to the listener of the host and read again at the next scan; the components are listed by JAR file name and
 * then by component id (JT-D10). Each
 * JAR has its own class loader whose parent is the class loader of this shim; it is opened with the first instance of
 * a component of the JAR and closed with the last. The entry class has a public constructor with one {@link ComponentConfig}
 * parameter.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D19).
 */
public final class JarShim
  implements JavaShim, TengriAware, AutoCloseable {

  /** The main-section header that lists the component ids (JT-D3). */
  public static final String HEADER_COMPONENTS = "Tengri-Components";

  /** The name of the one config entry of the shim (JT-D6). */
  public static final String ENTRY_FOLDER = "folder";

  private static final Logger LOG = Logger.getLogger(JarShim.class.getName());

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]+");

  /** The full id of a contract (ES-D30): a dotted lower-case namespace, a period and the contract name. */
  private static final Pattern FULL_CONTRACT_ID = Pattern.compile(
    "[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)*\\.[A-Z][A-Za-z0-9]*");

  private static final String SEED_MAGIC = "tengri-jar-seed-1";

  private final Object mLock = new Object();

  /** The folder, or null while the shim is not configured. */
  private Path mFolder;

  private boolean mAutoStartDone;

  /** The faults of the auto starts that failed (JT-D13 point 2), by the key of the JAR and of the component. */
  private final Map<String, String> mAutoFaults = new HashMap<>();

  private final Map<String, JarLoad> mJarCache = new HashMap<>();

  private final Map<String, Loader> mLoaders = new HashMap<>();

  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  private long mCounter;

  private volatile Tengri mTengri;

  /** Makes a shim that is not configured. */
  public JarShim() {
  }

  @Override
  public void attach(Tengri tengri) {
    mTengri = tengri;
  }

  /**
   * Gives the object that the host gets: the stable proxy of the core API around the real object, for every component
   * contract, marked or not and with an {@code any} or without (JH-D41 point 1, JT-D8 point 1, JH-D35 point 2). It is
   * made once, at {@code start}; {@code restart} and {@code reconfigure} swap the real object behind it (JH-D41 point
   * 2). The real object is given as it is only when no contract of its class has the contract id of the component, so
   * that no proxy can be made.
   */
  private Object present(Instance inst, Object target) {
    Class<?> iface = interfaceOf(inst.def.contractId, target.getClass());
    if (iface == null) return target;
    return wrap(iface, target, inst);
  }

  private <T> Object wrap(Class<T> iface, Object target, Instance inst) {
    // the instance is alive until it is retired, which does not take the lock of the shim: a call that runs on the
    // proxy while a swap waits for it must not wait for that lock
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

  // ---- shim config ----

  @Override
  public ShimConfigDescription describeShim() {
    return new ShimConfigDescription(List.of(new ConfigEntryDescription(ENTRY_FOLDER,
      "The folder whose *.jar files (not those of its sub-folders) are scanned for components", ConfigEntryKind.text, true,
      false, null, null, null, null)));
  }

  @Override
  public void configShim(ShimConfig config) throws ConfigInvalidException {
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
    List<ComponentDef> auto = new ArrayList<>();
    synchronized (mLock) {
      mFolder = folder;
      if (mAutoStartDone) return;
      mAutoStartDone = true;
      for (ComponentDef def : scan(false).components.values())
        if (def.autoStart && def.fault == null) auto.add(def);
    }
    // JH-D52 point 1: the starts run component code, so they run outside the lock
    for (ComponentDef def : auto) {
      try {
        startInternal(def, new ComponentConfig(Map.of()));
      }
      catch (IoFailure ex) {
        // JT-D13 point 3: an I/O failure is transient, so the component stays as it is and the next start tries again
        LOG.log(Level.WARNING, "The component " + def.id + " did not auto start: " + describe(ex));
      }
      catch (ComponentFailedException | ConfigInvalidException | RuntimeException ex) {
        // JT-D13 point 2: any other failure is a fault of the component: it stays listed, and describe and start raise
        String text = faultText(def.jar, def.id, "it did not auto start: " + describe(ex));
        synchronized (mLock) {
          mAutoFaults.put(def.jar.key() + "|" + def.key(), text);
        }
        LOG.log(Level.WARNING, text);
      }
    }
  }

  /** A failure to open the JAR, which JT-D13 point 3 calls transient. */
  private static final class IoFailure extends ComponentFailedException {

    private static final long serialVersionUID = 1L;

    IoFailure(String componentId, String reason, Throwable cause) {
      super(componentId, reason, null, cause);
    }
  }

  /** The class loader of a JAR; a test replaces it to make the open fail. */
  @FunctionalInterface
  interface LoaderOpener {

    URLClassLoader open(URL[] urls, ClassLoader parent) throws IOException;
  }

  volatile LoaderOpener mOpener = (urls, parent) -> new URLClassLoader(urls, parent);

  private static String describe(Exception ex) {
    if (ex instanceof ComponentFailedException pf) return pf.reason();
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

  /**
   * A component of a JAR. A broken one (JT-D10 point 1) has a {@code fault}: the text that {@code describe} and
   * {@code start} raise as {@link ComponentFailedException}, which names the JAR, the component and what is wrong.
   */
  private record ComponentDef(String id, String contractId, String contractName, String className,
    Map<String, CapabilityValue> capabilities, List<ConfigEntryDescription> entries, Map<String, String> entryClasses,
    boolean autoStart, JarInfo jar, String fault) {

    ComponentRef ref() {
      return new ComponentRef(id, contractId);
    }

    /** The key of the ref: the component id and the contract id. */
    String key() {
      return keyOf(id, contractId);
    }

    ComponentDef withFault(String text) {
      return new ComponentDef(id, contractId, contractName, className, capabilities, entries, entryClasses, autoStart,
        jar, text);
    }
  }

  private static String keyOf(String id, String contractId) {
    return id + "\u0000" + contractId;
  }

  /** What a JAR gave: its components by component id, and what stops {@code discover} (JT-D10 point 2). */
  private record JarLoad(List<ComponentDef> defs, List<String> errors) {
  }

  private static final class Scan {

    final Map<String, JarInfo> jars = new LinkedHashMap<>();

    /** The components by ref key, in the order of the JAR file names and then of the component ids (JT-D10 point 4). */
    final Map<String, ComponentDef> components = new LinkedHashMap<>();

    /** What makes {@code discover} raise {@link DiscoverFailedException}, each naming its JAR. */
    final List<String> errors = new ArrayList<>();
  }

  /**
   * Reads the folder.
   *
   * @param discovering true for {@code discover}, which reports a JAR that cannot be read now to the listener
   */
  private Scan scan(boolean discovering) {
    Path folder = folder();
    List<Path> files = new ArrayList<>();
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.jar")) {
      for (Path p : stream)
        if (Files.isRegularFile(p)) files.add(p);
    }
    catch (IOException ex) {
      unreadable(folder, ex, discovering);
    }
    // JT-D10 point 4: by the JAR file name, which is the same on every platform
    files.sort((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()));
    Scan result = new Scan();
    Set<String> keys = new LinkedHashSet<>();
    Map<String, List<ComponentDef>> definitions = new LinkedHashMap<>();
    for (Path file : files) {
      JarInfo info;
      JarLoad load;
      try {
        info = new JarInfo(file.getFileName().toString(), file, Files.getLastModifiedTime(file).toMillis(),
          Files.size(file));
        load = mJarCache.get(info.key());
        if (load == null) load = loadJar(info);
      }
      catch (IOException ex) {
        // JT-D10 point 3: it may be being copied, so it is not kept and is read again at the next scan
        unreadable(file, ex, discovering);
        continue;
      }
      mJarCache.put(info.key(), load);
      result.jars.put(info.name(), info);
      keys.add(info.key());
      result.errors.addAll(load.errors);
      for (ComponentDef def : load.defs)
        definitions.computeIfAbsent(def.key(), k -> new ArrayList<>()).add(def);
    }
    for (List<ComponentDef> defs : definitions.values()) {
      ComponentDef head = defs.get(0);
      if (defs.size() == 1) {
        result.components.put(head.key(), head);
        continue;
      }
      // EO-D52: a ref that two or more JARs define is listed once and fails, naming every JAR (a broken one too); none
      // wins. The same component id with another contract id is another ref and is not in this list.
      StringBuilder names = new StringBuilder();
      int hash = 0;
      for (ComponentDef d : defs) {
        if (names.length() > 0) names.append(", ");
        names.append('\'').append(d.jar.name()).append('\'');
        hash = 31 * hash + d.jar.key().hashCode();
      }
      // the seed key of the one listed ref changes when any of the JARs changes
      JarInfo all = new JarInfo(head.jar.name(), head.jar.path(), hash, defs.size());
      result.components.put(head.key(), new ComponentDef(head.id, head.contractId, null, null, Map.of(), List.of(), Map.of(),
        false, all, "The component '" + head.id + "' with the contract '" + head.contractId + "' is defined by " + defs.size()
          + " JARs, " + names + ", and none of them wins"));
    }
    mJarCache.keySet().retainAll(keys);
    return result;
  }

  private void unreadable(Path source, IOException ex, boolean report) {
    if (!report) return;
    Tengri tengri = mTengri;
    if (tengri == null) LOG.log(Level.WARNING, "Cannot read " + source, ex);
    else tengri.listener().unreadable(source.toString(), ex);
  }

  private static String faultText(JarInfo jar, String id, String what) {
    return "The component '" + id + "' of the JAR '" + jar.name() + "' is broken: " + what;
  }

  /**
   * Reads a JAR.
   *
   * @throws IOException when the JAR cannot be read now
   */
  private JarLoad loadJar(JarInfo jar) throws IOException {
    Attributes main;
    try (JarFile jf = new JarFile(jar.path().toFile())) {
      Manifest mf = jf.getManifest();
      if (mf == null) return new JarLoad(List.of(), List.of());
      main = mf.getMainAttributes();
    }
    String list = main.getValue(HEADER_COMPONENTS);
    if (list == null) return new JarLoad(List.of(), List.of());
    List<String> errors = new ArrayList<>();
    List<String> ids = new ArrayList<>();
    for (String raw : list.split(",", -1)) {
      String id = raw.trim();
      if (!ID.matcher(id).matches()) {
        errors.add("The JAR '" + jar.name() + "' lists a malformed component id '" + id + "' in " + HEADER_COMPONENTS);
        return new JarLoad(List.of(), errors);
      }
      if (ids.contains(id)) {
        errors.add("The JAR '" + jar.name() + "' lists the component id '" + id + "' twice in " + HEADER_COMPONENTS);
        return new JarLoad(List.of(), errors);
      }
      ids.add(id);
    }
    Collections.sort(ids);
    List<ComponentDef> result = new ArrayList<>();
    URLClassLoader loader = null;
    try {
      for (String id : ids) {
        String contractId = trimmed(main.getValue("Tengri-Component-" + id + "-ContractId"));
        if (contractId == null) {
          errors.add("The component '" + id + "' of the JAR '" + jar.name() + "' has no ContractId header");
          continue;
        }
        if (!FULL_CONTRACT_ID.matcher(contractId).matches()) {
          errors.add("The component '" + id + "' of the JAR '" + jar.name() + "' has a ContractId header '" + contractId
            + "' that is not a full id, the namespace and the name, as com.diamondq.tengri.shim.Shim (ES-D30, JH-D46)");
          continue;
        }
        ComponentDef def;
        try {
          def = parseComponent(jar, main, id, contractId);
        }
        catch (IllegalArgumentException | TengriInvalidCallException ex) {
          result.add(new ComponentDef(id, contractId, null, null, Map.of(), List.of(), Map.of(), false, jar,
            faultText(jar, id, ex.getMessage())));
          continue;
        }
        if (loader == null)
          loader = new URLClassLoader(new URL[] {jar.path().toUri().toURL()}, JarShim.class.getClassLoader());
        try {
          check(def, loader);
        }
        catch (NoSuchMethodException ex) {
          def = def.withFault(faultText(jar, id, def.className + " has no public constructor that takes a ComponentConfig"));
        }
        catch (IllegalArgumentException | ReflectiveOperationException | LinkageError ex) {
          def = def.withFault(faultText(jar, id, ex instanceof IllegalArgumentException ? ex.getMessage() : ex.toString()));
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
    return new JarLoad(result, errors);
  }

  private static void check(ComponentDef def, ClassLoader loader)
    throws ClassNotFoundException, NoSuchMethodException {
    Class<?> iface = Class.forName(def.contractName, false, loader);
    // JH-D55 point 2: the contract classes are on the class path of the host, and the loader of the JAR looks there first
    if (iface.getClassLoader() == loader) throw new IllegalArgumentException("the contract class " + def.contractName
      + " is defined by the JAR in its own class loader, and must be on the class path of the host");
    Class<?> impl = Class.forName(def.className, false, loader);
    if (!iface.isAssignableFrom(impl))
      throw new IllegalArgumentException(def.className + " does not implement " + def.contractName);
    if (!Modifier.isPublic(impl.getModifiers())) throw new IllegalArgumentException(def.className + " is not public");
    impl.getConstructor(ComponentConfig.class);
    // ES-D25 point 3: a descriptor that breaks a rule of the capabilities is a fault of the component
    String broken = ComponentCapabilities.check(iface, def.capabilities);
    if (broken != null) throw new IllegalArgumentException("the capabilities break the contract: " + broken);
    // JT-D11 point 2: the Java contract class of a declared dependency is found, is a contract and has the contract id
    for (ConfigEntryDescription e : def.entries) {
      String name = def.entryClasses.get(e.name());
      if (name == null) continue;
      String what = "the config entry '" + e.name() + "' has the Interface " + name + ", which ";
      Class<?> dep;
      try {
        dep = Class.forName(name, false, loader);
      }
      catch (ClassNotFoundException | LinkageError ex) {
        throw new IllegalArgumentException(what + "is not found (" + ex + ")");
      }
      Contract contract = dep.isInterface() ? dep.getAnnotation(Contract.class) : null;
      if (contract == null) throw new IllegalArgumentException(what + "is not a contract: it is not an interface with @Contract");
      if (!contract.value().equals(e.contractId())) throw new IllegalArgumentException(what + "has the @Contract '"
        + contract.value() + "' and not the ContractId '" + e.contractId() + "' of the entry");
      if (dep.getClassLoader() == loader) throw new IllegalArgumentException(what + "is defined by the JAR in its own "
        + "class loader, and must be on the class path of the host");
    }
  }

  private ComponentDef parseComponent(JarInfo jar, Attributes main, String id, String contractId) {
    String prefix = "Tengri-Component-" + id + "-";
    String ifaceName = trimmed(main.getValue(prefix + "Interface"));
    String className = trimmed(main.getValue(prefix + "Class"));
    if (ifaceName == null) throw new IllegalArgumentException("no Interface header");
    if (className == null) throw new IllegalArgumentException("no Class header");
    Map<String, CapabilityValue> caps = parseCapabilities(main.getValue(prefix + "Capabilities"));
    Map<String, String> entryClasses = new LinkedHashMap<>();
    List<ConfigEntryDescription> entries = parseEntries(main, prefix, entryClasses);
    boolean autoStart = "true".equals(trimmed(main.getValue(prefix + "AutoStart")));
    return new ComponentDef(id, contractId, ifaceName, className, caps, entries, entryClasses, autoStart, jar, null);
  }

  private static List<ConfigEntryDescription> parseEntries(Attributes main, String prefix,
    Map<String, String> entryClasses) {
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
      // JH-D45 point 5: an unknown name raises the invalid-call error of ES-D34, never valueOf
      ConfigEntryKind kind = ConfigEntryKind.fromName(kindText);
      String description = trimmed(main.getValue(p + "Description"));
      if (description == null)
        throw new IllegalArgumentException("the config entry '" + name + "' has no Description");
      boolean required = bool(main.getValue(p + "Required"), name, "Required");
      boolean secret = bool(main.getValue(p + "Secret"), name, "Secret");
      String def = main.getValue(p + "Default");
      // JT-D9: the ContractId header is required for the kind instance and ignored for any other kind; JT-D13 point 1:
      // a missing one makes the component a failing candidate (the exception below is turned into its fault), not a skip
      String entryContractId = null;
      String filter = null;
      Boolean shared = null;
      if (kind == ConfigEntryKind.instance) {
        entryContractId = trimmed(main.getValue(p + "ContractId"));
        if (entryContractId == null)
          throw new IllegalArgumentException("the config entry '" + name + "' is of kind instance and has no ContractId");
        // JT-D11 point 1: the Java contract class, the filter and the shared flag (true when absent) of a dependency
        // JT-D14: -Interface is required for an instance entry; a missing one is a malformed header (a failing candidate)
        String iface = trimmed(main.getValue(p + "Interface"));
        if (iface == null)
          throw new IllegalArgumentException("the config entry '" + name + "' is of kind instance and has no Interface");
        entryClasses.put(name, iface);
        filter = trimmed(main.getValue(p + "Filter"));
        if (trimmed(main.getValue(p + "Shared")) != null) shared = bool(main.getValue(p + "Shared"), name, "Shared");
      }
      result.add(new ConfigEntryDescription(name, description, kind, required, secret, def, entryContractId, filter,
        shared));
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
  public DiscoverResult discover(String seed) throws DiscoverFailedException {
    synchronized (mLock) {
      Scan scan = scan(true);
      // JT-D10 point 2: a component that cannot be named is a fault that discover raises, with the JAR in the reason
      if (!scan.errors.isEmpty()) throw new DiscoverFailedException(String.join("; ", scan.errors));
      String newSeed = encodeSeed(folder(), scan);
      Seed old = decodeSeed(seed, folder());
      List<ComponentRef> components = new ArrayList<>();
      List<ComponentRef> removed = new ArrayList<>();
      if (old == null) {
        for (ComponentDef def : scan.components.values())
          components.add(def.ref());
        return new DiscoverResult(newSeed, components, removed, true);
      }
      for (ComponentDef def : scan.components.values()) {
        SeedComponent before = old.components.get(def.key());
        if (before == null || !before.equals(new SeedComponent(def.id, def.contractId, def.jar.key())))
          components.add(def.ref());
      }
      for (SeedComponent before : old.components.values())
        if (!scan.components.containsKey(keyOf(before.id, before.contractId)))
          removed.add(new ComponentRef(before.id, before.contractId));
      return new DiscoverResult(newSeed, components, removed, false);
    }
  }

  private record SeedComponent(String id, String contractId, String jarKey) {
  }

  private record Seed(Map<String, SeedComponent> components) {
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
    for (ComponentDef def : scan.components.values())
      sb.append("P\t").append(enc(def.id)).append('\t').append(enc(def.contractId)).append('\t')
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
      Map<String, SeedComponent> components = new LinkedHashMap<>();
      for (int i = 2; i < lines.length; i++) {
        if (lines[i].isEmpty()) continue;
        String[] c = lines[i].split("\t", -1);
        if (c[0].equals("P") && c.length == 4) {
          String id = dec(c[1]);
          components.put(keyOf(id, dec(c[2])), new SeedComponent(id, dec(c[2]), dec(c[3])));
        }
        else if (!(c[0].equals("J") && c.length == 4)) return null;
      }
      return new Seed(components);
    }
    catch (RuntimeException ex) {
      return null;
    }
  }

  private ComponentDef find(ComponentRef component) throws ComponentNotFoundException, ComponentFailedException {
    if (component == null) throw new ComponentNotFoundException(null);
    ComponentDef def = scan(false).components.get(keyOf(component.componentId(), component.contractId()));
    if (def == null) throw new ComponentNotFoundException(component.componentId());
    // JT-D10 point 1: a broken component is listed, and describe and start of it fail
    if (def.fault != null) throw new ComponentFailedException(def.id, def.fault);
    // JT-D13 point 2: an auto start that failed is a fault of the component
    String auto = mAutoFaults.get(def.jar.key() + "|" + def.key());
    if (auto != null) throw new ComponentFailedException(def.id, auto);
    return def;
  }

  @Override
  public ComponentDescription describe(ComponentRef component)
    throws ComponentNotFoundException, ComponentFailedException {
    synchronized (mLock) {
      folder();
      ComponentDef def = find(component);
      return new ComponentDescription(def.ref(), List.copyOf(def.entries), new LinkedHashMap<>(def.capabilities));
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

    final ComponentDef def;

    /** The capability values of this instance (EO-D23 point 4): the described values, or the answer of the object. */
    volatile Map<String, CapabilityValue> capabilities;

    ComponentConfig config;

    /** The real instance, which the constructor made; null after a failed restart (JH-D42 point 4). */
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

    Instance(String id, ComponentDef def, ComponentConfig config, Object target, Map<String, CapabilityValue> capabilities) {
      this.id = id;
      this.def = def;
      this.capabilities = capabilities;
      this.config = config;
      this.target = target;
      this.object = target;
    }

    InstanceRef toInstance() {
      return new InstanceRef(id, def.ref(), new LinkedHashMap<>(capabilities));
    }
  }

  private static ComponentConfig normalize(ComponentConfig config) {
    return config == null || config.settings() == null ? new ComponentConfig(Map.of()) : config;
  }

  private static void validate(ComponentDef def, ComponentConfig config) throws ConfigInvalidException {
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

  private Loader acquire(JarInfo jar) throws ComponentFailedException {
    Loader l = mLoaders.get(jar.key());
    if (l == null) {
      try {
        l = new Loader(mOpener.open(new URL[] {jar.path().toUri().toURL()}, JarShim.class.getClassLoader()));
      }
      catch (IOException ex) {
        throw new IoFailure(null, "Cannot open the component JAR " + jar.path() + ": " + ex, ex);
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


  /**
   * Gives an object that implements {@link TengriHandleAware} the handle of its instance (JH-D51 points 2 and 3): it is
   * called on the real object, after the object is made and before {@code start} returns, and again with the same handle
   * after a {@code restart}. The handle is made once, for the first object that needs it.
   *
   * @return the control of the handle of the instance, or null while no object has needed one
   */
  private TengriHandleControl attachHandle(ComponentDef def, Object object, TengriHandleControl existing,
    ComponentConfig config) throws ComponentFailedException {
    String id = def.id;
    if (!(TengriProxy.unwrap(object) instanceof TengriHandleAware aware)) return existing;
    TengriHandleControl control = existing;
    if (control == null) {
      Tengri tengri = mTengri;
      if (tengri == null)
        throw new ComponentFailedException(id, "The component needs a handle, and the shim has no Tengri object");
      control = tengri.newHandle();
    }
    // JH-D68: the object reads its dependencies from the config that it is made with
    control.bind(def.entries, config);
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
    if (inst.control != null) inst.control.bind(inst.def.entries, inst.config);
  }

  private Object construct(ComponentDef def, Loader loader, ComponentConfig config) throws ComponentFailedException {
    try {
      Class<?> impl = Class.forName(def.className, true, loader.loader);
      return impl.getConstructor(ComponentConfig.class).newInstance(config);
    }
    catch (InvocationTargetException ex) {
      Throwable cause = ex.getCause() == null ? ex : ex.getCause();
      throw new ComponentFailedException(def.id, cause.toString());
    }
    catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
      throw new ComponentFailedException(def.id, ex.toString());
    }
  }

  private Instance startInternal(ComponentDef def, ComponentConfig config)
    throws ComponentFailedException, ConfigInvalidException {
    ComponentConfig cfg = normalize(config);
    validate(def, cfg);
    Loader loader;
    synchronized (mLock) {
      loader = acquire(def.jar);
    }
    // JH-D52 point 1: the constructor, attach and reported run outside the lock
    Object object;
    try {
      object = construct(def, loader, cfg);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      releaseJar(def.jar);
      throw ex;
    }
    Map<String, CapabilityValue> caps;
    TengriHandleControl control = null;
    try {
      // JH-D51 point 2: the object gets its handle before start returns
      control = attachHandle(def, object, null, cfg);
      // EO-D23 point 1: the object answers before start returns
      caps = ComponentCapabilities.ask(def.id, object, def.capabilities);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      closeObject(object, def.id);
      if (control != null) control.close();
      releaseJar(def.jar);
      throw ex;
    }
    synchronized (mLock) {
      Instance inst = new Instance("i" + (++mCounter), def, cfg, object, caps);
      inst.control = control;
      inst.object = present(inst, object);
      inst.handle = TengriProxy.handle(inst.object).orElse(null);
      mInstances.put(inst.id, inst);
      return inst;
    }
  }

  private void releaseJar(JarInfo jar) {
    synchronized (mLock) {
      release(jar);
    }
  }

  private Loader loaderOf(ComponentDef def) {
    synchronized (mLock) {
      return mLoaders.get(def.jar.key());
    }
  }

  /** Closes a stray object (a failed start or restart): a failure is logged, because no stop is waiting for it. */
  private static void closeObject(Object object, String id) {
    try {
      closeOrFail(object, id);
    }
    catch (ComponentFailedException ex) {
      LOG.log(Level.WARNING, "The instance of " + id + " did not close: " + ex.reason());
    }
  }

  /** JH-D53 point 3: a close() that throws is a ComponentFailed, and the instance is gone all the same. */
  private static void closeOrFail(Object object, String id) throws ComponentFailedException {
    if (object instanceof AutoCloseable c) {
      try {
        c.close();
      }
      catch (Exception ex) {
        throw new ComponentFailedException(id, "close() failed: " + ex);
      }
    }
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
   * Closes the object of a detached instance, which runs component code, so call it without the lock, and releases its
   * class loader.
   */
  private void finish(Instance inst) throws ComponentFailedException {
    try {
      closeOrFail(inst.target, inst.id);
    }
    finally {
      // JH-D51 point 4: the handle works until the close() of the object has returned, or has failed
      try {
        if (inst.control != null) inst.control.close();
      }
      finally {
        releaseJar(inst.def.jar);
      }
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
      throw new ComponentFailedException(inst.def.id, "The instance is being restarted or reconfigured by another call");
    inst.busy = true;
  }

  private void endOperation(Instance inst) {
    synchronized (mLock) {
      inst.busy = false;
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
    ComponentDef def;
    synchronized (mLock) {
      folder();
      def = find(component);
    }
    // JH-D52 point 1: the constructor, attach and reported run outside the lock
    return startInternal(def, config).toInstance();
  }

  @Override
  public void stop(InstanceRef instance) throws ComponentFailedException {
    Instance inst;
    synchronized (mLock) {
      folder();
      inst = instance == null ? null : mInstances.get(instance.instanceId());
      if (inst == null) return;
      detach(inst);
    }
    // JH-D52 point 1: close() of the object runs outside the lock
    finish(inst);
  }

  @Override
  public void restart(InstanceRef instance)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException {
    Instance inst;
    synchronized (mLock) {
      folder();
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
      folder();
      inst = instance(instance);
      cfg = normalize(config);
      validate(inst.def, cfg);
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
    if (inst.control != null) inst.control.bind(inst.def.entries, cfg);
    try {
      object.reconfigure(cfg);
      // EO-D23 point 1: the object answers after a reconfigure
      caps = ComponentCapabilities.ask(inst.def.id, inst.target, inst.def.capabilities);
    }
    catch (ComponentFailedException ex) {
      rebind(inst);
      throw ex;
    }
    catch (Exception ex) {
      rebind(inst);
      throw new ComponentFailedException(inst.def.id, ex.toString());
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
    Loader loader = loaderOf(inst.def);
    Object made = construct(inst.def, loader, cfg);
    Map<String, CapabilityValue> caps;
    TengriHandleControl control = inst.control;
    try {
      // JH-D51 point 3: a new object gets the same handle
      control = attachHandle(inst.def, made, inst.control, cfg);
      // EO-D23 point 1: the new object answers after a restart and a reconfigure, from the described values
      caps = ComponentCapabilities.ask(inst.def.id, made, inst.def.capabilities);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      rebind(inst);
      closeObject(made, inst.id);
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
        closeObject(made, inst.id);
        throw new ComponentFailedException(inst.def.id, "The running calls did not finish within " + handle.waitLimit());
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
      closeObject(made, inst.id);
      if (control != null && inst.control == null) control.close();
      throw new ComponentFailedException(inst.def.id, "The instance was stopped during the call");
    }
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
   * and the new one is made with the config of the instance, answers {@code reported}, and is installed. It stops no other
   * instance (EO-D35 point 3). A failure after the old object is closed removes the instance as {@code stop} does
   * (JH-D69 point 1), and its proxy raises {@link IllegalStateException}. A failure before the old object is closed (the
   * running calls do not finish in time) keeps the old object and the instance (JH-D69 point 3).
   */
  private void restartInstance(Instance inst) throws ComponentFailedException {
    TengriProxy.Handle handle = inst.handle;
    if (handle != null) {
      handle.beginSwap();
      if (!handle.awaitDrained()) {
        handle.install(inst.target);
        throw new ComponentFailedException(inst.def.id, "The running calls did not finish within " + handle.waitLimit());
      }
    }
    closeObject(inst.target, inst.id);
    inst.target = null;
    Object made = null;
    try {
      Loader loader = loaderOf(inst.def);
      made = construct(inst.def, loader, inst.config);
      // JH-D51 point 3: the new object gets the same handle
      TengriHandleControl control = attachHandle(inst.def, made, inst.control, inst.config);
      // EO-D23 point 1: the new object answers after a restart
      Map<String, CapabilityValue> caps = ComponentCapabilities.ask(inst.def.id, made, inst.def.capabilities);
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
      if (gone) throw new ComponentFailedException(inst.def.id, "The instance was stopped during the call");
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (made != null) closeObject(made, inst.id);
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
    synchronized (mLock) {
      if (inst.stopped) return;
      detach(inst);
    }
    // JH-D52 point 1: close() runs outside the lock; inst.target is null, so only the handle and the jar are released
    finishQuietly(inst);
  }

  @Override
  public List<InstanceRef> running() {
    synchronized (mLock) {
      folder();
      List<InstanceRef> result = new ArrayList<>();
      for (Instance inst : mInstances.values())
        result.add(inst.toInstance());
      return result;
    }
  }

  @Override
  public Object resolve(InstanceRef instance) throws InstanceNotFoundException {
    synchronized (mLock) {
      folder();
      return instance(instance).object;
    }
  }

  /** Stops every instance, which closes the class loaders. */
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

  /**
   * @return the number of class loaders that are open now (for tests)
   */
  int openLoaders() {
    synchronized (mLock) {
      return mLoaders.size();
    }
  }
}
