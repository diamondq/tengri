package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.JavaPluginShim;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriInterface;
import com.diamondq.tengri.shim.AuthenticationFailedException;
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
import java.io.Reader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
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
 * The HTTP shim: it reads the plugin files of a list of folders and serves them as a {@link JavaPluginShim} (JP-D1).
 *
 * <p>
 * A plugin is one YAML file {@code <pluginId>.yaml} that holds the descriptor of the plugin, which is {@code pluginId},
 * {@code interfaceId} and the optional {@code capabilities}, and, under the key {@code binding}, the HTTP binding of
 * its interface (EH-D1). This class reads the descriptor part and checks that the {@code binding} key holds a map; the
 * binding itself is read by the calls of an instance.
 *
 * <p>
 * The one config entry of the shim, {@code folders}, is a text with one folder on each line; blank lines are ignored.
 * A line is used, and not a path separator, because a folder name may hold any other character.
 *
 * <p>
 * The class has a public constructor without parameters, because the Tengri object loads it by name (JH-D19).
 */
public final class HttpPluginShim
  implements JavaPluginShim, AutoCloseable {

  /** The name of the one config entry of the shim (JP-D1). */
  public static final String ENTRY_FOLDERS = "folders";

  /** The key of the plugin id in a plugin file (EH-D1). */
  public static final String KEY_PLUGIN_ID = "pluginId";

  /** The key of the interface id in a plugin file (EH-D1). */
  public static final String KEY_INTERFACE_ID = "interfaceId";

  /** The key of the capabilities in a plugin file (EH-D1). */
  public static final String KEY_CAPABILITIES = "capabilities";

  /** The key of the HTTP binding in a plugin file (EH-D1). */
  public static final String KEY_BINDING = "binding";

  /** The key of the defaults of the config entries in a plugin file (JP-D5). */
  public static final String KEY_DEFAULTS = "defaults";

  /** The key of the Java interface of the plugin in a plugin file, for the Java shim only (JP-D7). */
  public static final String KEY_JAVA_INTERFACE = "javaInterface";

  /** The key of the adapter class of the plugin in a plugin file, for the Java shim only (JP-D7). */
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

  private static final Logger LOG = Logger.getLogger(HttpPluginShim.class.getName());

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]+");

  private static final String SEED_MAGIC = "tengri-http-seed-1";

  private final Object mLock = new Object();

  /** The folders in order, or null while the shim is not configured. */
  private List<Path> mFolders;

  /** Makes a shim that is not configured. */
  public HttpPluginShim() {
  }

  // ---- shim config ----

  @Override
  public PluginShimConfigDescription describeShim() {
    return new PluginShimConfigDescription(List.of(new ConfigEntryDescription(ENTRY_FOLDERS,
      "The folders whose *.yaml plugin files (not those of their sub-folders) are read, one folder on each line",
      ConfigEntryKind.texts, true, false, null)));
  }

  @Override
  public void configShim(PluginShimConfig config) throws ConfigInvalidException {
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

  // ---- plugin files ----

  /** A plugin file as it was seen: its place and the state that the seed stands for. */
  private record FileInfo(Path path, long modified, long size) {

    String key() {
      return path + "|" + modified + "|" + size;
    }
  }

  private record PluginDef(String id, String interfaceId, Map<String, CapabilityValue> capabilities,
    Map<String, String> defaults, Map<?, ?> binding, String javaInterface, String adapter, FileInfo file) {

    PluginRef ref() {
      return new PluginRef(id, interfaceId);
    }
  }

  private static final class Scan {

    final Map<String, PluginDef> plugins = new LinkedHashMap<>();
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
        LOG.log(Level.WARNING, "Cannot read the plugin folder " + folder, ex);
        continue;
      }
      Collections.sort(files);
      for (Path file : files) {
        FileInfo info;
        try {
          info = new FileInfo(file, Files.getLastModifiedTime(file).toMillis(), Files.size(file));
        }
        catch (IOException ex) {
          LOG.log(Level.WARNING, "Cannot read the plugin file " + file, ex);
          continue;
        }
        PluginDef def;
        try {
          def = read(info);
        }
        catch (IOException | RuntimeException ex) {
          LOG.log(Level.WARNING, "Plugin file {0} is skipped: {1}", new Object[] {file, ex.getMessage()});
          continue;
        }
        PluginDef first = result.plugins.get(def.id);
        if (first == null) result.plugins.put(def.id, def);
        else LOG.log(Level.WARNING, "Plugin file {0}: the plugin id ''{1}'' is already defined by {2}, which wins; "
          + "this file is skipped", new Object[] {file, def.id, first.file.path()});
      }
    }
    return result;
  }

  private static PluginDef read(FileInfo info)
    throws IOException {
    LoaderOptions options = new LoaderOptions();
    options.setAllowDuplicateKeys(false);
    Object root;
    try (Reader reader = Files.newBufferedReader(info.path(), StandardCharsets.UTF_8)) {
      root = new Yaml(new SafeConstructor(options)).load(reader);
    }
    if (!(root instanceof Map<?, ?> map)) throw new IllegalArgumentException("the file is not a map");
    String id = text(map, KEY_PLUGIN_ID);
    if (!ID.matcher(id).matches()) throw new IllegalArgumentException("the plugin id '" + id + "' is malformed");
    String interfaceId = text(map, KEY_INTERFACE_ID);
    if (!ID.matcher(interfaceId).matches())
      throw new IllegalArgumentException("the interface id '" + interfaceId + "' is malformed");
    if (!(map.get(KEY_BINDING) instanceof Map<?, ?> binding)) throw new IllegalArgumentException("there is no binding map");
    return new PluginDef(id, interfaceId, capabilities(map.get(KEY_CAPABILITIES)), defaults(map.get(KEY_DEFAULTS)),
      binding, optionalText(map, KEY_JAVA_INTERFACE), optionalText(map, KEY_ADAPTER), info);
  }

  private static String optionalText(Map<?, ?> map, String key) {
    return map.get(key) == null ? null : text(map, key);
  }

  /**
   * Reads the {@code defaults} of a plugin file (JP-D5): a map from the name of an entry to a text, a whole number or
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
   * Reads the {@code capabilities} of a plugin file (ES-D5, ES-D13): a map of names to a boolean, a whole number, a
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
      Map<String, SeedPlugin> old = decodeSeed(seed);
      List<PluginRef> plugins = new ArrayList<>();
      List<PluginRef> removed = new ArrayList<>();
      if (old == null) {
        for (PluginDef def : scan.plugins.values())
          plugins.add(def.ref());
        return new DiscoverResult(newSeed, plugins, removed, true);
      }
      for (PluginDef def : scan.plugins.values()) {
        SeedPlugin before = old.get(def.id);
        if (before == null || !before.equals(new SeedPlugin(def.id, def.interfaceId, def.file.key())))
          plugins.add(def.ref());
        if (before != null && !before.interfaceId.equals(def.interfaceId))
          removed.add(new PluginRef(before.id, before.interfaceId));
      }
      for (SeedPlugin before : old.values())
        if (!scan.plugins.containsKey(before.id)) removed.add(new PluginRef(before.id, before.interfaceId));
      return new DiscoverResult(newSeed, plugins, removed, false);
    }
  }

  /** A plugin of an earlier scan: its id, its interface and the file (place, modification time and size). */
  private record SeedPlugin(String id, String interfaceId, String fileKey) {
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  private static String dec(String s) {
    return URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  private static String encodeSeed(Scan scan) {
    StringBuilder sb = new StringBuilder(SEED_MAGIC).append('\n');
    for (PluginDef def : scan.plugins.values())
      sb.append("P\t").append(enc(def.id)).append('\t').append(enc(def.interfaceId)).append('\t')
        .append(enc(def.file.key())).append('\n');
    return sb.toString();
  }

  /** Reads a seed; a null result means the seed is unknown or stale (not a seed of this shim). */
  private static Map<String, SeedPlugin> decodeSeed(String seed) {
    if (seed == null || seed.isEmpty()) return null;
    try {
      String[] lines = seed.split("\n", -1);
      if (!lines[0].equals(SEED_MAGIC)) return null;
      Map<String, SeedPlugin> plugins = new LinkedHashMap<>();
      for (int i = 1; i < lines.length; i++) {
        if (lines[i].isEmpty()) continue;
        String[] c = lines[i].split("\t", -1);
        if (!c[0].equals("P") || c.length != 4) return null;
        String id = dec(c[1]);
        plugins.put(id, new SeedPlugin(id, dec(c[2]), dec(c[3])));
      }
      return plugins;
    }
    catch (RuntimeException ex) {
      return null;
    }
  }

  private PluginDef find(PluginRef plugin)
    throws PluginNotFoundException {
    if (plugin == null) throw new PluginNotFoundException(null);
    PluginDef def = scan().plugins.get(plugin.pluginId());
    if (def == null || !def.interfaceId.equals(plugin.interfaceId()))
      throw new PluginNotFoundException(plugin.pluginId());
    return def;
  }

  // ---- config entries (JP-D2, JP-D5) ----

  @Override
  public PluginDescription describe(PluginRef plugin)
    throws PluginNotFoundException {
    PluginDef def;
    synchronized (mLock) {
      folders();
      def = find(plugin);
    }
    List<ConfigEntryDescription> entries = entries(def);
    warnUnknownDefaults(def, entries);
    return new PluginDescription(def.ref(), entries, new LinkedHashMap<>(def.capabilities));
  }

  /**
   * The config entries of a plugin (JP-D5): {@code baseUrl}, {@code trustStore}, {@code timeoutSeconds}, and each
   * entry that the binding names with {@code {config.name}}, with its default from the {@code defaults} of the file.
   */
  private static List<ConfigEntryDescription> entries(PluginDef def) {
    Map<String, Boolean> named = new LinkedHashMap<>();
    collect(def.binding, false, false, named);
    List<ConfigEntryDescription> result = new ArrayList<>();
    result.add(new ConfigEntryDescription(ENTRY_BASE_URL, "The base URL of the server, an absolute http or https URL",
      ConfigEntryKind.text, true, false, def.defaults.get(ENTRY_BASE_URL)));
    result.add(new ConfigEntryDescription(ENTRY_TRUST_STORE, "The path of the trust store file for TLS",
      ConfigEntryKind.text, false, false, def.defaults.get(ENTRY_TRUST_STORE)));
    result.add(new ConfigEntryDescription(ENTRY_TRUST_STORE_PASSWORD, "The password of the trust store file",
      ConfigEntryKind.text, false, true, def.defaults.get(ENTRY_TRUST_STORE_PASSWORD)));
    result.add(new ConfigEntryDescription(ENTRY_TIMEOUT_SECONDS, "The timeout of a request, in seconds",
      ConfigEntryKind.number, false, false, def.defaults.getOrDefault(ENTRY_TIMEOUT_SECONDS,
        DEFAULT_TIMEOUT_SECONDS)));
    for (Map.Entry<String, Boolean> e : named.entrySet()) {
      String name = e.getKey();
      if (name.equals(ENTRY_BASE_URL) || name.equals(ENTRY_TRUST_STORE) || name.equals(ENTRY_TRUST_STORE_PASSWORD)
        || name.equals(ENTRY_TIMEOUT_SECONDS)) continue;
      result.add(new ConfigEntryDescription(name, "The config entry '" + name + "' of the binding", ConfigEntryKind.text,
        true, e.getValue(), def.defaults.get(name)));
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
        else collect(e.getValue(), "request".equals(e.getKey()), inRequest && "headers".equals(e.getKey()), named);
      }
    }
    else if (node instanceof List<?> list) {
      for (Object item : list)
        collect(item, false, false, named);
    }
  }

  private static void warnUnknownDefaults(PluginDef def, List<ConfigEntryDescription> entries) {
    Set<String> names = new LinkedHashSet<>();
    for (ConfigEntryDescription e : entries)
      names.add(e.name());
    for (String name : def.defaults.keySet())
      if (!names.contains(name)) LOG.log(Level.WARNING, "Plugin file {0}: the default ''{1}'' is no config entry and "
        + "is ignored", new Object[] {def.file.path(), name});
  }

  /**
   * Applies a config over the defaults (JP-D5 point 4).
   *
   * @return the value of each entry that has one
   * @throws ConfigInvalidException for a required entry with no value, a {@code timeoutSeconds} that is not a positive
   *   whole number and a {@code baseUrl} that is not an absolute http or https URL
   */
  private static Map<String, String> effective(PluginDef def, PluginConfig config)
    throws ConfigInvalidException {
    Map<String, String> given = config == null || config.settings() == null ? Map.of() : config.settings();
    List<ConfigEntryDescription> entries = entries(def);
    warnUnknownDefaults(def, entries);
    Set<String> names = new LinkedHashSet<>();
    for (ConfigEntryDescription e : entries)
      names.add(e.name());
    for (String name : given.keySet())
      if (!names.contains(name)) LOG.log(Level.WARNING, "Plugin {0}: the config ''{1}'' is no config entry and is "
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

  /** An instance that this shim started: its plugin, its capability values and its effective config. */
  private static final class Instance {

    final String id = UUID.randomUUID().toString();

    final PluginDef def;

    final Map<String, CapabilityValue> capabilities;

    Map<String, String> config;

    /** The transport of the instance, or null once the instance is stopped. */
    volatile HttpTransport transport;

    /** The plugin object that {@code resolve} gave, or null before the first {@code resolve}. */
    Object object;

    Instance(PluginDef pDef, Map<String, String> pConfig, HttpTransport pTransport) {
      def = pDef;
      capabilities = new LinkedHashMap<>(pDef.capabilities);
      config = pConfig;
      transport = pTransport;
    }

    /** The transport for a call; raises {@link HttpShimUnavailableException} when the instance is stopped. */
    HttpTransport transportForCall() {
      HttpTransport t = transport;
      if (t == null) throw new HttpShimUnavailableException("The instance " + id + " of the plugin '" + def.id
        + "' is stopped");
      return t;
    }

    PluginInstance view() {
      return new PluginInstance(id, def.ref(), new LinkedHashMap<>(capabilities));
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
  private static HttpTransport open(PluginDef def, Map<String, String> config)
    throws PluginFailedException, ConfigInvalidException {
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
      throw new PluginFailedException(def.id, reason);
    }
  }

  private Instance instance(PluginInstance instance)
    throws PluginInstanceNotFoundException {
    String id = instance == null ? null : instance.instanceId();
    Instance found;
    synchronized (mLock) {
      folders();
      found = id == null ? null : mInstances.get(id);
    }
    if (found == null) throw new PluginInstanceNotFoundException(id);
    return found;
  }

  @Override
  public PluginInstance start(PluginRef plugin, PluginConfig config)
    throws PluginNotFoundException, PluginFailedException, ConfigInvalidException {
    PluginDef def;
    synchronized (mLock) {
      folders();
      def = find(plugin);
    }
    Map<String, String> effective = effective(def, config);
    HttpTransport transport = open(def, effective);
    Instance made = new Instance(def, effective, transport);
    synchronized (mLock) {
      mInstances.put(made.id, made);
    }
    return made.view();
  }

  @Override
  public void stop(PluginInstance instance) {
    Instance removed = null;
    synchronized (mLock) {
      folders();
      if (instance != null && instance.instanceId() != null) removed = mInstances.remove(instance.instanceId());
    }
    if (removed != null) release(removed);
  }

  /** Closes the transport of an instance that is no longer kept; its calls then raise HttpShimUnavailable. */
  private static void release(Instance instance) {
    HttpTransport transport = instance.transport;
    instance.transport = null;
    if (transport != null) transport.close();
  }

  @Override
  public void restart(PluginInstance instance)
    throws PluginInstanceNotFoundException, PluginFailedException, ConfigInvalidException {
    Instance found = instance(instance);
    Map<String, String> config;
    synchronized (mLock) {
      config = found.config;
    }
    // EO-D20: the stored config may no longer open (the trust store file changed), which is ConfigInvalid
    swap(found, config, open(found.def, config));
  }

  @Override
  public void reconfigure(PluginInstance instance, PluginConfig config)
    throws PluginInstanceNotFoundException, PluginFailedException, ConfigInvalidException {
    Instance found = instance(instance);
    Map<String, String> effective = effective(found.def, config);
    swap(found, effective, open(found.def, effective));
  }

  /** Gives an instance the config and the transport that passed the check, and closes the transport it had. */
  private void swap(Instance found, Map<String, String> config, HttpTransport transport)
    throws PluginInstanceNotFoundException {
    HttpTransport old;
    synchronized (mLock) {
      if (!mInstances.containsKey(found.id)) {
        transport.close();
        throw new PluginInstanceNotFoundException(found.id);
      }
      found.config = config;
      old = found.transport;
      found.transport = transport;
    }
    if (old != null) old.close();
  }

  @Override
  public List<PluginInstance> running() {
    synchronized (mLock) {
      folders();
      List<PluginInstance> result = new ArrayList<>();
      for (Instance i : mInstances.values())
        result.add(i.view());
      return result;
    }
  }

  @Override
  public Object resolve(PluginInstance instance)
    throws PluginInstanceNotFoundException {
    Instance found = instance(instance);
    synchronized (mLock) {
      if (found.object == null) found.object = makeObject(found);
      return found.object;
    }
  }

  /**
   * Makes the Java object of an instance (JP-D4, JP-D7): the adapter, or a proxy of the Java interface.
   *
   * @throws TengriException when the file names no usable class
   */
  private static Object makeObject(Instance instance) {
    PluginDef def = instance.def;
    Class<?> iface = null;
    if (def.javaInterface != null) iface = loadInterface(def, def.javaInterface);
    if (def.adapter != null) return makeAdapter(instance, iface);
    if (iface == null) throw new TengriException("The plugin file " + def.file.path() + " names neither '"
      + KEY_JAVA_INTERFACE + "' nor '" + KEY_ADAPTER + "', so the plugin has no Java object");
    HttpProxy handler = new HttpProxy(def.id, iface, def.binding, instance::transportForCall);
    return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler);
  }

  private static Class<?> loadInterface(PluginDef def, String name) {
    Class<?> c = load(def, name);
    if (!c.isInterface()) throw new TengriException("The class '" + name + "' of the plugin '" + def.id
      + "' is not an interface");
    if (!hasInterfaceId(c, def.interfaceId)) throw new TengriException("The interface '" + name + "' of the plugin '"
      + def.id + "' is not annotated @TengriInterface(\"" + def.interfaceId + "\")");
    return c;
  }

  private static boolean hasInterfaceId(Class<?> c, String interfaceId) {
    TengriInterface annotation = c.getAnnotation(TengriInterface.class);
    return annotation != null && annotation.value().equals(interfaceId);
  }

  private static Class<?> load(PluginDef def, String name) {
    try {
      return Class.forName(name, true, HttpPluginShim.class.getClassLoader());
    }
    catch (ClassNotFoundException | LinkageError ex) {
      throw new TengriException("The class '" + name + "' of the plugin '" + def.id + "' cannot be loaded: " + ex, ex);
    }
  }

  /** Makes the adapter of a plugin with the effective config of the instance, secrets included (JP-D7 point 2). */
  private static Object makeAdapter(Instance instance, Class<?> iface) {
    PluginDef def = instance.def;
    Class<?> c = load(def, def.adapter);
    if (iface != null && !iface.isAssignableFrom(c)) throw new TengriException("The adapter '" + def.adapter
      + "' of the plugin '" + def.id + "' does not implement " + iface.getName());
    if (iface == null && !implementsInterfaceId(c, def.interfaceId)) throw new TengriException("The adapter '"
      + def.adapter + "' of the plugin '" + def.id + "' does not implement an interface annotated @TengriInterface(\""
      + def.interfaceId + "\")");
    try {
      return c.getConstructor(PluginConfig.class).newInstance(new PluginConfig(new LinkedHashMap<>(instance.config)));
    }
    catch (InvocationTargetException ex) {
      throw new TengriException("The adapter '" + def.adapter + "' of the plugin '" + def.id + "' failed to start: "
        + ex.getCause(), ex.getCause());
    }
    catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
      throw new TengriException("The adapter '" + def.adapter + "' of the plugin '" + def.id + "' cannot be made, "
        + "it needs a public constructor with one PluginConfig parameter: " + ex, ex);
    }
  }

  private static boolean implementsInterfaceId(Class<?> c, String interfaceId) {
    for (Class<?> k = c; k != null; k = k.getSuperclass()) {
      if (hasInterfaceId(k, interfaceId)) return true;
      for (Class<?> i : k.getInterfaces())
        if (implementsInterfaceId(i, interfaceId)) return true;
    }
    return false;
  }

  /** Drops every instance. The servers are not touched (JP-D3). */
  @Override
  public void close() {
    List<Instance> dropped;
    synchronized (mLock) {
      dropped = new ArrayList<>(mInstances.values());
      mInstances.clear();
    }
    for (Instance i : dropped)
      release(i);
  }
}
