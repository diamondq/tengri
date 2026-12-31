package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.ConfigTexts;
import com.diamondq.tengri.JavaShim;
import com.diamondq.tengri.ComponentCapabilities;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriProxy;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.ComponentFinder;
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
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimConfigDescription;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The HTTP shim: it reads the component files of a list of folders and serves them as a {@link JavaShim} (JP-D1).
 *
 * <p>
 * A component is one YAML file {@code <componentId>.yaml} that holds the descriptor of the component, which is {@code componentId},
 * {@code contractId} and the optional {@code capabilities}, and, under the key {@code binding}, the HTTP binding of
 * its contract (EH-D1). This class reads the descriptor part and checks that the {@code binding} key holds a map; the
 * binding itself is read by the calls of an instance.
 *
 * <p>
 * A broken file that gives a component id and a contract id is still listed, and {@code describe} and {@code start}
 * of it raise {@link ComponentFailedException}; a file that gives neither makes {@code discover} raise
 * {@link DiscoverFailedException}; a file or folder that cannot be read now goes to the listener of the host and is
 * read again at the next scan (JP-D19, EO-D47).
 *
 * <p>
 * The one config entry of the shim, {@code folders}, is read with {@link ConfigTexts#decode} (JP-D18, EO-D43): one
 * folder on each line, a line is not trimmed, an empty line is ignored, and a backslash is doubled, so a Windows path
 * is written with a forward slash ({@code C:/data}) or a doubled backslash. A line is used, and not a path separator,
 * because a folder name may hold any other character.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D19).
 */
public final class HttpShim
  implements JavaShim, TengriAware, AutoCloseable {

  /** The name of the one config entry of the shim (JP-D1). */
  public static final String ENTRY_FOLDERS = "folders";

  /** The key of the component id in a component file (EH-D1). */
  public static final String KEY_COMPONENT_ID = "componentId";

  /** The key of the contract id in a component file (EH-D1). */
  public static final String KEY_CONTRACT_ID = "contractId";

  /** The key of the capabilities in a component file (EH-D1). */
  public static final String KEY_CAPABILITIES = "capabilities";

  /** The key of the HTTP binding in a component file (EH-D1). */
  public static final String KEY_BINDING = "binding";

  /** The key of the defaults of the config entries in a component file (JP-D5). */
  public static final String KEY_DEFAULTS = "defaults";

  /** The key of the services that a component requires in a component file (JP-D13). */
  public static final String KEY_REQUIRES = "requires";

  /** The key of the Java interface of the component in a component file, for the Java shim only (JP-D7). */
  public static final String KEY_JAVA_INTERFACE = "javaInterface";

  /** The key of the adapter class of the component in a component file, for the Java shim only (JP-D7). */
  public static final String KEY_ADAPTER = "adapter";

  /** The config entry with the base URL of the server (JP-D2). */
  public static final String ENTRY_BASE_URL = "baseUrl";

  /** The config entry with the path of the trust store file (JP-D3). */
  public static final String ENTRY_TRUST_STORE = "trustStore";

  /** The config entry with the password of the trust store file, a secret (JP-D11). */
  public static final String ENTRY_TRUST_STORE_PASSWORD = "trustStorePassword";

  /** The config entry with the timeout in seconds (JP-D3). */
  public static final String ENTRY_TIMEOUT_SECONDS = "timeoutSeconds";

  /** The default of {@link #ENTRY_TIMEOUT_SECONDS} (JP-D3). */
  public static final String DEFAULT_TIMEOUT_SECONDS = "30";

  private static final Logger LOG = Logger.getLogger(HttpShim.class.getName());

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]+");

  /** The full id of a contract (ES-D30): a dotted lower-case namespace, a period and the contract name. */
  private static final Pattern FULL_CONTRACT_ID = Pattern.compile(
    "[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)*\\.[A-Z][A-Za-z0-9]*");

  /** The full id of the Service contract (EX-D4, ES-D30), which a required component implements. */
  private static final String SERVICE_CONTRACT_ID = "com.diamondq.tengri.service.Service";

  private static final String SEED_MAGIC = "tengri-http-seed-1";

  private final Object mLock = new Object();

  /** The Tengri object that holds the shim, or null before {@link #attach(Tengri)} (JH-D24). */
  private volatile Tengri mTengri;

  /** The folders in order, or null while the shim is not configured. */
  private List<Path> mFolders;

  /** Makes a shim that is not configured. */
  public HttpShim() {
  }

  // ---- shim config ----

  @Override
  public ShimConfigDescription describeShim() {
    return new ShimConfigDescription(List.of(new ConfigEntryDescription(ENTRY_FOLDERS,
      "The folders whose *.yaml component files (not those of their sub-folders) are read, one folder on each line",
      ConfigEntryKind.texts, true, false, null, null, null, null)));
  }

  @Override
  public void configShim(ShimConfig config) throws ConfigInvalidException {
    String value = config == null || config.settings() == null ? null : config.settings().get(ENTRY_FOLDERS);
    if (value == null || value.isBlank()) throw new ConfigInvalidException(ENTRY_FOLDERS, "The folders are missing");
    Set<Path> folders = new LinkedHashSet<>();
    List<String> lines;
    try {
      lines = ConfigTexts.decode(value);
    }
    catch (TengriException ex) {
      throw new ConfigInvalidException(ENTRY_FOLDERS, "Not a valid texts value: " + ex.getMessage());
    }
    for (String text : lines) {
      if (text.isEmpty()) continue;
      Path folder;
      try {
        folder = Path.of(text).toAbsolutePath().normalize();
      }
      catch (InvalidPathException ex) {
        throw new ConfigInvalidException(ENTRY_FOLDERS, "Not a valid path: " + text);
      }
      if (!Files.isDirectory(folder)) throw new ConfigInvalidException(ENTRY_FOLDERS, "Not a folder: " + text);
      folders.add(folder);
    }
    if (folders.isEmpty()) throw new ConfigInvalidException(ENTRY_FOLDERS, "The folders are missing");
    synchronized (mLock) {
      mFolders = List.copyOf(folders);
    }
  }

  private List<Path> folders() {
    List<Path> f = mFolders;
    if (f == null) throw new ShimNotConfiguredException();
    return f;
  }

  // ---- component files ----

  /** A component file as it was seen: its place and the state that the seed stands for. */
  private record FileInfo(Path path, long modified, long size) {

    String key() {
      return path + "|" + modified + "|" + size;
    }
  }

  /**
   * A component of a file. A broken one (EO-D47 point 1) has a {@code fault}: the text that {@code describe} and
   * {@code start} raise as {@link ComponentFailedException}, which names the file, the component and what is wrong.
   */
  private record ComponentDef(String id, String contractId, Map<String, CapabilityValue> capabilities,
    Map<String, String> defaults, Map<?, ?> binding, String javaInterface, String adapter, List<Require> requires, FileInfo file,
    String fault) {

    ComponentRef ref() {
      return new ComponentRef(id, contractId);
    }

    /** The key of the ref: the component id and the contract id. */
    String key() {
      return keyOf(id, contractId);
    }
  }

  private static String keyOf(String id, String contractId) {
    return id + "\u0000" + contractId;
  }

  /** A file that gives no usable component id or contract id (EO-D47 point 2): {@code discover} raises with it. */
  private static final class UnnamedFileException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    UnnamedFileException(String message) {
      super(message);
    }
  }

  /** A service that a component requires (JP-D13, JP-D14): the component id, the class of {@code Service} and {@code shared}. */
  private record Require(String component, Class<?> serviceInterface, boolean shared) {
  }

  private static final class Scan {

    /** The components by ref key, in the order of the folders and then of the file names. */
    final Map<String, ComponentDef> components = new LinkedHashMap<>();

    /** What makes {@code discover} raise {@link DiscoverFailedException}, each naming its file (EO-D47 point 2). */
    final List<String> errors = new ArrayList<>();
  }

  /**
   * Reads the folders.
   *
   * @param discovering true for {@code discover}, which reports a folder or a file that cannot be read now to the listener
   */
  private Scan scan(boolean discovering) {
    Scan result = new Scan();
    Map<String, ComponentDef> byId = new LinkedHashMap<>();
    Map<String, List<ComponentDef>> definitions = new LinkedHashMap<>();
    for (Path folder : folders()) {
      List<Path> files = new ArrayList<>();
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.yaml")) {
        for (Path p : stream)
          if (Files.isRegularFile(p)) files.add(p);
      }
      catch (IOException ex) {
        // EO-D47 point 3: it may be being copied, so it is read again at the next scan
        unreadable(folder, ex, discovering);
        continue;
      }
      Collections.sort(files);
      for (Path file : files) {
        FileInfo info;
        ComponentDef def;
        try {
          info = new FileInfo(file, Files.getLastModifiedTime(file).toMillis(), Files.size(file));
          def = read(info);
        }
        catch (UnnamedFileException ex) {
          result.errors.add("The component file '" + file + "' " + ex.getMessage());
          continue;
        }
        catch (IOException ex) {
          unreadable(file, ex, discovering);
          continue;
        }
        ComponentDef first = byId.putIfAbsent(def.id, def);
        ComponentDef kept = def;
        // EO-D47 point 1: the file that loses a duplicate id with another contract id is a failing candidate
        if (first != null && !def.contractId.equals(first.contractId) && def.fault == null)
          kept = failed(def.id, def.contractId, info, "the component id is already defined by '" + first.file.path()
            + "', with another contract id, and that file wins");
        definitions.computeIfAbsent(kept.key(), k -> new ArrayList<>()).add(kept);
      }
    }
    for (List<ComponentDef> defs : definitions.values()) {
      ComponentDef head = defs.get(0);
      if (defs.size() == 1) {
        result.components.put(head.key(), head);
        continue;
      }
      // EO-D52: a ref that two or more files define is listed once and fails, naming every file; none wins
      StringBuilder files = new StringBuilder();
      for (ComponentDef d : defs) {
        if (files.length() > 0) files.append(", ");
        files.append('\'').append(d.file.path()).append('\'');
      }
      result.components.put(head.key(), new ComponentDef(head.id, head.contractId, Map.of(), Map.of(), Map.of(), null, null,
        List.of(), head.file, "The component '" + head.id + "' with the contract '" + head.contractId + "' is defined by "
          + defs.size() + " files, " + files + ", and none of them wins"));
    }
    return result;
  }

  private void unreadable(Path source, IOException ex, boolean report) {
    if (!report) return;
    Tengri tengri = mTengri;
    if (tengri == null) LOG.log(Level.WARNING, "Cannot read " + source, ex);
    else tengri.listener().unreadable(source.toString(), ex);
  }

  private static ComponentDef failed(String id, String contractId, FileInfo info, String what) {
    return new ComponentDef(id, contractId, Map.of(), Map.of(), Map.of(), null, null, List.of(), info,
      "The component '" + id + "' of the file '" + info.path() + "' is broken: " + what);
  }

  /**
   * Reads a component file.
   *
   * @throws IOException when the file cannot be read now
   * @throws UnnamedFileException when the file gives no usable component id or contract id (EO-D47 point 2)
   */
  private static ComponentDef read(FileInfo info)
    throws IOException {
    LoaderOptions options = new LoaderOptions();
    options.setAllowDuplicateKeys(false);
    Object root;
    try (Reader reader = Files.newBufferedReader(info.path(), StandardCharsets.UTF_8)) {
      root = new Yaml(new SafeConstructor(options)).load(reader);
    }
    catch (CharacterCodingException | RuntimeException ex) {
      // the YAML reader wraps the failure of the read, which is not a fault of the file (EO-D47 point 3)
      if (ex.getCause() instanceof IOException io && !(io instanceof CharacterCodingException)) throw io;
      throw new UnnamedFileException("is not valid YAML text: " + ex.getMessage());
    }
    if (!(root instanceof Map<?, ?> map)) throw new UnnamedFileException("has no descriptor: it is not a map");
    String id = namingText(map, KEY_COMPONENT_ID);
    if (!ID.matcher(id).matches()) throw new UnnamedFileException("has a malformed component id '" + id + "'");
    String contractId = namingText(map, KEY_CONTRACT_ID);
    if (!FULL_CONTRACT_ID.matcher(contractId).matches()) throw new UnnamedFileException("has the contract id '" + contractId
      + "' that is not a full id, the namespace and the name, as com.diamondq.tengri.shim.Shim (ES-D30, EH-D11)");
    try {
      if (!(map.get(KEY_BINDING) instanceof Map<?, ?> binding)) throw new IllegalArgumentException("there is no binding map");
      String javaInterface = optionalText(map, KEY_JAVA_INTERFACE);
      Class<?> known = javaInterface == null ? null : knownInterface(javaInterface, contractId);
      BindingCheck.check(binding, known);
      Map<String, CapabilityValue> caps = capabilities(map.get(KEY_CAPABILITIES));
      // ES-D25 point 3: a descriptor that breaks a rule of the capabilities is a fault of the component
      String broken = ComponentCapabilities.check(known, caps);
      if (broken != null) throw new IllegalArgumentException("the capabilities break the contract: " + broken);
      ComponentDef def = new ComponentDef(id, contractId, caps, defaults(map.get(KEY_DEFAULTS)), binding, javaInterface,
        optionalText(map, KEY_ADAPTER), requires(map.get(KEY_REQUIRES)), info, null);
      // JP-D19 point 3: a name in defaults that is no config entry
      Set<String> names = new LinkedHashSet<>();
      for (ConfigEntryDescription e : entries(def))
        names.add(e.name());
      for (String name : def.defaults.keySet())
        if (!names.contains(name)) throw new IllegalArgumentException("the default '" + name + "' is no config entry");
      return def;
    }
    catch (RuntimeException ex) {
      return failed(id, contractId, info, ex.getMessage() == null ? ex.toString() : ex.getMessage());
    }
  }

  private static String namingText(Map<?, ?> map, String key) {
    Object v = map.get(key);
    if (!(v instanceof String s) || s.isBlank()) throw new UnnamedFileException("has no text '" + key + "'");
    return s.trim();
  }

  /** The Java interface of a file for the checks of the load (EH-D9), or null when it cannot be used here. */
  private static Class<?> knownInterface(String name, String contractId) {
    try {
      Class<?> c = Class.forName(name, false, HttpShim.class.getClassLoader());
      return c.isInterface() && hasContractId(c, contractId) ? c : null;
    }
    catch (ClassNotFoundException | LinkageError ex) {
      return null;
    }
  }

  /**
   * Reads the {@code requires} of a component file (JP-D13 point 1, JP-D14 point 1): a list of entries with {@code component},
   * {@code javaInterface} and the optional flag {@code shared}.
   *
   * @param value the YAML value, or null
   * @return the entries, empty for null
   * @throws IllegalArgumentException when it is malformed, or the class is not found, is not a contract or is not
   *   annotated {@code @Contract("com.diamondq.tengri.service.Service")}
   */
  static List<Require> requires(Object value) {
    List<Require> result = new ArrayList<>();
    if (value == null) return result;
    if (!(value instanceof List<?> list)) throw new IllegalArgumentException("the requires is not a list");
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> entry)) throw new IllegalArgumentException("a requires entry is not a map");
      String component = text(entry, "component");
      if (!ID.matcher(component).matches()) throw new IllegalArgumentException("the required component id '" + component
        + "' is malformed");
      String name = text(entry, KEY_JAVA_INTERFACE);
      boolean shared = true;
      Object flag = entry.get("shared");
      if (flag != null) {
        if (!(flag instanceof Boolean b)) throw new IllegalArgumentException("the shared of '" + component
          + "' is not a boolean");
        shared = b;
      }
      Class<?> c;
      try {
        c = Class.forName(name, true, HttpShim.class.getClassLoader());
      }
      catch (ClassNotFoundException | LinkageError ex) {
        throw new IllegalArgumentException("the class '" + name + "' of the required component '" + component
          + "' cannot be loaded");
      }
      if (!c.isInterface() || !hasContractId(c, SERVICE_CONTRACT_ID)) throw new IllegalArgumentException("the class '" + name
        + "' is not a contract annotated @Contract(\"" + SERVICE_CONTRACT_ID + "\")");
      result.add(new Require(component, c, shared));
    }
    return result;
  }

  private static String optionalText(Map<?, ?> map, String key) {
    return map.get(key) == null ? null : text(map, key);
  }

  /**
   * Reads the {@code defaults} of a component file (JP-D5): a map from the name of an entry to a text, a whole number or
   * a boolean, which is given as text.
   *
   * @param value the YAML value, or null
   * @return the defaults, empty for null
   * @throws IllegalArgumentException when it is not a map or a value is of another type
   */
  static Map<String, String> defaults(Object value) {
    Map<String, String> result = new LinkedHashMap<>();
    if (value == null) return result;
    if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException("the defaults are not a map");
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!(e.getKey() instanceof String name) || name.isBlank())
        throw new IllegalArgumentException("a default name is not text");
      Object v = e.getValue();
      if (v instanceof String || v instanceof Boolean || v instanceof Integer || v instanceof Long)
        result.put(name, v.toString());
      else throw new IllegalArgumentException("the default '" + name + "' is not a text, a whole number or a boolean");
    }
    return result;
  }

  private static String text(Map<?, ?> map, String key) {
    Object v = map.get(key);
    if (!(v instanceof String s) || s.isBlank()) throw new IllegalArgumentException("there is no text " + key);
    return s.trim();
  }

  /**
   * Reads the {@code capabilities} of a component file (ES-D5, ES-D13): a map of names to a boolean, a whole number, a
   * text or a list of texts.
   *
   * @param value the YAML value, or null
   * @return the capability values, empty for null
   * @throws IllegalArgumentException when it is not a map or a value is of another type
   */
  static Map<String, CapabilityValue> capabilities(Object value) {
    Map<String, CapabilityValue> result = new LinkedHashMap<>();
    if (value == null) return result;
    if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException("the capabilities are not a map");
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (!(e.getKey() instanceof String name) || name.isBlank())
        throw new IllegalArgumentException("a capability name is not text");
      Object v = e.getValue();
      CapabilityValue parsed;
      if (v instanceof Boolean b) parsed = new CapabilityValue(b, null, null, null);
      else if (v instanceof Integer || v instanceof Long) parsed = new CapabilityValue(null, ((Number) v).longValue(),
        null, null);
      else if (v instanceof String s) parsed = new CapabilityValue(null, null, s, null);
      else if (v instanceof List<?> list) {
        List<String> texts = new ArrayList<>();
        for (Object item : list) {
          if (!(item instanceof String s))
            throw new IllegalArgumentException("the capability '" + name + "' is a list with an item that is not text");
          texts.add(s);
        }
        parsed = new CapabilityValue(null, null, null, List.copyOf(texts));
      }
      else throw new IllegalArgumentException("the capability '" + name + "' is not a boolean, a whole number, a text "
        + "or a list of texts");
      result.put(name, parsed);
    }
    return result;
  }

  // ---- discover and describe ----

  @Override
  public DiscoverResult discover(String seed)
    throws DiscoverFailedException {
    synchronized (mLock) {
      Scan scan = scan(true);
      // EO-D47 point 2: a file that gives no component to attach to is a fault that discover raises
      if (!scan.errors.isEmpty()) throw new DiscoverFailedException(String.join("; ", scan.errors));
      String newSeed = encodeSeed(scan);
      Map<String, SeedComponent> old = decodeSeed(seed);
      List<ComponentRef> components = new ArrayList<>();
      List<ComponentRef> removed = new ArrayList<>();
      if (old == null) {
        for (ComponentDef def : scan.components.values())
          components.add(def.ref());
        return new DiscoverResult(newSeed, components, removed, true);
      }
      for (ComponentDef def : scan.components.values()) {
        SeedComponent before = old.get(def.key());
        if (before == null || !before.equals(new SeedComponent(def.id, def.contractId, def.file.key())))
          components.add(def.ref());
      }
      for (SeedComponent before : old.values())
        if (!scan.components.containsKey(keyOf(before.id, before.contractId)))
          removed.add(new ComponentRef(before.id, before.contractId));
      return new DiscoverResult(newSeed, components, removed, false);
    }
  }

  /** A component of an earlier scan: its id, its contract and the file (place, modification time and size). */
  private record SeedComponent(String id, String contractId, String fileKey) {
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  private static String dec(String s) {
    return URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  private static String encodeSeed(Scan scan) {
    StringBuilder sb = new StringBuilder(SEED_MAGIC).append('\n');
    for (ComponentDef def : scan.components.values())
      sb.append("P\t").append(enc(def.id)).append('\t').append(enc(def.contractId)).append('\t')
        .append(enc(def.file.key())).append('\n');
    return sb.toString();
  }

  /** Reads a seed; a null result means the seed is unknown or stale (not a seed of this shim). */
  private static Map<String, SeedComponent> decodeSeed(String seed) {
    if (seed == null || seed.isEmpty()) return null;
    try {
      String[] lines = seed.split("\n", -1);
      if (!lines[0].equals(SEED_MAGIC)) return null;
      Map<String, SeedComponent> components = new LinkedHashMap<>();
      for (int i = 1; i < lines.length; i++) {
        if (lines[i].isEmpty()) continue;
        String[] c = lines[i].split("\t", -1);
        if (!c[0].equals("P") || c.length != 4) return null;
        String id = dec(c[1]);
        components.put(keyOf(id, dec(c[2])), new SeedComponent(id, dec(c[2]), dec(c[3])));
      }
      return components;
    }
    catch (RuntimeException ex) {
      return null;
    }
  }

  private ComponentDef find(ComponentRef component)
    throws ComponentNotFoundException, ComponentFailedException {
    if (component == null) throw new ComponentNotFoundException(null);
    ComponentDef def = scan(false).components.get(keyOf(component.componentId(), component.contractId()));
    if (def == null) throw new ComponentNotFoundException(component.componentId());
    // EO-D47 point 1: a broken component is listed, and describe and start of it fail
    if (def.fault != null) throw new ComponentFailedException(def.id, def.fault);
    return def;
  }

  // ---- config entries (JP-D2, JP-D5) ----

  @Override
  public ComponentDescription describe(ComponentRef component)
    throws ComponentNotFoundException, ComponentFailedException {
    ComponentDef def;
    synchronized (mLock) {
      folders();
      def = find(component);
    }
    return new ComponentDescription(def.ref(), entries(def), new LinkedHashMap<>(def.capabilities));
  }

  /**
   * The config entries of a component (JP-D5): {@code baseUrl}, {@code trustStore}, {@code timeoutSeconds}, and each
   * entry that the binding names with {@code {config.name}}, with its default from the {@code defaults} of the file.
   */
  private static List<ConfigEntryDescription> entries(ComponentDef def) {
    Map<String, Boolean> named = new LinkedHashMap<>();
    collect(def.binding, false, false, named);
    List<ConfigEntryDescription> result = new ArrayList<>();
    result.add(new ConfigEntryDescription(ENTRY_BASE_URL, "The base URL of the server, an absolute http or https URL",
      ConfigEntryKind.text, def.requires.isEmpty(), false, def.defaults.get(ENTRY_BASE_URL), null, null, null));
    result.add(new ConfigEntryDescription(ENTRY_TRUST_STORE, "The path of the trust store file for TLS",
      ConfigEntryKind.text, false, false, def.defaults.get(ENTRY_TRUST_STORE), null, null, null));
    result.add(new ConfigEntryDescription(ENTRY_TRUST_STORE_PASSWORD, "The password of the trust store file",
      ConfigEntryKind.text, false, true, def.defaults.get(ENTRY_TRUST_STORE_PASSWORD), null, null, null));
    result.add(new ConfigEntryDescription(ENTRY_TIMEOUT_SECONDS, "The timeout of a request, in seconds",
      ConfigEntryKind.number, false, false, def.defaults.getOrDefault(ENTRY_TIMEOUT_SECONDS,
        DEFAULT_TIMEOUT_SECONDS), null, null, null));
    for (Map.Entry<String, Boolean> e : named.entrySet()) {
      String name = e.getKey();
      if (name.equals(ENTRY_BASE_URL) || name.equals(ENTRY_TRUST_STORE) || name.equals(ENTRY_TRUST_STORE_PASSWORD)
        || name.equals(ENTRY_TIMEOUT_SECONDS)) continue;
      result.add(new ConfigEntryDescription(name, "The config entry '" + name + "' of the binding", ConfigEntryKind.text,
        true, e.getValue(), def.defaults.get(name), null, null, null));
    }
    return result;
  }

  /**
   * Finds the {@code {config.name}} placeholders of a part of the binding. A name is secret (true in the result) when
   * every place that names it is a value of a {@code headers} map of a {@code request} (JP-D5 point 3).
   *
   * @param node the part of the binding
   * @param inRequest true when the node is the value of a {@code request} key
   * @param inHeaders true when the node is a {@code headers} map of a request, or a value in one
   * @param named the names found so far, with whether each is still secret
   */
  private static void collect(Object node, boolean inRequest, boolean inHeaders, Map<String, Boolean> named) {
    if (node instanceof String s) {
      Matcher m = HttpTransport.PLACEHOLDER.matcher(s);
      while (m.find()) {
        String name = m.group(1);
        if (name.startsWith(HttpTransport.CONFIG_PREFIX))
          named.merge(name.substring(HttpTransport.CONFIG_PREFIX.length()), inHeaders, (a, b) -> a && b);
      }
    }
    else if (node instanceof Map<?, ?> map) {
      for (Map.Entry<?, ?> e : map.entrySet()) {
        if (inHeaders) collect(e.getValue(), false, true, named);
        else {
          collect(e.getValue(), "request".equals(e.getKey()),inRequest && "headers".equals(e.getKey()), named);
        }
      }
    }
    else if (node instanceof List<?> list) {
      for (Object item : list)
        collect(item, false, false, named);
    }
  }

  /**
   * Applies a config over the defaults (JP-D5 point 4).
   *
   * @return the value of each entry that has one
   * @throws ConfigInvalidException for a required entry with no value, a {@code timeoutSeconds} that is not a positive
   *   whole number and a {@code baseUrl} that is not an absolute http or https URL
   */
  private static Map<String, String> effective(ComponentDef def, ComponentConfig config)
    throws ConfigInvalidException {
    Map<String, String> given = config == null || config.settings() == null ? Map.of() : config.settings();
    List<ConfigEntryDescription> entries = entries(def);
    Set<String> names = new LinkedHashSet<>();
    for (ConfigEntryDescription e : entries)
      names.add(e.name());
    for (String name : given.keySet())
      if (!names.contains(name)) LOG.log(Level.WARNING, "Component {0}: the config ''{1}'' is no config entry and is "
        + "ignored", new Object[] {def.id, name});
    Map<String, String> result = new LinkedHashMap<>();
    for (ConfigEntryDescription e : entries) {
      String value = given.get(e.name());
      if (value == null || value.isBlank()) value = e.defaultValue();
      if (value == null || value.isBlank()) {
        if (e.required()) throw new ConfigInvalidException(e.name(), "A value is required");
        continue;
      }
      result.put(e.name(), value);
    }
    String base = result.get(ENTRY_BASE_URL).trim();
    try {
      URI uri = new URI(base);
      String scheme = uri.getScheme();
      if (!uri.isAbsolute() || scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
        || uri.getHost() == null) throw new ConfigInvalidException(ENTRY_BASE_URL, "Not an absolute http or https URL: "
          + base);
    }
    catch (URISyntaxException ex) {
      throw new ConfigInvalidException(ENTRY_BASE_URL, "Not an absolute http or https URL: " + base);
    }
    result.put(ENTRY_BASE_URL, base);
    String timeout = result.get(ENTRY_TIMEOUT_SECONDS).trim();
    try {
      if (Long.parseLong(timeout) <= 0) throw new NumberFormatException();
    }
    catch (NumberFormatException ex) {
      throw new ConfigInvalidException(ENTRY_TIMEOUT_SECONDS, "Not a positive whole number: " + timeout);
    }
    result.put(ENTRY_TIMEOUT_SECONDS, timeout);
    if (result.containsKey(ENTRY_TRUST_STORE)) result.put(ENTRY_TRUST_STORE, result.get(ENTRY_TRUST_STORE).trim());
    return result;
  }

  // ---- instances (JP-D2, JP-D3, EO-D14, EO-D17) ----

  /** An instance that this shim started: its component, its capability values and its effective config. */
  private static final class Instance {

    final String id = UUID.randomUUID().toString();

    final ComponentDef def;

    final Map<String, CapabilityValue> capabilities;

    Map<String, String> config;

    /** The transport of the instance, or null once the instance is stopped. */
    volatile HttpTransport transport;

    /** The instance that {@code resolve} gave, or null before the first {@code resolve}. */
    Object object;

    /** The real instance, which {@link #object} wraps for a contract that returns instances (JH-D31). */
    Object target;

    /** The services that the instance uses (JP-D13), started by this instance. */
    List<Hold> holds = List.of();

    /** The handle of an instance made for a handle (EO-D36 point 3), or null for an instance of a component. */
    String handle;

    /** The proxy handler of an instance made for a handle, which sends its {@code release}, or null. */
    HttpProxy handler;

    /** The component reference of an instance made for a handle, or null for the reference of the component. */
    ComponentRef ref;

    /** True when the {@code baseUrl} of the config came from the services and not from the config (JP-D13 point 2). */
    boolean derived;

    Instance(ComponentDef pDef, Map<String, String> pConfig, HttpTransport pTransport) {
      def = pDef;
      capabilities = new LinkedHashMap<>(pDef.capabilities);
      config = pConfig;
      transport = pTransport;
    }

    /** The transport for a call; raises {@link HttpShimUnavailableException} when the instance is stopped. */
    HttpTransport transportForCall() {
      HttpTransport t = transport;
      if (t == null) throw new HttpShimUnavailableException("The instance " + id + " of the component '" + def.id
        + "' is stopped");
      return t;
    }

    InstanceRef view() {
      return new InstanceRef(id, ref != null ? ref : def.ref(), new LinkedHashMap<>(capabilities));
    }
  }

  /** The instances, by instance id, in the order of their start. */
  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  /**
   * Makes the check of {@code start} (JP-D2): the health request of the binding, or a connection to the base URL.
   * The network is used outside the lock.
   *
   * @return the transport that made the check, for the calls of the instance
   */
  private static HttpTransport open(ComponentDef def, Map<String, String> config)
    throws ComponentFailedException, ConfigInvalidException {
    HttpTransport transport = null;
    try {
      transport = new HttpTransport(config);
      transport.check(def.binding);
      return transport;
    }
    catch (HealthAuthenticationException ex) {
      transport.close();
      throw new AuthenticationFailedException(def.id);
    }
    catch (ConfigInvalidException ex) {
      if (transport != null) transport.close();
      throw ex;
    }
    catch (IOException | GeneralSecurityException | RuntimeException ex) {
      if (transport != null) transport.close();
      String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getClass().getSimpleName() + ": "
        + ex.getMessage();
      throw new ComponentFailedException(def.id, reason);
    }
  }

  private Instance instance(InstanceRef instance)
    throws InstanceNotFoundException {
    String id = instance == null ? null : instance.instanceId();
    Instance found;
    synchronized (mLock) {
      folders();
      found = id == null ? null : mInstances.get(id);
    }
    if (found == null) throw new InstanceNotFoundException(id);
    return found;
  }

  @Override
  public InstanceRef start(ComponentRef component, ComponentConfig config)
    throws ComponentNotFoundException, ComponentFailedException, ConfigInvalidException {
    ComponentDef def;
    synchronized (mLock) {
      folders();
      def = find(component);
    }
    List<Hold> holds = acquire(def, List.of());
    Map<String, String> effective;
    HttpTransport transport;
    boolean derived = !def.requires.isEmpty() && !hasBase(def, config);
    try {
      effective = effective(def, withBase(def, config, derived, holds));
      transport = open(def, effective);
    }
    catch (ComponentFailedException | ConfigInvalidException | RuntimeException ex) {
      releaseAll(holds);
      throw ex;
    }
    Instance made = new Instance(def, effective, transport);
    made.holds = holds;
    made.derived = derived;
    try {
      // EO-D23 point 1, JP-D17 point 3: the instance answers for its capabilities before start returns
      askCapabilities(made);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      release(made);
      throw ex;
    }
    synchronized (mLock) {
      mInstances.put(made.id, made);
      return made.view();
    }
  }

  /**
   * Asks the instance of an instance for its own capability values (EO-D33, EH-D10, JP-D17 point 3) through the
   * {@code report} entry of its binding, which makes its proxy a {@code TengriCapabilityReporter}. The answer replaces
   * the whole set. With no answer, the described values stand. A binding with no {@code report} gives no answer.
   *
   * @throws ComponentFailedException when the described values do not fit the typed record, or the call fails
   */
  private void askCapabilities(Instance instance)
    throws ComponentFailedException {
    ComponentDef def = instance.def;
    // with no answer, the described values stand, also after an earlier answer (EO-D23 point 2)
    synchronized (mLock) {
      instance.capabilities.clear();
      instance.capabilities.putAll(def.capabilities);
    }
    if (def.javaInterface == null && def.adapter == null) return;
    Object object;
    try {
      synchronized (mLock) {
        ensureObject(instance);
        object = instance.target;
      }
    }
    catch (TengriException ex) {
      // the component has no usable Java object: there is nothing to ask, and resolve reports the reason
      LOG.log(Level.FINE, "Component " + def.id + " has no Java object to ask for its capabilities", ex);
      return;
    }
    Map<String, CapabilityValue> result = ComponentCapabilities.ask(def.id, object, def.capabilities);
    synchronized (mLock) {
      instance.capabilities.clear();
      instance.capabilities.putAll(result);
    }
  }

  /**
   * Makes the ordinary instance for a handle that a method of {@code issuer} returned (EO-D36 point 3, JP-D17 point 1).
   * It has its own instance id, its own transport, made from the config of the instance that returned it, and the
   * described values of the contract, which its {@code report} entry may replace (EO-D36 point 4). It is listed by
   * {@code running}, and stopped, restarted and reconfigured as any other: the stop, restart and reconfigure of the
   * instance that returned it do not touch it (EO-D35 point 3). When its capabilities call fails, the handle is
   * released and the call that returned it fails.
   *
   * @return the object of the new instance, which the host knows
   */
  private Object newHandleInstance(Instance issuer, String name, Class<?> iface, Map<?, ?> nestedBinding,
    String handle, Map<?, ?> release) {
    Map<String, String> config;
    synchronized (mLock) {
      config = issuer.config;
    }
    HttpTransport transport;
    try {
      transport = new HttpTransport(config);
    }
    catch (IOException | GeneralSecurityException | ConfigInvalidException | RuntimeException ex) {
      throw new TengriException("The instance for the handle '" + handle + "' of " + issuer.def.id + " cannot be made: "
        + ex, ex);
    }
    Instance made = new Instance(issuer.def, config, transport);
    made.handle = handle;
    made.ref = new ComponentRef(issuer.def.id + "/" + name, issuer.def.contractId);
    HttpProxy handler = new HttpProxy(issuer.def.id + "/" + name, iface, nestedBinding, made::transportForCall, handle,
      release, (n, type, nested, h, r) -> newHandleInstance(made, n, type, nested, h, r));
    made.handler = handler;
    made.target = HttpProxy.newProxy(iface, nestedBinding, handler, false);
    made.object = wrap(iface, made.target, made);
    try {
      // EO-D33, EO-D36 point 4: the new instance answers with its own described values, before the call returns
      askCapabilities(made);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      release(made);
      if (ex instanceof RuntimeException runtime) throw runtime;
      throw new TengriException(ex.getMessage(), ex);
    }
    synchronized (mLock) {
      mInstances.put(made.id, made);
    }
    return made.target;
  }

  // ---- required services (JP-D13, JP-D14) ----

  /** A service that an instance uses: the finder, the instance of the service and the entry that asked for it. */
  private record Hold(Require require, ComponentFinder<Object> finder, InstanceEntry<Object> service) {

    /** Stops the service instance. The process shim ends the process with its last user (EX-D4 point 3). */
    void stop() {
      try {
        finder.stop(service);
      }
      catch (RuntimeException ex) {
        LOG.log(Level.WARNING, "The required service " + require.component + " was not stopped", ex);
      }
    }

    boolean runs() {
      String id = service.ref().instanceId();
      try {
        for (InstanceEntry<Object> i : finder.find("(componentId=" + require.component + ")"))
          if (i.ref().instanceId().equals(id)) return true;
      }
      catch (RuntimeException ex) {
        LOG.log(Level.WARNING, "Cannot list the required service " + require.component, ex);
      }
      return false;
    }
  }

  @Override
  public void attach(Tengri tengri) {
    mTengri = tengri;
  }

  private static boolean hasBase(ComponentDef def, ComponentConfig config) {
    String given = config == null || config.settings() == null ? null : config.settings().get(ENTRY_BASE_URL);
    if (given != null && !given.isBlank()) return true;
    String dflt = def.defaults.get(ENTRY_BASE_URL);
    return dflt != null && !dflt.isBlank();
  }

  /**
   * Starts the services that a component requires, and keeps those of {@code live} that still run (JP-D13 point 2).
   *
   * @param live the services that the instance holds, which are reused when they run
   * @return one hold for each entry of {@code requires}, in order
   * @throws ComponentFailedException when the shim has no Tengri object, or a service is not found or fails to start; the
   *   services started here are stopped
   */
  private List<Hold> acquire(ComponentDef def, List<Hold> live)
    throws ComponentFailedException {
    List<Hold> result = new ArrayList<>();
    if (def.requires.isEmpty()) return result;
    Tengri tengri = mTengri;
    if (tengri == null) throw new ComponentFailedException(def.id, "The component requires a service, and the shim was not "
      + "given the Tengri object");
    try {
      for (Require r : def.requires) {
        Hold kept = null;
        for (Hold h : live)
          if (h.require == r && h.runs()) kept = h;
        if (kept != null) {
          result.add(kept);
          continue;
        }
        result.add(start(tengri, def, r));
      }
    }
    catch (ComponentFailedException | RuntimeException ex) {
      for (Hold h : result)
        if (!live.contains(h)) h.stop();
      throw ex;
    }
    return result;
  }

  @SuppressWarnings("unchecked")
  private static Hold start(Tengri tengri, ComponentDef def, Require r)
    throws ComponentFailedException {
    try {
      ComponentFinder<Object> finder = tengri.finder((Class<Object>) r.serviceInterface);
      ComponentConfig config = new ComponentConfig(r.shared ? Map.of() : Map.of("shared", "false"));
      Optional<InstanceEntry<Object>> got = finder.acquire("(componentId=" + r.component + ")", StartPolicy.ALWAYS, config);
      if (got.isEmpty()) throw new ComponentFailedException(def.id, "The required component '" + r.component
        + "' is not found");
      return new Hold(r, finder, got.get());
    }
    catch (TengriException ex) {
      throw new ComponentFailedException(def.id, "The required component '" + r.component + "' did not start: "
        + ex.getMessage());
    }
  }

  /** The {@code baseUrl} that the first service gives, or null (JP-D13 point 2). */
  private static String serviceBase(ComponentDef def, List<Hold> holds)
    throws ComponentFailedException {
    for (Hold h : holds) {
      try {
        Object endpoints = h.require.serviceInterface.getMethod("endpoints").invoke(h.service.instance());
        if (endpoints instanceof Map<?, ?> map && map.get(ENTRY_BASE_URL) instanceof String s && !s.isBlank())
          return s.trim();
      }
      catch (InvocationTargetException ex) {
        throw new ComponentFailedException(def.id, "The required component '" + h.require.component + "' failed in endpoints(): "
          + ex.getCause());
      }
      catch (ReflectiveOperationException | RuntimeException ex) {
        throw new ComponentFailedException(def.id, "Cannot call endpoints() of the required component '" + h.require.component
          + "': " + ex);
      }
    }
    return null;
  }

  /**
   * Gives the config the {@code baseUrl} of the services when it has none of its own (JP-D13 point 2).
   *
   * @throws ConfigInvalidException when neither gives a {@code baseUrl} (JP-D13 point 3)
   */
  private static ComponentConfig withBase(ComponentDef def, ComponentConfig config, boolean derived, List<Hold> holds)
    throws ComponentFailedException, ConfigInvalidException {
    if (!derived) return config;
    String base = serviceBase(def, holds);
    if (base == null) throw new ConfigInvalidException(ENTRY_BASE_URL, "The config has no baseUrl, and the required "
      + "service gives none");
    Map<String, String> settings = new LinkedHashMap<>();
    if (config != null && config.settings() != null) settings.putAll(config.settings());
    settings.put(ENTRY_BASE_URL, base);
    return new ComponentConfig(settings);
  }

  private static void releaseAll(List<Hold> holds) {
    for (Hold h : holds)
      h.stop();
  }

  @Override
  public void stop(InstanceRef instance) {
    Instance removed = null;
    synchronized (mLock) {
      folders();
    }
    String id = instance == null ? null : instance.instanceId();
    // EO-D35 point 3: only this stop ends the instance, and no other instance stops with it
    synchronized (mLock) {
      if (id != null) removed = mInstances.remove(id);
    }
    if (removed != null) release(removed);
  }

  /**
   * Sends the {@code release} of an instance made for a handle (EO-D36 point 3), closes the transport of an instance
   * that is no longer kept, and stops its services; its calls then raise HttpShimUnavailable.
   */
  private static void release(Instance instance) {
    if (instance.handler != null) instance.handler.release();
    HttpTransport transport = instance.transport;
    instance.transport = null;
    if (transport != null) transport.close();
    // JP-D13 point 4: the services that the instance started stop with it
    releaseAll(instance.holds);
    instance.holds = List.of();
  }

  @Override
  public void restart(InstanceRef instance)
    throws InstanceNotFoundException, ComponentFailedException, ConfigInvalidException {
    Instance found = instance(instance);
    Map<String, String> config;
    List<Hold> live;
    boolean derived;
    synchronized (mLock) {
      config = found.config;
      live = found.holds;
      derived = found.derived;
    }
    // JP-D13 point 4: a service that no longer runs is started again; an instance for a handle uses none
    List<Hold> holds = found.handle != null ? List.of() : acquire(found.def, live);
    HttpTransport made;
    try {
      if (derived) {
        // the service may have a new base URL
        String base = serviceBase(found.def, holds);
        if (base == null) throw new ConfigInvalidException(ENTRY_BASE_URL, "The required service gives no baseUrl");
        config = new LinkedHashMap<>(config);
        config.put(ENTRY_BASE_URL, base);
      }
      // EO-D20: the stored config may no longer open (the trust store file changed), which is ConfigInvalid
      made = open(found.def, config);
    }
    catch (ComponentFailedException | ConfigInvalidException | RuntimeException ex) {
      releaseFresh(holds, live);
      throw ex;
    }
    switchTo(found, config, made, holds, derived, live);
  }

  /**
   * Gives an instance the new config, services and transport, asks it for its capabilities (EO-D23 point 1) and, when
   * that fails, puts the old ones back and closes the new transport and the new services (EO-D30 point 2). On success
   * the old transport closes (EO-D36 point 3).
   */
  private void switchTo(Instance found, Map<String, String> config, HttpTransport made, List<Hold> holds,
    boolean derived, List<Hold> live)
    throws InstanceNotFoundException, ComponentFailedException {
    Previous previous;
    try {
      previous = swap(found, config, made, holds, derived);
    }
    catch (InstanceNotFoundException ex) {
      releaseFresh(holds, live);
      throw ex;
    }
    try {
      askCapabilities(found);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      // EO-D30 point 2: the instance keeps its old config, transport, services and capability values
      synchronized (mLock) {
        found.config = previous.config;
        found.holds = previous.holds;
        found.derived = previous.derived;
        found.transport = previous.transport;
        found.capabilities.clear();
        found.capabilities.putAll(previous.capabilities);
      }
      made.close();
      releaseFresh(holds, live);
      throw ex;
    }
    // EO-D35 point 3: no instance stops with this one, and the old transport is no longer kept
    if (previous.transport != null) previous.transport.close();
  }

  @Override
  public void reconfigure(InstanceRef instance, ComponentConfig config)
    throws InstanceNotFoundException, ComponentFailedException, ConfigInvalidException {
    Instance found = instance(instance);
    List<Hold> live;
    synchronized (mLock) {
      live = found.holds;
    }
    List<Hold> holds = found.handle != null ? List.of() : acquire(found.def, live);
    boolean derived = found.handle == null && !found.def.requires.isEmpty() && !hasBase(found.def, config);
    Map<String, String> effective;
    HttpTransport made;
    try {
      effective = effective(found.def, withBase(found.def, config, derived, holds));
      made = open(found.def, effective);
    }
    catch (ComponentFailedException | ConfigInvalidException | RuntimeException ex) {
      releaseFresh(holds, live);
      throw ex;
    }
    switchTo(found, effective, made, holds, derived, live);
  }

  /** Stops the services that {@code acquire} started, and not those that the instance already held. */
  private static void releaseFresh(List<Hold> holds, List<Hold> live) {
    for (Hold h : holds)
      if (!live.contains(h)) h.stop();
  }

  /** What an instance had before a swap, to put back when the capabilities call fails (EO-D30). */
  private record Previous(Map<String, String> config, List<Hold> holds, boolean derived, HttpTransport transport,
    Map<String, CapabilityValue> capabilities) {
  }

  /** Gives an instance the config, the services and the transport that passed the check; the old transport stays open. */
  private Previous swap(Instance found, Map<String, String> config, HttpTransport transport, List<Hold> holds,
    boolean derived)
    throws InstanceNotFoundException {
    synchronized (mLock) {
      if (!mInstances.containsKey(found.id)) {
        transport.close();
        throw new InstanceNotFoundException(found.id);
      }
      Previous previous = new Previous(found.config, found.holds, found.derived, found.transport,
        new LinkedHashMap<>(found.capabilities));
      found.config = config;
      found.holds = holds;
      found.derived = derived;
      found.transport = transport;
      return previous;
    }
  }

  @Override
  public List<InstanceRef> running() {
    synchronized (mLock) {
      folders();
      List<InstanceRef> result = new ArrayList<>();
      for (Instance i : mInstances.values())
        result.add(i.view());
      return result;
    }
  }

  @Override
  public Object resolve(InstanceRef instance)
    throws InstanceNotFoundException {
    Instance found = instance(instance);
    synchronized (mLock) {
      ensureObject(found);
      return found.object;
    }
  }

  /**
   * Makes the object of an instance when it has none, and wraps it for a contract that is marked
   * {@code @ReturnsInstance}, so that a component that a method returns is turned into the proxy of its instance, as
   * the host knows it (EO-D36 point 1, JH-D49 point 1). Call it with the lock.
   */
  private void ensureObject(Instance instance) {
    if (instance.object != null) return;
    Object target = makeObject(instance);
    Class<?> iface = instance.def.javaInterface == null ? null : loadInterface(instance.def,
      instance.def.javaInterface);
    instance.target = target;
    instance.object = iface == null || !iface.isInstance(target) ? target : wrap(iface, target, instance);
  }

  private <T> Object wrap(Class<T> iface, Object target, Instance instance) {
    // JH-D41: the JT-I8 and JE-I8 shims keep one stable proxy per instance, but this shim has no in-place swap in
    // the design, so it keeps the real object for a contract with nothing to hand over or to check
    if (!TengriProxy.isMarked(iface)) return target;
    return TengriProxy.wrap(iface, iface.cast(target), () -> {
      synchronized (mLock) {
        return mInstances.get(instance.id) == instance;
      }
    }, TengriProxy.known(() -> mTengri));
  }

  /**
   * Makes the Java object of an instance (JP-D4, JP-D7): the adapter, or a proxy of the Java interface.
   *
   * @throws TengriException when the file names no usable class
   */
  private Object makeObject(Instance instance) {
    ComponentDef def = instance.def;
    Class<?> iface = null;
    if (def.javaInterface != null) iface = loadInterface(def, def.javaInterface);
    if (def.adapter != null) return makeAdapter(instance, iface);
    if (iface == null) throw new TengriException("The component file " + def.file.path() + " names neither '"
      + KEY_JAVA_INTERFACE + "' nor '" + KEY_ADAPTER + "', so the component has no Java object");
    HttpProxy handler = new HttpProxy(def.id, iface, def.binding, instance::transportForCall, null, null,
      (name, type, nested, handle, release) -> newHandleInstance(instance, name, type, nested, handle, release));
    return HttpProxy.newProxy(iface, def.binding, handler, false);
  }

  private static Class<?> loadInterface(ComponentDef def, String name) {
    Class<?> c = load(def, name);
    if (!c.isInterface()) throw new TengriException("The class '" + name + "' of the component '" + def.id
      + "' is not a contract");
    if (!hasContractId(c, def.contractId)) throw new TengriException("The contract '" + name + "' of the component '"
      + def.id + "' is not annotated @Contract(\"" + def.contractId + "\")");
    return c;
  }

  private static boolean hasContractId(Class<?> c, String contractId) {
    Contract annotation = c.getAnnotation(Contract.class);
    return annotation != null && annotation.value().equals(contractId);
  }

  private static Class<?> load(ComponentDef def, String name) {
    try {
      return Class.forName(name, true, HttpShim.class.getClassLoader());
    }
    catch (ClassNotFoundException | LinkageError ex) {
      throw new TengriException("The class '" + name + "' of the component '" + def.id + "' cannot be loaded: " + ex, ex);
    }
  }

  /** Makes the adapter of a component with the effective config of the instance, secrets included (JP-D7 point 2). */
  private static Object makeAdapter(Instance instance, Class<?> iface) {
    ComponentDef def = instance.def;
    Class<?> c = load(def, def.adapter);
    if (iface != null && !iface.isAssignableFrom(c)) throw new TengriException("The adapter '" + def.adapter
      + "' of the component '" + def.id + "' does not implement " + iface.getName());
    if (iface == null && !implementsContractId(c, def.contractId)) throw new TengriException("The adapter '"
      + def.adapter + "' of the component '" + def.id + "' does not implement a contract annotated @Contract(\""
      + def.contractId + "\")");
    try {
      return c.getConstructor(ComponentConfig.class).newInstance(new ComponentConfig(new LinkedHashMap<>(instance.config)));
    }
    catch (InvocationTargetException ex) {
      throw new TengriException("The adapter '" + def.adapter + "' of the component '" + def.id + "' failed to start: "
        + ex.getCause(), ex.getCause());
    }
    catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
      throw new TengriException("The adapter '" + def.adapter + "' of the component '" + def.id + "' cannot be made, "
        + "it needs a public constructor with one ComponentConfig parameter: " + ex, ex);
    }
  }

  private static boolean implementsContractId(Class<?> c, String contractId) {
    for (Class<?> k = c; k != null; k = k.getSuperclass()) {
      if (hasContractId(k, contractId)) return true;
      for (Class<?> i : k.getInterfaces())
        if (implementsContractId(i, contractId)) return true;
    }
    return false;
  }

  /** Drops every instance. The servers are not touched (JP-D3), but the services that an instance started are stopped. */
  @Override
  public void close() {
    // EO-D35 point 3: the close of the host ends every instance, and each instance for a handle sends its release
    List<Instance> dropped;
    synchronized (mLock) {
      dropped = new ArrayList<>(mInstances.values());
      mInstances.clear();
    }
    for (Instance i : dropped)
      release(i);
  }
}
