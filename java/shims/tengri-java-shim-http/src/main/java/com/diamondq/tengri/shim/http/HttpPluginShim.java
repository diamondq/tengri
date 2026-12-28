package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.JavaPluginShim;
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
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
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

  private record PluginDef(String id, String interfaceId, Map<String, CapabilityValue> capabilities, FileInfo file) {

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
    if (!(map.get(KEY_BINDING) instanceof Map<?, ?>)) throw new IllegalArgumentException("there is no binding map");
    return new PluginDef(id, interfaceId, capabilities(map.get(KEY_CAPABILITIES)), info);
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

  @Override
  public PluginDescription describe(PluginRef plugin)
    throws PluginNotFoundException {
    synchronized (mLock) {
      folders();
      PluginDef def = find(plugin);
      return new PluginDescription(def.ref(), List.of(), new LinkedHashMap<>(def.capabilities));
    }
  }

  // ---- instances (JP-I2) ----

  @Override
  public PluginInstance start(PluginRef plugin, PluginConfig config)
    throws PluginNotFoundException, PluginFailedException, ConfigInvalidException {
    synchronized (mLock) {
      folders();
      PluginDef def = find(plugin);
      throw new PluginFailedException(def.id, "Starting an instance is not supported yet");
    }
  }

  @Override
  public void stop(PluginInstance instance) {
    synchronized (mLock) {
      folders();
    }
  }

  @Override
  public void restart(PluginInstance instance)
    throws PluginInstanceNotFoundException {
    synchronized (mLock) {
      folders();
      throw new PluginInstanceNotFoundException(instance == null ? null : instance.instanceId());
    }
  }

  @Override
  public void reconfigure(PluginInstance instance, PluginConfig config)
    throws PluginInstanceNotFoundException {
    synchronized (mLock) {
      folders();
      throw new PluginInstanceNotFoundException(instance == null ? null : instance.instanceId());
    }
  }

  @Override
  public List<PluginInstance> running() {
    synchronized (mLock) {
      folders();
      return List.of();
    }
  }

  @Override
  public Object resolve(PluginInstance instance)
    throws PluginInstanceNotFoundException {
    synchronized (mLock) {
      folders();
      throw new PluginInstanceNotFoundException(instance == null ? null : instance.instanceId());
    }
  }

  /** Stops every instance. */
  @Override
  public void close() {
  }
}
