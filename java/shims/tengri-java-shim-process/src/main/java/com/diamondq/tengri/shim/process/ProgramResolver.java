package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.shim.ConfigInvalidException;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Resolves the program of a binding once, at {@code start} (EX-D3): an absolute path in the config entry wins; then a
 * bare name searched in {@code programSearchPath}; then the host's {@code PATH}, only when {@code inheritPath} is true.
 * On Windows the search tries {@code PATHEXT}, and a {@code .cmd} or {@code .bat} is refused, so that nothing goes
 * through {@code cmd.exe}. A program that is not found, or is refused, is {@code ConfigInvalid} for the program entry
 * (JX-D2 point 4).
 */
final class ProgramResolver {

  /** The value of {@code PATHEXT} when the host has none. */
  static final String DEFAULT_PATHEXT = ".COM;.EXE;.BAT;.CMD";

  private ProgramResolver() {
  }

  /**
   * Resolves a program.
   *
   * @param entry the name of the config entry that holds the program, for the error
   * @param value the value of the entry: an absolute path or a bare name
   * @param searchPath the folders of {@code programSearchPath}, in order
   * @param inheritPath whether the host's {@code PATH} is searched after them
   * @param hostPath the host's {@code PATH}, or null
   * @param windows whether the rules of Windows apply ({@code PATHEXT}, {@code .cmd} and {@code .bat} refused)
   * @param pathExt the {@code PATHEXT} of the host, or null for the default; used only on Windows
   * @return the file to launch
   * @throws ConfigInvalidException when the value is not usable, the program is not found or it is a {@code .cmd} or
   *   {@code .bat}
   */
  static Path resolve(String entry, String value, List<Path> searchPath, boolean inheritPath, String hostPath,
    boolean windows, String pathExt)
    throws ConfigInvalidException {
    String name = value == null ? "" : value.trim();
    if (name.isEmpty()) throw new ConfigInvalidException(entry, "The program is missing");
    List<String> exts = windows ? extensions(pathExt) : List.of();
    Path given;
    try {
      given = Path.of(name);
    }
    catch (InvalidPathException ex) {
      throw new ConfigInvalidException(entry, "Not a valid path: " + name);
    }
    Path found = null;
    if (given.isAbsolute()) {
      found = find(given, windows, exts);
    }
    else {
      if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || (windows && name.indexOf(':') >= 0))
        throw new ConfigInvalidException(entry, "Neither an absolute path nor a bare program name: " + name);
      for (Path folder : searchPath) {
        found = find(folder.resolve(name), windows, exts);
        if (found != null) break;
      }
      if (found == null && inheritPath && hostPath != null) {
        for (String part : hostPath.split(File.pathSeparator)) {
          if (part.isBlank()) continue;
          Path folder;
          try {
            folder = Path.of(part.trim());
          }
          catch (InvalidPathException ex) {
            continue;
          }
          found = find(folder.resolve(name), windows, exts);
          if (found != null) break;
        }
      }
    }
    if (found == null) throw new ConfigInvalidException(entry, "The program was not found: " + name);
    if (windows && isCommandScript(found.getFileName().toString()))
      throw new ConfigInvalidException(entry, "A .cmd or .bat file is refused, since it would go through cmd.exe: "
        + found);
    return found;
  }

  private static List<String> extensions(String pathExt) {
    String text = pathExt == null || pathExt.isBlank() ? DEFAULT_PATHEXT : pathExt;
    List<String> result = new ArrayList<>();
    for (String part : text.split(";")) {
      String ext = part.trim().toLowerCase(Locale.ROOT);
      if (!ext.isEmpty()) result.add(ext.startsWith(".") ? ext : "." + ext);
    }
    return result;
  }

  private static boolean isCommandScript(String fileName) {
    String lower = fileName.toLowerCase(Locale.ROOT);
    return lower.endsWith(".cmd") || lower.endsWith(".bat");
  }

  /** Finds the file for a base path: the path itself, then (on Windows) the path with each extension of PATHEXT. */
  private static Path find(Path base, boolean windows, List<String> exts) {
    if (!windows) return Files.isRegularFile(base) && Files.isExecutable(base) ? base : null;
    String fileName = base.getFileName() == null ? "" : base.getFileName().toString();
    String lower = fileName.toLowerCase(Locale.ROOT);
    boolean hasExt = isCommandScript(lower);
    for (String ext : exts)
      if (lower.endsWith(ext)) hasExt = true;
    if (hasExt && Files.isRegularFile(base)) return base;
    for (String ext : exts) {
      Path candidate = base.resolveSibling(fileName + ext);
      if (Files.isRegularFile(candidate)) return candidate;
    }
    return null;
  }
}
