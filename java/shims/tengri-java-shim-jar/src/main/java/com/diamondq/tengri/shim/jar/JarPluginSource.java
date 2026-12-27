package com.diamondq.tengri.shim.jar;

import com.diamondq.tengri.CapabilityFilter;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriPluginSource;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The Tengri JAR shim: it loads the plugin JARs of a folder and gives the plugins to a host as a
 * {@link TengriPluginSource} (JT-D1, JT-D3).
 *
 * <p>
 * A JAR lists its plugins in the main-section header {@code Tengri-Plugins} (a comma-separated list of ids). For each
 * id, {@code Tengri-Plugin-<id>-Interface}, {@code Tengri-Plugin-<id>-Class} and optionally
 * {@code Tengri-Plugin-<id>-Capabilities} give the interface, the entry class and the capabilities. A JAR without
 * {@code Tengri-Plugins} is skipped; a plugin with a missing or malformed header is skipped with a logged warning and
 * the other plugins are still loaded. Each JAR has its own class loader whose parent is the class loader of this shim.
 * The folder is read once, when the object is made; the instance of a plugin is made once and is shared by every call
 * of {@link #find}.
 */
public final class JarPluginSource implements TengriPluginSource, AutoCloseable {

  /** The main-section header that lists the plugin ids (JT-D3). */
  public static final String HEADER_PLUGINS = "Tengri-Plugins";

  private static final Logger LOG = Logger.getLogger(JarPluginSource.class.getName());

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]+");

  private final List<Plugin> mPlugins = new ArrayList<>();

  private final List<URLClassLoader> mLoaders = new ArrayList<>();

  /**
   * Loads the plugins of the JAR files in a folder (not its sub-folders), in the order of their file names.
   *
   * @param folder the folder
   * @throws TengriInvalidCallException when the folder is null or is not a folder
   */
  public JarPluginSource(Path folder) {
    if (folder == null || !Files.isDirectory(folder))
      throw new TengriInvalidCallException("The plugin folder is not a folder: " + folder);
    List<Path> jars = new ArrayList<>();
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.jar")) {
      for (Path p : stream)
        if (Files.isRegularFile(p)) jars.add(p);
    }
    catch (IOException ex) {
      LOG.log(Level.WARNING, "Cannot read the plugin folder " + folder, ex);
    }
    Collections.sort(jars);
    for (Path jar : jars)
      loadJar(jar);
  }

  private void loadJar(Path jar) {
    Attributes main;
    try (JarFile jf = new JarFile(jar.toFile())) {
      Manifest mf = jf.getManifest();
      if (mf == null) return;
      main = mf.getMainAttributes();
    }
    catch (IOException ex) {
      LOG.log(Level.WARNING, "Cannot read the plugin JAR " + jar, ex);
      return;
    }
    String list = main.getValue(HEADER_PLUGINS);
    if (list == null) return;
    URLClassLoader loader = null;
    boolean any = false;
    List<String> seen = new ArrayList<>();
    for (String raw : list.split(",", -1)) {
      String id = raw.trim();
      if (!ID.matcher(id).matches()) {
        warn(jar, "the plugin id '" + id + "' is malformed");
        continue;
      }
      if (seen.contains(id)) {
        warn(jar, "the plugin id '" + id + "' is listed twice");
        continue;
      }
      seen.add(id);
      String prefix = "Tengri-Plugin-" + id + "-";
      String ifaceName = trimmed(main.getValue(prefix + "Interface"));
      String className = trimmed(main.getValue(prefix + "Class"));
      if (ifaceName == null || className == null) {
        warn(jar, "plugin " + id + " has no " + (ifaceName == null ? "Interface" : "Class") + " header");
        continue;
      }
      Map<String, Object> caps;
      try {
        caps = parseCapabilities(main.getValue(prefix + "Capabilities"));
      }
      catch (IllegalArgumentException ex) {
        warn(jar, "plugin " + id + ": " + ex.getMessage());
        continue;
      }
      if (loader == null) {
        try {
          loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, JarPluginSource.class.getClassLoader());
        }
        catch (IOException ex) {
          LOG.log(Level.WARNING, "Cannot open the plugin JAR " + jar, ex);
          return;
        }
      }
      try {
        Class<?> iface = Class.forName(ifaceName, false, loader);
        Class<?> impl = Class.forName(className, true, loader);
        if (!iface.isAssignableFrom(impl)) {
          warn(jar, "plugin " + id + ": " + className + " does not implement " + ifaceName);
          continue;
        }
        Object instance = impl.getConstructor().newInstance();
        mPlugins.add(new Plugin(id, iface, instance, caps));
        any = true;
      }
      catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
        warn(jar, "plugin " + id + " cannot be loaded: " + ex);
      }
    }
    if (loader != null) {
      if (any) mLoaders.add(loader);
      else {
        try {
          loader.close();
        }
        catch (IOException ex) {
          // nothing to do
        }
      }
    }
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
   * @return the capabilities (Boolean, Long or String values), empty for null or blank
   * @throws IllegalArgumentException when an entry is not {@code name=value} with a non-empty name
   */
  static Map<String, Object> parseCapabilities(String text) {
    Map<String, Object> result = new LinkedHashMap<>();
    if (text == null || text.isBlank()) return result;
    for (String entry : text.split(",", -1)) {
      int eq = entry.indexOf('=');
      String name = eq < 0 ? "" : entry.substring(0, eq).trim();
      if (name.isEmpty()) throw new IllegalArgumentException("the capability '" + entry.trim() + "' is malformed");
      String value = entry.substring(eq + 1).trim();
      Object parsed;
      if (value.equals("true")) parsed = Boolean.TRUE;
      else if (value.equals("false")) parsed = Boolean.FALSE;
      else {
        Object number;
        try {
          number = Long.valueOf(value);
        }
        catch (NumberFormatException ex) {
          number = value;
        }
        parsed = number;
      }
      result.put(name, parsed);
    }
    return result;
  }

  /**
   * @return the number of plugins that were loaded
   */
  public int pluginCount() {
    return mPlugins.size();
  }

  @Override
  public <T> List<T> find(Class<T> pluginInterface, String criteria) {
    if (pluginInterface == null) throw new TengriInvalidCallException("The plugin interface is null");
    if (criteria == null || criteria.isBlank()) throw new TengriInvalidCallException("The criteria is null or blank");
    CapabilityFilter filter = CapabilityFilter.parse(criteria);
    List<T> result = new ArrayList<>();
    for (Plugin p : mPlugins)
      if (p.iface == pluginInterface && filter.matches(p.capabilities)) result.add(pluginInterface.cast(p.instance));
    return result;
  }

  /** Closes the class loaders of the JARs. */
  @Override
  public void close() {
    for (URLClassLoader l : mLoaders) {
      try {
        l.close();
      }
      catch (IOException ex) {
        // nothing to do
      }
    }
    mLoaders.clear();
  }

  private record Plugin(String id, Class<?> iface, Object instance, Map<String, Object> capabilities) {
  }
}
