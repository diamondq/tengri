package com.diamondq.tengri.schema.generator.imports;

import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * An ordered search path of folders and <code>.zip</code> files that only resolves imports (JH-D45 point 1). A
 * contract is found at its id with the periods as folders and <code>.yaml</code> (ES-D30 point 4). A zip is read in
 * memory, and an entry whose path is absolute or has <code>..</code> is refused (JH-D45 point 2).
 */
public final class SearchPath {

  /**
   * A file that the path holds.
   *
   * @param entry the folder or zip that holds it
   * @param content the bytes of the file
   */
  public record Found(Path entry, byte[] content) {
  }

  private record Entry(Path path, Map<String, byte[]> zipFiles) {
  }

  private final List<Entry> entries;

  private SearchPath(List<Entry> entries) {
    this.entries = entries;
  }

  /**
   * @return a path with no entry, which finds nothing
   */
  public static SearchPath empty() {
    return new SearchPath(List.of());
  }

  /**
   * Opens a search path. A zip is read now, in memory.
   *
   * @param paths the folders and zips, in the order of the search
   * @return the search path
   * @throws SchemaException an entry is not a folder or a zip, or a zip has an entry with an absolute path or
   *           <code>..</code>
   * @throws IOException an entry cannot be read
   */
  public static SearchPath of(List<Path> paths) throws IOException {
    List<Entry> entries = new ArrayList<>();
    for (Path path : paths) {
      if (Files.isDirectory(path)) {
        entries.add(new Entry(path, null));
      }
      else if (Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
        entries.add(new Entry(path, readZip(path)));
      }
      else {
        throw new SchemaException(new Position(1, 1), "The search path entry '" + path
          + "' is not a folder and not a '.zip' file (JH-D45)");
      }
    }
    return new SearchPath(entries);
  }

  private static Map<String, byte[]> readZip(Path zip) throws IOException {
    Map<String, byte[]> files = new HashMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(Files.readAllBytes(zip)))) {
      ZipEntry entry;
      while ((entry = in.getNextEntry()) != null) {
        String name = entry.getName();
        if (unsafe(name)) {
          throw new SchemaException(new Position(1, 1), "The zip '" + zip + "' has the entry '" + name
            + "', whose path is absolute or has '..', so it is refused (JH-D45)");
        }
        if (!entry.isDirectory()) {
          files.put(name.replace('\\', '/'), in.readAllBytes());
        }
      }
    }
    return files;
  }

  private static boolean unsafe(String name) {
    String normal = name.replace('\\', '/');
    if (normal.startsWith("/") || normal.matches("^[A-Za-z]:.*")) {
      return true;
    }
    for (String segment : normal.split("/", -1)) {
      if (segment.equals("..")) {
        return true;
      }
    }
    return false;
  }

  /**
   * Finds a file on every entry of the path.
   *
   * @param relative the path of the file, with <code>/</code> as the separator
   * @return the files found, one for each entry that has it, in the order of the path
   * @throws IOException a file cannot be read
   */
  public List<Found> findAll(String relative) throws IOException {
    List<Found> found = new ArrayList<>();
    for (Entry entry : entries) {
      if (entry.zipFiles() != null) {
        byte[] content = entry.zipFiles().get(relative);
        if (content != null) {
          found.add(new Found(entry.path(), content));
        }
      }
      else {
        Path file = entry.path().resolve(relative).normalize();
        if (file.startsWith(entry.path().normalize()) && Files.isRegularFile(file)) {
          found.add(new Found(entry.path(), Files.readAllBytes(file)));
        }
      }
    }
    return found;
  }

  /**
   * @return the entries as text, for a message
   */
  @Override
  public String toString() {
    return entries.stream().map(e -> e.path().toString()).toList().toString();
  }
}
