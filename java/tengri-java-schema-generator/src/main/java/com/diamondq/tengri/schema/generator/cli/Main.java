package com.diamondq.tengri.schema.generator.cli;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.GeneratorOptions;
import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.imports.ImportLoader;
import com.diamondq.tengri.schema.generator.imports.SearchPath;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The command line of the schema generator (JH-D11). It takes the contract schema file, the root folder of the output
 * and the Java package name, and writes the generated Java source under the root, in the folders of the package.
 * <p>
 * The exit code is 0 when the source is written, 1 when the schema is refused or the output cannot be written, and 2
 * when the arguments are wrong.
 * </p>
 */
public final class Main {

  /** The exit code of a run that wrote the source. */
  public static final int EXIT_OK = 0;

  /** The exit code of a schema that is refused or an output that cannot be written. */
  public static final int EXIT_FAILED = 1;

  /** The exit code of wrong arguments. */
  public static final int EXIT_USAGE = 2;

  static final String USAGE = "Usage: java -jar tengri-java-schema-generator-cli.jar [--optional=null|optional] [--package-info=auto|never] [--import-path=<folder-or-zip>]... [--package=<contract id>=<package>]... <schema-file> <root-folder> [<package>]";

  private Main() {
  }

  /**
   * @param args the schema file, the root folder and the package name
   */
  public static void main(String[] args) {
    int code = run(args, System.out, System.err);
    if (code != EXIT_OK)
      System.exit(code);
  }

  /**
   * Runs the command (JH-D11).
   *
   * @param args the schema file, the root folder and the package name
   * @param out where the report goes
   * @param err where a message about a fault goes
   * @return the exit code
   */
  public static int run(String[] args, PrintStream out, PrintStream err) {
    OptionalStyle optionalStyle = GeneratorOptions.DEFAULTS.optionalStyle();
    PackageInfo packageInfo = GeneratorOptions.DEFAULTS.packageInfo();
    List<String> positional = new ArrayList<>();
    List<Path> importPath = new ArrayList<>();
    Map<String, String> packages = new LinkedHashMap<>();
    try {
      for (String arg : args) {
        // JH-D45 point 3: the package of a contract, by its id, for a contract to generate or an imported one.
        if (arg.startsWith("--package=")) {
          String mapping = arg.substring("--package=".length());
          int equals = mapping.indexOf('=');
          if (equals <= 0 || equals == mapping.length() - 1)
            throw new IllegalArgumentException("'" + arg + "' is not allowed; use --package=<contract id>=<package>");
          if (packages.put(mapping.substring(0, equals), mapping.substring(equals + 1)) != null)
            throw new IllegalArgumentException("The contract '" + mapping.substring(0, equals)
              + "' is given a package twice");
        }
        else
        // JH-D45 point 1: a repeatable, ordered search path of folders and zips that only resolves imports.
        if (arg.startsWith("--import-path="))
          importPath.add(Path.of(arg.substring("--import-path=".length())));
        else if (arg.startsWith("--optional="))
          optionalStyle = OptionalStyle.parse(arg.substring("--optional=".length()));
        else if (arg.startsWith("--package-info="))
          packageInfo = PackageInfo.parse(arg.substring("--package-info=".length()));
        else if (arg.startsWith("--")) {
          err.println("Unknown option '" + arg + "'.");
          err.println(USAGE);
          return EXIT_USAGE;
        }
        else
          positional.add(arg);
      }
    }
    catch (IllegalArgumentException e) {
      err.println(e.getMessage());
      err.println(USAGE);
      return EXIT_USAGE;
    }
    if (positional.size() != 2 && positional.size() != 3) {
      err.println("Expected 2 or 3 arguments but got " + positional.size() + ".");
      err.println(USAGE);
      return EXIT_USAGE;
    }
    GeneratorOptions options;
    try {
      options = new GeneratorOptions(optionalStyle, packageInfo, packages);
    }
    catch (IllegalArgumentException e) {
      err.println(e.getMessage());
      err.println(USAGE);
      return EXIT_USAGE;
    }
    Path schemaFile = Path.of(positional.get(0));
    Path root = Path.of(positional.get(1));
    // The third argument is the package of the contract to generate, as the option for its id would be (JH-D45 point 3).
    String javaPackage = positional.size() == 3 ? positional.get(2) : null;
    if (!Files.isRegularFile(schemaFile)) {
      err.println("The schema file '" + schemaFile + "' does not exist or is not a file.");
      err.println(USAGE);
      return EXIT_USAGE;
    }
    if (Files.exists(root) && !Files.isDirectory(root)) {
      err.println("The root folder '" + root + "' exists and is not a folder.");
      err.println(USAGE);
      return EXIT_USAGE;
    }
    List<GeneratedFile> files;
    try {
      Schema schema = SchemaReader.read(schemaFile);
      // ES-D31: the imported contracts are found by id, checked and linked; they are not generated (JH-D45).
      ImportLoader.Loaded loaded = ImportLoader.load(List.of(schema), SearchPath.of(importPath));
      if (javaPackage != null) {
        if (packages.containsKey(schema.id()))
          throw new IllegalArgumentException("The package of '" + schema.id() + "' is given twice, by --package and by"
            + " the <package> argument");
        options = options.withPackage(schema.id(), javaPackage);
      }
      files = JavaGenerator.generate(schema, loaded.imported(), options);
    }
    catch (SchemaException e) {
      err.println(schemaFile + ": " + e.getMessage());
      return EXIT_FAILED;
    }
    catch (IllegalArgumentException e) {
      err.println(e.getMessage());
      return EXIT_USAGE;
    }
    catch (IOException e) {
      err.println("Cannot read the schema file '" + schemaFile + "': " + e.getMessage());
      return EXIT_FAILED;
    }
    try {
      for (GeneratedFile file : files) {
        Path target = root.resolve(file.path());
        // JH-D27 point 3: an existing package-info.java is left as it is.
        if (file.path().endsWith("/" + JavaGenerator.PACKAGE_INFO) && Files.exists(target))
          continue;
        Files.createDirectories(target.getParent());
        Files.writeString(target, file.content(), StandardCharsets.UTF_8);
        out.println("Wrote " + target);
      }
    }
    catch (IOException e) {
      err.println("Cannot write under '" + root + "': " + e.getMessage());
      return EXIT_FAILED;
    }
    return EXIT_OK;
  }
}
