package com.diamondq.tengri.test;

import com.diamondq.tengri.shim.ComponentConfig;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Builds a component JAR for the Tengri JAR shim at test time (JH-D56 point 2): the classes are compiled with the JDK
 * compiler from source strings, and the main section of the manifest is given as a map of header names to values.
 */
public final class ComponentJars {

  private ComponentJars() {
  }

  /**
   * Compiles the sources and writes them into a JAR with the given manifest headers.
   *
   * @param jarFile the JAR file to write
   * @param sources the sources, by fully qualified class name
   * @param headers the main-section headers of the manifest, by name
   * @param classpathOf classes whose class path entries (a folder or a JAR) the sources compile against, such as the
   *   contract interfaces of the test; the class path of the core API is always included
   * @return the JAR file
   * @throws IOException when a file cannot be written
   * @throws IllegalStateException when there is no JDK compiler or the sources do not compile
   */
  public static Path build(Path jarFile, Map<String, String> sources, Map<String, String> headers,
    Class<?>... classpathOf)
    throws IOException {
    // The temporary folders go beside the jar folder, so the JAR shim that scans the jar folder does not see them
    Path jarFolder = jarFile.toAbsolutePath().getParent();
    Path work = jarFolder.getParent();
    if (work == null) work = Path.of(System.getProperty("java.io.tmpdir"));
    Map<String, byte[]> classes = compile(work, sources, classpathOf);
    Manifest mf = new Manifest();
    mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    for (Map.Entry<String, String> e : headers.entrySet())
      mf.getMainAttributes().putValue(e.getKey(), e.getValue());
    try (OutputStream os = Files.newOutputStream(jarFile); JarOutputStream jos = new JarOutputStream(os, mf)) {
      for (Map.Entry<String, byte[]> e : classes.entrySet()) {
        jos.putNextEntry(new JarEntry(e.getKey()));
        jos.write(e.getValue());
        jos.closeEntry();
      }
    }
    return jarFile;
  }

  /** Compiles the sources and returns the class files by entry name. */
  private static Map<String, byte[]> compile(Path work, Map<String, String> sources, Class<?>[] classpathOf)
    throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) throw new IllegalStateException("There is no JDK compiler: run the tests on a JDK");
    Path src = Files.createTempDirectory(work, "src");
    Path out = Files.createTempDirectory(work, "out");
    Set<String> path = new LinkedHashSet<>();
    path.add(locationOf(ComponentConfig.class));
    for (Class<?> c : classpathOf)
      path.add(locationOf(c));
    List<String> args = new ArrayList<>(List.of("-proc:none", "-d", out.toString(), "-cp",
      String.join(java.io.File.pathSeparator, path)));
    for (Map.Entry<String, String> e : sources.entrySet()) {
      Path f = src.resolve(e.getKey().replace('.', '/') + ".java");
      Files.createDirectories(f.getParent());
      Files.writeString(f, e.getValue());
      args.add(f.toString());
    }
    int code = compiler.run(null, null, null, args.toArray(new String[0]));
    if (code != 0) throw new IllegalStateException("The component sources do not compile (exit code " + code + ")");
    Map<String, byte[]> result = new LinkedHashMap<>();
    try (var walk = Files.walk(out)) {
      for (Path p : walk.filter(Files::isRegularFile).collect(Collectors.toList()))
        result.put(out.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
    }
    return result;
  }

  private static String locationOf(Class<?> type) {
    try {
      return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }
}
