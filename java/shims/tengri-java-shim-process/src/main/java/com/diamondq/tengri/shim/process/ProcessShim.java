package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.JavaShim;
import com.diamondq.tengri.InstanceChildren;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriAware;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.Contract;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.NotRestartableException;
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
import java.lang.reflect.Proxy;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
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
 * The process shim: it reads the component files of a list of folders and serves them as a {@link JavaShim}
 * (JX-D1).
 *
 * <p>
 * A component is one YAML file {@code <componentId>.yaml} that holds the descriptor of the component, which is {@code componentId},
 * {@code contractId} and the optional {@code capabilities}, and, under the key {@code binding}, a map with
 * {@code methods} or {@code service} (EX-D1, EX-D4). This class reads the descriptor and checks that shape, describes
 * the config entries of a component (JX-D2) and keeps the instances: {@code start} resolves the program (EX-D3) and makes
 * the health check. {@code resolve} gives the proxy of the Java interface, or the adapter class, of the component (JX-D3),
 * whose calls run one process by the binding of the method (EX-D5, EX-D6, see {@link ProcessProxy}). A service
 * binding keeps one process for the life of its instances, counted by their users (EX-D4, EX-D8, JX-D4, JX-D8, see
 * {@link ServiceProcess} and {@link ServiceProxy}).
 *
 * <p>
 * The one config entry of the shim, {@code folders}, is a text with one folder on each line; blank lines are ignored.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D19).
 */
public final class ProcessShim
  implements JavaShim, TengriAware, AutoCloseable {

  /** The name of the one config entry of the shim (JX-D1). */
  public static final String ENTRY_FOLDERS = "folders";

  /** The key of the component id in a component file (EX-D1). */
  public static final String KEY_COMPONENT_ID = "componentId";

  /** The key of the contract id in a component file (EX-D1). */
  public static final String KEY_CONTRACT_ID = "contractId";

  /** The key of the capabilities in a component file (EX-D1). */
  public static final String KEY_CAPABILITIES = "capabilities";

  /** The key of the process binding in a component file (EX-D1). */
  public static final String KEY_BINDING = "binding";

  /** The key of the methods in the binding (EX-D1). */
  public static final String KEY_METHODS = "methods";

  /** The key of the defaults of the config entries in a component file (JX-D2 point 1). */
  public static final String KEY_DEFAULTS = "defaults";

  /** The optional config entry with the working directory of the instance (EX-D2, JX-D2). */
  public static final String ENTRY_WORK_DIR = "workDir";

  /** The optional config entry with the folders searched for a bare program name, one on each line (EX-D3). */
  public static final String ENTRY_PROGRAM_SEARCH_PATH = "programSearchPath";

  /** The optional flag config entry that adds the host's PATH to the search, false by default (EX-D3). */
  public static final String ENTRY_INHERIT_PATH = "inheritPath";

  /** The optional flag config entry of a service component: whether other instances may use its process (JX-D8 point 1). */
  public static final String ENTRY_SHARED = "shared";

  /** The key of the Java interface of the component in a component file, for the Java shim only (JP-D7 point 1). */
  public static final String KEY_JAVA_INTERFACE = "javaInterface";

  /** The key of the adapter class of the component in a component file, for the Java shim only (JP-D7 point 2, JX-D3). */
  public static final String KEY_ADAPTER = "adapter";

  /** The key of the service in the binding (EX-D4). */
  public static final String KEY_SERVICE = "service";

  private static final Logger LOG = Logger.getLogger(ProcessShim.class.getName());

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]+");

  private static final String SEED_MAGIC = "tengri-process-seed-1";

  private final Object mLock = new Object();

  /** The folders in order, or null while the shim is not configured. */
  private List<Path> mFolders;

  /** Makes a shim that is not configured. */
  public ProcessShim() {
  }

  // ---- shim config (JX-D1) ----

  @Override
  public ShimConfigDescription describeShim() {
    return new ShimConfigDescription(List.of(new ConfigEntryDescription(ENTRY_FOLDERS,
      "The folders whose *.yaml component files (not those of their sub-folders) are read, one folder on each line",
      ConfigEntryKind.texts, true, false, null)));
  }

  @Override
  public void configShim(ShimConfig config)
    throws ConfigInvalidException {
    String value = config == null || config.settings() == null ? null : config.settings().get(ENTRY_FOLDERS);
    if (value == null || value.isBlank()) throw new ConfigInvalidException(ENTRY_FOLDERS, "The folders are missing");
    Set<Path> folders = new LinkedHashSet<>();
    for (String line : value.split("\\R", -1)) {
      String text = line.trim();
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

  // ---- component files (EX-D1, JX-D1) ----

  /** A component file as it was seen: its place and the state that the seed stands for. */
  private record FileInfo(Path path, long modified, long size) {

    String key() {
      return path + "|" + modified + "|" + size;
    }
  }

  private record ComponentDef(String id, String contractId, Map<String, CapabilityValue> capabilities,
    Map<String, String> defaults, Map<?, ?> binding, String javaInterface, String adapter, FileInfo file) {

    ComponentRef ref() {
      return new ComponentRef(id, contractId);
    }
  }

  private static final class Scan {

    final Map<String, ComponentDef> components = new LinkedHashMap<>();
  }

  private Scan scan() {
    Scan result = new Scan();
    for (Path folder : folders()) {
      List<Path> files = new ArrayList<>();
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.yaml")) {
        for (Path p : stream)
          if (Files.isRegularFile(p)) files.add(p);
      }
      catch (IOException ex) {
        LOG.log(Level.WARNING, "Cannot read the component folder " + folder, ex);
        continue;
      }
      Collections.sort(files);
      for (Path file : files) {
        FileInfo info;
        try {
          info = new FileInfo(file, Files.getLastModifiedTime(file).toMillis(), Files.size(file));
        }
        catch (IOException ex) {
          LOG.log(Level.WARNING, "Cannot read the component file " + file, ex);
          continue;
        }
        ComponentDef def;
        try {
          def = read(info);
        }
        catch (IOException | RuntimeException ex) {
          LOG.log(Level.WARNING, "Component file {0} is skipped: {1}", new Object[] {file, ex.getMessage()});
          continue;
        }
        ComponentDef first = result.components.get(def.id);
        if (first == null) result.components.put(def.id, def);
        else LOG.log(Level.WARNING, "Component file {0}: the component id ''{1}'' is already defined by {2}, which wins; "
          + "this file is skipped", new Object[] {file, def.id, first.file.path()});
      }
    }
    return result;
  }

  private static ComponentDef read(FileInfo info)
    throws IOException {
    LoaderOptions options = new LoaderOptions();
    options.setAllowDuplicateKeys(false);
    Object root;
    try (Reader reader = Files.newBufferedReader(info.path(), StandardCharsets.UTF_8)) {
      root = new Yaml(new SafeConstructor(options)).load(reader);
    }
    if (!(root instanceof Map<?, ?> map)) throw new IllegalArgumentException("the file is not a map");
    String id = text(map, KEY_COMPONENT_ID);
    if (!ID.matcher(id).matches()) throw new IllegalArgumentException("the component id '" + id + "' is malformed");
    String contractId = text(map, KEY_CONTRACT_ID);
    if (!ID.matcher(contractId).matches())
      throw new IllegalArgumentException("the contract id '" + contractId + "' is malformed");
    if (!(map.get(KEY_BINDING) instanceof Map<?, ?> binding))
      throw new IllegalArgumentException("there is no binding map");
    boolean hasMethods = binding.containsKey(KEY_METHODS);
    boolean hasService = binding.containsKey(KEY_SERVICE);
    if (hasMethods && hasService)
      throw new IllegalArgumentException("the binding has both a methods and a service key (JX-D5)");
    if (!(binding.get(KEY_METHODS) instanceof Map<?, ?>) && !(binding.get(KEY_SERVICE) instanceof Map<?, ?>))
      throw new IllegalArgumentException("the binding has neither a methods map nor a service map");
    String javaInterface = optionalText(map, KEY_JAVA_INTERFACE);
    Class<?> known = javaInterface == null ? null : knownInterface(javaInterface, contractId);
    BindingCheck.check(binding, known);
    Map<String, CapabilityValue> caps = capabilities(map.get(KEY_CAPABILITIES));
    // ES-D25 point 3: a descriptor that breaks a rule of the capabilities is not offered
    String broken = com.diamondq.tengri.ComponentCapabilities.check(known, caps);
    if (broken != null) throw new IllegalArgumentException("the capabilities break the contract: " + broken);
    return new ComponentDef(id, contractId, caps, defaults(map.get(KEY_DEFAULTS)),
      binding, javaInterface, optionalText(map, KEY_ADAPTER), info);
  }

  private static String optionalText(Map<?, ?> map, String key) {
    return map.get(key) == null ? null : text(map, key);
  }

  /** The Java interface of a file for the checks of the load (EX-D5 point 3), or null when it cannot be used here. */
  private static Class<?> knownInterface(String name, String contractId) {
    try {
      Class<?> c = Class.forName(name, false, ProcessShim.class.getClassLoader());
      return c.isInterface() && hasContractId(c, contractId) ? c : null;
    }
    catch (ClassNotFoundException | LinkageError ex) {
      return null;
    }
  }

  /**
   * Reads the {@code defaults} of a component file (JX-D2 point 1, JP-D5 point 1): a map from the name of an entry to a
   * text, a whole number or a boolean, which is given as text.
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
  public DiscoverResult discover(String seed) {
    synchronized (mLock) {
      Scan scan = scan();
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
        SeedComponent before = old.get(def.id);
        if (before == null || !before.equals(new SeedComponent(def.id, def.contractId, def.file.key())))
          components.add(def.ref());
        if (before != null && !before.contractId.equals(def.contractId))
          removed.add(new ComponentRef(before.id, before.contractId));
      }
      for (SeedComponent before : old.values())
        if (!scan.components.containsKey(before.id)) removed.add(new ComponentRef(before.id, before.contractId));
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
        components.put(id, new SeedComponent(id, dec(c[2]), dec(c[3])));
      }
      return components;
    }
    catch (RuntimeException ex) {
      return null;
    }
  }

  @Override
  public ComponentDescription describe(ComponentRef component)
    throws ComponentNotFoundException {
    ComponentDef def;
    synchronized (mLock) {
      folders();
      def = find(component);
    }
    List<ConfigEntryDescription> entries = entries(def);
    warnUnknownDefaults(def, entries);
    return new ComponentDescription(def.ref(), entries, new LinkedHashMap<>(def.capabilities));
  }

  private ComponentDef find(ComponentRef component)
    throws ComponentNotFoundException {
    if (component == null) throw new ComponentNotFoundException(null);
    ComponentDef def = scan().components.get(component.componentId());
    if (def == null || !def.contractId.equals(component.contractId()))
      throw new ComponentNotFoundException(component.componentId());
    return def;
  }

  // ---- config entries (JX-D2) ----

  private static final Pattern CONFIG_PLACEHOLDER = Pattern.compile("\\{config\\.([A-Za-z0-9_-]+)\\}");

  private static final Pattern START_PLACEHOLDER = Pattern.compile("\\{(?:config\\.([A-Za-z0-9_-]+)|(tempDir)|"
    + "(instanceId))\\}");

  /** The name of the entry that holds the program, from {@code binding.program.config}, or null when there is none. */
  private static String programEntry(ComponentDef def) {
    if (def.binding.get("program") instanceof Map<?, ?> program && program.get("config") instanceof String s
      && !s.isBlank()) return s.trim();
    return null;
  }

  private static boolean isService(ComponentDef def) {
    return def.binding.get(KEY_SERVICE) instanceof Map<?, ?>;
  }

  private static boolean isReserved(String name) {
    return name.equals(ENTRY_WORK_DIR) || name.equals(ENTRY_PROGRAM_SEARCH_PATH) || name.equals(ENTRY_INHERIT_PATH);
  }

  /**
   * The config entries of a component (JX-D2 point 1): the one that {@code program.config} names (text, required);
   * {@code workDir}; {@code programSearchPath}; {@code inheritPath} (false); and each {@code {config.name}} that the
   * binding uses (text, required), secret when its placeholder is used only in an {@code env} value. Each takes its
   * default from the {@code defaults} of the file.
   */
  private static List<ConfigEntryDescription> entries(ComponentDef def) {
    List<ConfigEntryDescription> result = new ArrayList<>();
    String program = programEntry(def);
    if (program != null) result.add(new ConfigEntryDescription(program, "The program to run: an absolute path, or a "
      + "name searched in " + ENTRY_PROGRAM_SEARCH_PATH + " and, with " + ENTRY_INHERIT_PATH + ", in the host's PATH",
      ConfigEntryKind.text, true, false, def.defaults.get(program)));
    result.add(new ConfigEntryDescription(ENTRY_WORK_DIR, "The working directory of the program; with none, each call "
      + "has a fresh temporary directory", ConfigEntryKind.text, false, false, def.defaults.get(ENTRY_WORK_DIR)));
    result.add(new ConfigEntryDescription(ENTRY_PROGRAM_SEARCH_PATH, "The folders searched for a bare program name, "
      + "one folder on each line", ConfigEntryKind.texts, false, false, def.defaults.get(
        ENTRY_PROGRAM_SEARCH_PATH)));
    result.add(new ConfigEntryDescription(ENTRY_INHERIT_PATH, "Whether the PATH of the host is searched for a bare "
      + "program name", ConfigEntryKind.flag, false, false, def.defaults.getOrDefault(ENTRY_INHERIT_PATH, "false")));
    if (isService(def)) result.add(new ConfigEntryDescription(ENTRY_SHARED, "Whether other instances of the component with "
      + "the same config use the one process of the service; false gives the instance its own process",
      ConfigEntryKind.flag, false, false, def.defaults.getOrDefault(ENTRY_SHARED, "true")));
    Map<String, Boolean> named = new LinkedHashMap<>();
    collect(def.binding, false, named);
    for (Map.Entry<String, Boolean> e : named.entrySet()) {
      String name = e.getKey();
      if (isReserved(name) || name.equals(program) || (isService(def) && name.equals(ENTRY_SHARED))) continue;
      result.add(new ConfigEntryDescription(name, "The config entry '" + name + "' of the binding",
        ConfigEntryKind.text, true, e.getValue(), def.defaults.get(name)));
    }
    return result;
  }

  /**
   * Finds the {@code {config.name}} placeholders of a part of the binding. A name is secret (true in the result) when
   * every place that names it is a value of an {@code env} map (JX-D2 point 1).
   *
   * @param node the part of the binding
   * @param inEnv true when the node is an {@code env} map, or a value in one
   * @param named the names found so far, with whether each is still secret
   */
  private static void collect(Object node, boolean inEnv, Map<String, Boolean> named) {
    if (node instanceof String s) {
      Matcher m = CONFIG_PLACEHOLDER.matcher(s);
      while (m.find())
        named.merge(m.group(1), inEnv, (a, b) -> a && b);
    }
    else if (node instanceof Map<?, ?> map) {
      for (Map.Entry<?, ?> e : map.entrySet())
        collect(e.getValue(), inEnv || "env".equals(e.getKey()), named);
    }
    else if (node instanceof List<?> list) {
      for (Object item : list)
        collect(item, inEnv, named);
    }
  }

  private static void warnUnknownDefaults(ComponentDef def, List<ConfigEntryDescription> entries) {
    Set<String> names = new LinkedHashSet<>();
    for (ConfigEntryDescription e : entries)
      names.add(e.name());
    for (String name : def.defaults.keySet())
      if (!names.contains(name)) LOG.log(Level.WARNING, "Component file {0}: the default ''{1}'' is no config entry and "
        + "is ignored", new Object[] {def.file.path(), name});
  }

  /** The config of an instance after the defaults and the checks (JX-D2 point 4), and what start needs from it. */
  record Effective(Map<String, String> values, Path program, Path workDir, boolean inheritPath) {
  }

  /**
   * Applies a config over the defaults, checks it and resolves the program (EX-D3).
   *
   * @throws ConfigInvalidException for a required entry with no value, a bad value, and a program that is not found
   *   or is a {@code .cmd} or {@code .bat}
   */
  private static Effective effective(ComponentDef def, ComponentConfig config)
    throws ConfigInvalidException {
    Map<String, String> given = config == null || config.settings() == null ? Map.of() : config.settings();
    List<ConfigEntryDescription> entries = entries(def);
    warnUnknownDefaults(def, entries);
    Set<String> names = new LinkedHashSet<>();
    for (ConfigEntryDescription e : entries)
      names.add(e.name());
    for (String name : given.keySet())
      if (!names.contains(name)) LOG.log(Level.WARNING, "Component {0}: the config ''{1}'' is no config entry and is "
        + "ignored", new Object[] {def.id, name});
    Map<String, String> values = new LinkedHashMap<>();
    for (ConfigEntryDescription e : entries) {
      String value = given.get(e.name());
      if (value == null || value.isBlank()) value = e.defaultValue();
      if (value == null || value.isBlank()) {
        if (e.required()) throw new ConfigInvalidException(e.name(), "A value is required");
        continue;
      }
      values.put(e.name(), value);
    }
    String programEntry = programEntry(def);
    if (programEntry == null) throw new ConfigInvalidException("program", "The binding has no program.config");
    boolean inheritPath = false;
    String flag = values.get(ENTRY_INHERIT_PATH);
    if (flag != null) {
      String t = flag.trim();
      if (t.equalsIgnoreCase("true")) inheritPath = true;
      else if (!t.equalsIgnoreCase("false"))
        throw new ConfigInvalidException(ENTRY_INHERIT_PATH, "Not true or false: " + t);
      values.put(ENTRY_INHERIT_PATH, Boolean.toString(inheritPath));
    }
    String sharedFlag = isService(def) ? values.get(ENTRY_SHARED) : null;
    if (sharedFlag != null) {
      String t = sharedFlag.trim();
      if (t.equalsIgnoreCase("true")) values.put(ENTRY_SHARED, "true");
      else if (t.equalsIgnoreCase("false")) values.put(ENTRY_SHARED, "false");
      else throw new ConfigInvalidException(ENTRY_SHARED, "Not true or false: " + t);
    }
    Path workDir = null;
    String work = values.get(ENTRY_WORK_DIR);
    if (work != null) {
      try {
        workDir = Path.of(work.trim()).toAbsolutePath().normalize();
      }
      catch (InvalidPathException ex) {
        throw new ConfigInvalidException(ENTRY_WORK_DIR, "Not a valid path: " + work);
      }
      if (!Files.isDirectory(workDir)) throw new ConfigInvalidException(ENTRY_WORK_DIR, "Not a folder: " + work);
      values.put(ENTRY_WORK_DIR, workDir.toString());
    }
    List<Path> searchPath = new ArrayList<>();
    String search = values.get(ENTRY_PROGRAM_SEARCH_PATH);
    if (search != null) {
      for (String line : search.split("\\R", -1)) {
        String text = line.trim();
        if (text.isEmpty()) continue;
        try {
          searchPath.add(Path.of(text).toAbsolutePath().normalize());
        }
        catch (InvalidPathException ex) {
          throw new ConfigInvalidException(ENTRY_PROGRAM_SEARCH_PATH, "Not a valid path: " + text);
        }
      }
    }
    Path program = ProgramResolver.resolve(programEntry, values.get(programEntry), searchPath, inheritPath,
      System.getenv(CommandRunner.isWindows() ? "Path" : "PATH"), CommandRunner.isWindows(), System.getenv("PATHEXT"));
    return new Effective(values, program, workDir, inheritPath);
  }

  // ---- the health check (EX-D7 point 5) ----

  /**
   * Makes the check of {@code start} (JX-D2 point 2): the {@code health} command of the binding, run with the resolved
   * program. A binding with no {@code health} only needs the program to resolve. The process is run outside the lock.
   */
  private static void check(ComponentDef def, String instanceId, Effective effective)
    throws ComponentFailedException {
    if (!(def.binding.get("health") instanceof Map<?, ?> health)) {
      if (def.binding.containsKey("health"))
        throw new ComponentFailedException(def.id, "The health of the binding is not a map");
      return;
    }
    List<String> args = new ArrayList<>();
    Path temp = null;
    try {
      Path dir = effective.workDir;
      if (dir == null) {
        temp = Files.createTempDirectory("tengri-health-");
        dir = temp;
      }
      if (!(health.get("args") instanceof List<?> items))
        throw new ComponentFailedException(def.id, "The health of the binding has no args list");
      for (Object item : items) {
        if (!(item instanceof String text))
          throw new ComponentFailedException(def.id, "An item of the health args is not text");
        args.add(substitute(text, effective, instanceId, dir));
      }
      Set<Integer> ok = okCodes(def, health.get("ok"));
      long timeout = timeoutSeconds(def, health.get("timeoutSeconds"));
      CommandRunner.Result result = CommandRunner.run(effective.program, args, CommandRunner.minimalEnvironment(
        effective.inheritPath), dir, timeout);
      if (result.timedOut()) throw new ComponentFailedException(def.id, "The health command did not end in " + timeout
        + " seconds" + tailOf(result));
      if (!ok.contains(result.exitCode())) throw new ComponentFailedException(def.id, "The health command exited with "
        + result.exitCode() + tailOf(result));
    }
    catch (IOException ex) {
      throw new ComponentFailedException(def.id, "The health command could not run: " + ex.getMessage());
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new ComponentFailedException(def.id, "The health command was interrupted");
    }
    finally {
      if (temp != null) CommandRunner.deleteTree(temp);
    }
  }

  private static String tailOf(CommandRunner.Result result) {
    return result.tail().isEmpty() ? "" : ": " + result.tail();
  }

  private static String substitute(String text, Effective effective, String instanceId, Path tempDir) {
    Matcher m = START_PLACEHOLDER.matcher(text);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String value;
      if (m.group(1) != null) {
        String v = effective.values.get(m.group(1));
        value = v == null ? m.group(0) : v;
      }
      else if (m.group(2) != null) value = tempDir.toString();
      else value = instanceId;
      m.appendReplacement(out, Matcher.quoteReplacement(value));
    }
    m.appendTail(out);
    return out.toString();
  }

  private static Set<Integer> okCodes(ComponentDef def, Object value)
    throws ComponentFailedException {
    Set<Integer> codes = new LinkedHashSet<>();
    if (value == null) codes.add(0);
    else if (value instanceof Integer i) codes.add(i);
    else if (value instanceof List<?> list) {
      for (Object item : list) {
        if (!(item instanceof Integer i)) throw new ComponentFailedException(def.id, "The health ok is not a list of "
          + "whole numbers");
        codes.add(i);
      }
    }
    else throw new ComponentFailedException(def.id, "The health ok is not a list of whole numbers");
    return codes;
  }

  private static long timeoutSeconds(ComponentDef def, Object value)
    throws ComponentFailedException {
    if (value == null) return DEFAULT_HEALTH_TIMEOUT_SECONDS;
    if (value instanceof Integer i && i > 0) return i;
    throw new ComponentFailedException(def.id, "The health timeoutSeconds is not a positive whole number");
  }

  /** The timeout of the health command in seconds when the binding gives none (EX-D7 point 5). */
  static final long DEFAULT_HEALTH_TIMEOUT_SECONDS = 10;

  // ---- instances (JX-D2, EO-D14, EO-D17, EO-D20) ----

  /** An instance that this shim started: its component, its capability values, its effective config and its program. */
  private static final class Instance {

    final String id = UUID.randomUUID().toString();

    final ComponentDef def;

    final Map<String, CapabilityValue> capabilities;

    Effective effective;

    /** The Java object that {@code resolve} gave, or null. */
    Object object;

    /** The real instance, which {@link #object} wraps for a contract that returns instances (JH-D31). */
    Object target;

    /** True once the instance is stopped: a call through its proxy fails (JX-D3 point 3). */
    boolean stopped;

    /** The process of a service instance, or null; it changes under {@code mLock}, and only with {@code mProcLock}. */
    ServiceProcess process;

    Instance(ComponentDef pDef, Effective pEffective) {
      def = pDef;
      capabilities = new LinkedHashMap<>(pDef.capabilities);
      effective = pEffective;
    }

    InstanceRef view() {
      return new InstanceRef(id, def.ref(), new LinkedHashMap<>(capabilities), null);
    }
  }

  /** The instances, by instance id, in the order of their start. */
  private final Map<String, Instance> mInstances = new LinkedHashMap<>();

  private volatile Tengri mTengri;

  /** The child instances: the components that a method returned as a handle (EO-D25, EX-D11, JX-D11). */
  private final InstanceChildren mChildren = new InstanceChildren(() -> mTengri, () -> UUID.randomUUID().toString(),
    this::childCapabilities);

  @Override
  public void attach(Tengri tengri) {
    mTengri = tengri;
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
    Effective effective = effective(def, config);
    Instance made = new Instance(def, effective);
    if (isService(def)) made.process = acquire(def, effective, made.id);
    else check(def, made.id, effective);
    try {
      // EO-D23 point 1, JX-D11 point 3: the instance answers for its capabilities before start returns
      askCapabilities(made);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (made.process != null) release(made.process);
      throw ex;
    }
    synchronized (mLock) {
      mInstances.put(made.id, made);
      return made.view();
    }
  }

  /**
   * Asks the instance of an instance for its own capability values (EO-D23, JX-D11 point 3) when its contract has
   * {@code instanceCapabilities}, that is, a method {@code capabilities} with the typed record of the capabilities as
   * its parameter. The answer replaces the whole set. With no answer, the described values stand. A binding that does
   * not map {@code capabilities} gives no answer.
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
    Map<String, CapabilityValue> result = ask(object, def.id, def.capabilities);
    if (result == null) return;
    synchronized (mLock) {
      instance.capabilities.clear();
      instance.capabilities.putAll(result);
    }
  }

  /**
   * Calls {@code capabilities(described)} on an instance whose contract has {@code instanceCapabilities}.
   *
   * @param object the real instance, not the proxy of its contract
   * @param componentId the component id, for an error
   * @param described the values that are given as the described ones
   * @return the answer, or null when there is none: the contract has no such method, the binding does not map it, or
   *   the answer is empty
   * @throws ComponentFailedException when the described values do not fit the typed record, or the call fails
   */
  private static Map<String, CapabilityValue> ask(Object object, String componentId, Map<String, CapabilityValue> described)
    throws ComponentFailedException {
    java.lang.reflect.Method method = null;
    for (java.lang.reflect.Method m : object.getClass().getMethods())
      if (m.getName().equals("capabilities") && m.getParameterCount() == 1 && !m.isBridge() && hasValues(m
        .getParameterTypes()[0])) method = m;
    if (method == null) return null;
    if (Proxy.isProxyClass(object.getClass()) && !(Proxy.getInvocationHandler(object) instanceof ProcessProxy handler
      && handler.maps("capabilities"))) return null;
    try {
      Object typed;
      try {
        typed = method.getParameterTypes()[0].getMethod("fromValues", Map.class).invoke(null, new LinkedHashMap<>(
          described));
      }
      catch (InvocationTargetException ex) {
        throw new ComponentFailedException(componentId, "The capability values do not fit the contract: " + ex.getCause()
          .getMessage());
      }
      Object answer = method.invoke(object, typed);
      if (answer instanceof java.util.Optional<?> o) answer = o.orElse(null);
      if (answer == null) return null;
      Object values = answer.getClass().getMethod("toValues").invoke(answer);
      Map<String, CapabilityValue> result = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : ((Map<?, ?>) values).entrySet())
        result.put((String) e.getKey(), (CapabilityValue) e.getValue());
      return result;
    }
    catch (InvocationTargetException ex) {
      throw new ComponentFailedException(componentId, "The capabilities of the instance failed: " + ex.getCause());
    }
    catch (ReflectiveOperationException | RuntimeException ex) {
      throw new ComponentFailedException(componentId, "The capabilities of the instance cannot be asked: " + ex);
    }
  }

  /**
   * Asks a new child for its capabilities (EO-D25 point 3, JX-D11 point 3), with the values of its parent as the
   * described ones. When the call fails the child is closed, which runs its {@code release}, and the call that returned
   * it fails.
   */
  private Map<String, CapabilityValue> childCapabilities(Object child, Map<String, CapabilityValue> parentValues) {
    String id = Proxy.isProxyClass(child.getClass()) && Proxy.getInvocationHandler(child) instanceof ProcessProxy
      ? child.toString() : child.getClass().getName();
    try {
      Map<String, CapabilityValue> answer = ask(child, id, parentValues);
      return answer == null ? parentValues : answer;
    }
    catch (ComponentFailedException | RuntimeException ex) {
      if (child instanceof AutoCloseable closeable) {
        try {
          closeable.close();
        }
        catch (Exception closeFailure) {
          LOG.log(Level.WARNING, "The child " + id + " was not released: " + closeFailure);
        }
      }
      if (ex instanceof RuntimeException runtime) throw runtime;
      throw new TengriException(ex.getMessage(), ex);
    }
  }

  /** True for the typed record of capabilities that the schema generator writes (JH-D29): it has {@code fromValues}. */
  private static boolean hasValues(Class<?> type) {
    try {
      java.lang.reflect.Method m = type.getMethod("fromValues", Map.class);
      return java.lang.reflect.Modifier.isStatic(m.getModifiers()) && type.getMethod("toValues") != null;
    }
    catch (NoSuchMethodException ex) {
      return false;
    }
  }

  @Override
  public void stop(InstanceRef instance) {
    ServiceProcess process = null;
    synchronized (mLock) {
      folders();
    }
    String id = instance == null ? null : instance.instanceId();
    // EO-D25 point 4: the children of an instance stop first, while its program still runs, and a child stops alone
    mChildren.stopChildrenOf(id);
    if (mChildren.stop(id)) return;
    synchronized (mLock) {
      if (id != null) {
        Instance gone = mInstances.remove(id);
        if (gone != null) {
          gone.stopped = true;
          process = gone.process;
          gone.process = null;
        }
      }
    }
    if (process != null) release(process);
  }

  @Override
  public void restart(InstanceRef instance)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException, ConfigInvalidException {
    // EO-D25 point 6, JX-D11 point 2: the shim cannot rebuild a child from a config
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    Instance found = instance(instance);
    Map<String, String> stored;
    synchronized (mLock) {
      stored = found.effective.values;
    }
    // EO-D20: the stored config may no longer be valid (the program was removed), which is ConfigInvalid
    Effective effective = effective(found.def, new ComponentConfig(stored));
    // EO-D23 point 1: the instance answers again after a restart (EO-D30 point 2: or keeps its old state)
    replaceState(found, effective);
    stopChildren(found);
  }

  @Override
  public void reconfigure(InstanceRef instance, ComponentConfig config)
    throws InstanceNotFoundException, NotRestartableException, ComponentFailedException, ConfigInvalidException {
    mChildren.requireRestartable(instance == null ? null : instance.instanceId());
    Instance found = instance(instance);
    Effective effective = effective(found.def, config);
    // EO-D23 point 1: the instance answers again after a reconfigure (EO-D30 point 2: or keeps its old state)
    replaceState(found, effective);
    stopChildren(found);
  }

  /**
   * Gives the instance the new config (and, for a service, the new process), asks it for its capabilities, and puts the
   * old config, process and capability values back when that call fails (EO-D30 point 2).
   */
  private void replaceState(Instance found, Effective effective)
    throws InstanceNotFoundException, ComponentFailedException, ConfigInvalidException {
    Effective oldEffective;
    Map<String, CapabilityValue> oldCapabilities;
    ServiceProcess oldProcess;
    synchronized (mLock) {
      oldEffective = found.effective;
      oldCapabilities = new LinkedHashMap<>(found.capabilities);
      oldProcess = found.process;
    }
    if (isService(found.def)) moveService(found, effective);
    else {
      check(found.def, found.id, effective);
      swap(found, effective);
    }
    try {
      askCapabilities(found);
    }
    catch (ComponentFailedException | RuntimeException ex) {
      rollback(found, oldEffective, oldCapabilities, oldProcess, ex);
      throw ex;
    }
  }

  /** EO-D30 point 2: the old config and capability values come back, and a service gets a process of the old config. */
  private void rollback(Instance found, Effective oldEffective, Map<String, CapabilityValue> oldCapabilities,
    ServiceProcess oldProcess, Exception cause) {
    synchronized (mProcLock) {
      ServiceProcess current;
      synchronized (mLock) {
        current = found.process;
      }
      if (current != oldProcess) {
        // the new process is released first; the old one cannot be revived, so the old config gets a process again
        if (current != null) releaseLocked(current);
        ServiceProcess again = null;
        try {
          again = acquireLocked(found.def, oldEffective, found.id);
        }
        catch (ComponentFailedException | RuntimeException ex) {
          cause.addSuppressed(ex);
        }
        synchronized (mLock) {
          found.process = again;
        }
      }
    }
    synchronized (mLock) {
      found.effective = oldEffective;
      found.capabilities.clear();
      found.capabilities.putAll(oldCapabilities);
    }
  }

  /**
   * EO-D28: the restart or reconfigure succeeded (the new state is made and has answered its capabilities), so the
   * children of the instance stop, the deepest first, each running its {@code release}, before the instance serves a
   * call. A failure never reaches here, so it leaves the children running.
   */
  private void stopChildren(Instance found) {
    mChildren.stopChildrenOf(found.id);
  }

  // ---- the service processes (EX-D4, EX-D8, JX-D4, JX-D8) ----

  /** Serialises the changes of the process table; it is taken before {@code mLock}, never inside it. */
  private final Object mProcLock = new Object();

  /** The newest shared process of each key (the component and its effective config, {@code shared} apart). */
  private final Map<String, ServiceProcess> mSharedProcesses = new LinkedHashMap<>();

  /** Every process that the shim started and has not ended, for the shutdown hook; it does not take a lock. */
  private final Set<ServiceProcess> mProcesses = java.util.concurrent.ConcurrentHashMap.newKeySet();

  private Thread mShutdownHook;

  private static boolean sharedOf(Effective effective) {
    return !"false".equals(effective.values().get(ENTRY_SHARED));
  }

  /** The key of a shared process: the component and its effective config, {@code shared} apart (JX-D8 point 1). */
  private static String keyOf(ComponentDef def, Effective effective) {
    Map<String, String> values = new java.util.TreeMap<>(effective.values());
    values.remove(ENTRY_SHARED);
    return def.id + "\n" + values;
  }

  /** Gives an instance a process: the shared one of its config, or a new one (JX-D8 point 1). */
  private ServiceProcess acquire(ComponentDef def, Effective effective, String instanceId)
    throws ComponentFailedException {
    synchronized (mProcLock) {
      return acquireLocked(def, effective, instanceId);
    }
  }

  private ServiceProcess acquireLocked(ComponentDef def, Effective effective, String instanceId)
    throws ComponentFailedException {
    boolean shared = sharedOf(effective);
    String key = keyOf(def, effective);
    if (shared) {
      ServiceProcess existing = mSharedProcesses.get(key);
      if (existing != null && existing.alive()) {
        existing.users++;
        return existing;
      }
    }
    ServiceProcess process = new ServiceProcess(def.id, def.binding, effective, instanceId, key, shared);
    mProcesses.add(process);
    addShutdownHook();
    try {
      process.start();
    }
    catch (ProcessShimFailureException ex) {
      mProcesses.remove(process);
      removeShutdownHook();
      throw new ComponentFailedException(def.id, ex.getMessage());
    }
    process.users = 1;
    if (shared) mSharedProcesses.put(key, process);
    return process;
  }

  /** An instance stops using a process; the last user ends it (EX-D4 point 3). */
  private void release(ServiceProcess process) {
    synchronized (mProcLock) {
      releaseLocked(process);
    }
  }

  private void releaseLocked(ServiceProcess process) {
    if (--process.users > 0) return;
    if (mSharedProcesses.get(process.key) == process) mSharedProcesses.remove(process.key);
    try {
      process.stop();
    }
    finally {
      mProcesses.remove(process);
      removeShutdownHook();
    }
  }

  /**
   * The restart or the reconfigure of a service instance (JX-D8 point 1): with the same process key, the process is
   * restarted only when this instance is its only user; with another key the instance moves to the process of the new
   * config, which is started first, so a failed start leaves the instance as it was.
   */
  private void moveService(Instance found, Effective effective)
    throws InstanceNotFoundException, ComponentFailedException {
    synchronized (mProcLock) {
      ServiceProcess old;
      synchronized (mLock) {
        if (!mInstances.containsKey(found.id)) throw new InstanceNotFoundException(found.id);
        old = found.process;
      }
      String key = keyOf(found.def, effective);
      boolean same = old != null && old.key.equals(key) && old.shared == sharedOf(effective);
      if (same && old.users > 1) {
        swap(found, effective);
        return;
      }
      if (same) {
        if (mSharedProcesses.get(old.key) == old) mSharedProcesses.remove(old.key);
        old.stop();
        mProcesses.remove(old);
        old.users = 0;
        ServiceProcess fresh = acquireLocked(found.def, effective, found.id);
        assign(found, fresh, effective);
        return;
      }
      ServiceProcess fresh = acquireLocked(found.def, effective, found.id);
      assign(found, fresh, effective);
      if (old != null) releaseLocked(old);
    }
  }

  private void assign(Instance found, ServiceProcess process, Effective effective)
    throws InstanceNotFoundException {
    synchronized (mLock) {
      if (!mInstances.containsKey(found.id)) throw new InstanceNotFoundException(found.id);
      found.process = process;
      found.effective = effective;
    }
  }

  private void addShutdownHook() {
    synchronized (mProcLock) {
      if (mShutdownHook != null) return;
      mShutdownHook = new Thread(this::stopAllProcesses, "tengri-process-shim-shutdown");
      try {
        Runtime.getRuntime().addShutdownHook(mShutdownHook);
      }
      catch (IllegalStateException ex) {
        // the JVM is already shutting down
      }
    }
  }

  private void removeShutdownHook() {
    synchronized (mProcLock) {
      if (mShutdownHook == null || !mProcesses.isEmpty()) return;
      try {
        Runtime.getRuntime().removeShutdownHook(mShutdownHook);
      }
      catch (IllegalStateException ex) {
        // the JVM is already shutting down
      }
      mShutdownHook = null;
    }
  }

  /** The shutdown hook (EX-D8 point 5, JX-D4): ends every process that the shim started; it takes no lock. */
  void stopAllProcesses() {
    for (ServiceProcess process : mProcesses.toArray(new ServiceProcess[0])) {
      try {
        process.stop();
      }
      catch (RuntimeException ex) {
        LOG.log(Level.WARNING, "A service process could not be ended at the shutdown", ex);
      }
    }
  }

  /** The number of service processes that are running, for the tests (JX-D8). */
  int processCount() {
    synchronized (mProcLock) {
      return mProcesses.size();
    }
  }

  /** The shutdown hook that is registered, or null, for the tests (JX-D4). */
  Thread shutdownHook() {
    synchronized (mProcLock) {
      return mShutdownHook;
    }
  }

  /** Gives an instance the config that passed the checks; a failed check never reaches here (EO-D14 point 4). */
  private void swap(Instance found, Effective effective)
    throws InstanceNotFoundException {
    synchronized (mLock) {
      if (!mInstances.containsKey(found.id)) throw new InstanceNotFoundException(found.id);
      found.effective = effective;
    }
  }

  @Override
  public List<InstanceRef> running() {
    synchronized (mLock) {
      folders();
      List<InstanceRef> result = new ArrayList<>();
      for (Instance i : mInstances.values())
        result.add(i.view());
      result.addAll(mChildren.running());
      return result;
    }
  }

  @Override
  public Object resolve(InstanceRef instance)
    throws InstanceNotFoundException {
    Optional<Object> child = mChildren.resolve(instance == null ? null : instance.instanceId());
    if (child.isPresent()) return child.get();
    Instance found = instance(instance);
    synchronized (mLock) {
      ensureObject(found);
      return found.object;
    }
  }

  /**
   * Makes the instance of an instance when it has none, and wraps it for a contract that is marked
   * {@code @ReturnsInstance}, so that a component that a method returns becomes a child instance (EO-D25, JH-D31).
   * Call it with the lock.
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
    if (!com.diamondq.tengri.TengriProxy.isMarked(iface)) return target;
    return mChildren.wrap(iface, iface.cast(target), () -> {
      synchronized (mLock) {
        return mInstances.get(instance.id) == instance ? instance.view() : null;
      }
    });
  }

  /** Ends the children, which runs their {@code release} commands (EO-D25 point 4). */
  @Override
  public void close() {
    mChildren.closeAll();
  }

  /**
   * Makes the Java object of an instance (JX-D3 point 2, JP-D7): the adapter, or a proxy of the Java interface whose
   * call runs one process by the binding of the method.
   *
   * @throws TengriException when the file names no usable class
   */
  private Object makeObject(Instance instance) {
    ComponentDef def = instance.def;
    Class<?> iface = null;
    if (def.javaInterface != null) iface = loadInterface(def, def.javaInterface);
    if (isService(def)) {
      if (iface == null) throw new TengriException("The component file " + def.file.path() + " is a service and names no '"
        + KEY_JAVA_INTERFACE + "'; it must name the Service class that the host generated (JX-D8 point 3)");
      return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, new ServiceProxy(def.id, iface,
        () -> processForCall(instance)));
    }
    if (def.adapter != null) return makeAdapter(instance, iface);
    if (iface == null) throw new TengriException("The component file " + def.file.path() + " names neither '"
      + KEY_JAVA_INTERFACE + "' nor '" + KEY_ADAPTER + "', so the component has no Java object");
    ProcessProxy handler = new ProcessProxy(def.id, iface, def.binding, instance.id, () -> stateForCall(instance));
    return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler);
  }

  private Effective stateForCall(Instance instance) {
    synchronized (mLock) {
      if (instance.stopped) throw new ProcessShimFailureException("The instance of the component '" + instance.def.id
        + "' is stopped", null, "");
      return instance.effective;
    }
  }

  private ServiceProcess processForCall(Instance instance) {
    synchronized (mLock) {
      if (instance.stopped || instance.process == null) throw new ProcessShimFailureException("The instance of the "
        + "component '" + instance.def.id + "' is stopped", null, "");
      return instance.process;
    }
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
      return Class.forName(name, true, ProcessShim.class.getClassLoader());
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
      return c.getConstructor(ComponentConfig.class).newInstance(new ComponentConfig(new LinkedHashMap<>(instance.effective
        .values())));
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
}
