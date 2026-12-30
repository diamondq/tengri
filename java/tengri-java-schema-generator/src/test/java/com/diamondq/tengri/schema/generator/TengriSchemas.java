package com.diamondq.tengri.schema.generator;

import com.diamondq.tengri.schema.generator.GeneratorOptions.OptionalStyle;
import com.diamondq.tengri.schema.generator.GeneratorOptions.PackageInfo;
import com.diamondq.tengri.schema.generator.imports.ImportLoader;
import com.diamondq.tengri.schema.generator.imports.SearchPath;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The schemas of the module tengri-schemas as the tests read them (JH-D15, JH-D46): from the folder of the module, in
 * the folders of the contract ids (ES-D30 point 4), with the imports found on the same folder (ES-D31).
 */
final class TengriSchemas {

  /** The namespace of the tengri schemas (JH-D46). */
  static final String NAMESPACE = "com.diamondq.tengri";

  private TengriSchemas() {
  }

  /**
   * @return the folder that holds the schemas of the module tengri-schemas, found by walking up from the working
   *         directory of the test
   */
  static Path folder() {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null) {
      Path folder = dir.resolve("tengri-schemas").resolve("src").resolve("main").resolve("resources")
        .resolve("schemas");
      if (Files.isDirectory(folder))
        return folder;
      dir = dir.getParent();
    }
    throw new AssertionError("tengri-schemas/src/main/resources/schemas not found");
  }

  /**
   * @param name the name of a contract of tengri, such as <code>Shim</code>
   * @return the path of its file, which is its id as folders (ES-D30 point 4)
   */
  static Path file(String name) {
    return folder().resolve((NAMESPACE + "." + name.toLowerCase(Locale.ROOT) + "." + name).replace('.', '/') + ".yaml");
  }

  /**
   * @param name the name of a contract of tengri
   * @return the contract, read from its file with the check of its path
   * @throws IOException the file cannot be read
   */
  static Schema read(String name) throws IOException {
    return SchemaReader.read(file(name));
  }

  /**
   * @param schema a contract of tengri
   * @return the contracts that it imports, loaded from the folder of the module
   * @throws IOException a file cannot be read
   */
  static Map<String, Schema> imported(Schema schema) throws IOException {
    return ImportLoader.load(List.of(schema), SearchPath.of(List.of(folder()))).imported();
  }

  /**
   * @param name the name of a contract of tengri
   * @param javaPackage the Java package to generate it in
   * @return the generated files, with the imports of the contract linked and not generated
   * @throws IOException a file cannot be read
   */
  static List<GeneratedFile> generate(String name, String javaPackage) throws IOException {
    return generate(name, javaPackage, new GeneratorOptions(OptionalStyle.NULL, PackageInfo.AUTO));
  }

  /**
   * @param name the name of a contract of tengri
   * @param javaPackage the Java package to generate it in
   * @param options the options of the generator
   * @return the generated files, with the imports of the contract linked and not generated
   * @throws IOException a file cannot be read
   */
  static List<GeneratedFile> generate(String name, String javaPackage, GeneratorOptions options) throws IOException {
    Schema schema = read(name);
    return JavaGenerator.generate(schema, imported(schema), options.withPackage(schema.id(), javaPackage));
  }
}
