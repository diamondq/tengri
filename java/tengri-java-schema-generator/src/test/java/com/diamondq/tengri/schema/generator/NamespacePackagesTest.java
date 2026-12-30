package com.diamondq.tengri.schema.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.schema.generator.cli.Main;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import com.diamondq.tengri.shim.CapabilityValue;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D30, ES-D31, ES-D34 and JH-D45: the package of a contract, the classes of an imported contract, a contract with no
 * methods, the full id on <code>@Contract</code> and the reader of an enum.
 */
class NamespacePackagesTest {

  private static final String COMMON = """
    namespace: com.acme
    contract: Common
    types:
      Color: {enum: [red, green]}
      Point: {record: {x: int, y: int}}
    errors:
      Gone:
        checked: true
        message: gone
        fields: {what: text}
      Missing:
        extends: Gone
        message: missing
        fields: {place: text}
    """;

  private static final String ENGINE = """
    namespace: com.acme
    contract: Engine
    methods:
      run: {returns: text}
    """;

  private static final String STORE = """
    namespace: com.acme
    contract: Store
    imports:
      com.acme.common.Common: [Color, Gone]
      com.acme.engine.Engine:
    types:
      Pen: {record: {color: Color, at: Common.Point, many: "[Common.Point]?", byColor: "{Color: int}"}}
      Shelf: {enum: [top, bottom]}
    errors:
      Lost: {extends: Common.Missing, message: lost, fields: {since: text}}
    capabilities:
      tint: Color
    methods:
      get: {returns: Common.Point, errors: [Gone, Lost]}
      motor: {returns: "instance(Engine)"}
    """;

  private static Schema common() {
    return SchemaReader.read(COMMON);
  }

  private static Map<String, Schema> imported() {
    Map<String, Schema> map = new LinkedHashMap<>();
    for (String yaml : List.of(COMMON, ENGINE)) {
      Schema schema = SchemaReader.read(yaml);
      map.put(schema.id(), schema);
    }
    return map;
  }

  private static String file(List<GeneratedFile> files, String name) {
    return files.stream().filter(f -> f.path().endsWith("/" + name)).findFirst().orElseThrow().content();
  }

  private static boolean has(List<GeneratedFile> files, String name) {
    return files.stream().anyMatch(f -> f.path().endsWith("/" + name));
  }

  /** Compiles the sources against the test class path and the given folders, into a new folder. */
  private static void compile(List<GeneratedFile> files, Path out, Path... classes) throws IOException {
    List<JavaFileObject> units = new ArrayList<>();
    for (GeneratedFile f : files)
      units.add(new SimpleJavaFileObject(URI.create("string:///" + f.path()), JavaFileObject.Kind.SOURCE) {
        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
          return f.content();
        }
      });
    StringBuilder path = new StringBuilder(System.getProperty("java.class.path"));
    for (Path folder : classes)
      path.append(java.io.File.pathSeparator).append(folder);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    Files.createDirectories(out);
    assertTrue(compiler.getTask(null, null, null, List.of("-proc:none", "-d", out.toString(), "-cp", path.toString()),
      null, units).call(), "the generated source compiles");
  }

  private static URLClassLoader loader(Path... folders) throws IOException {
    URL[] urls = new URL[folders.length];
    for (int i = 0; i < folders.length; i++)
      urls[i] = folders[i].toUri().toURL();
    return new URLClassLoader(urls);
  }

  @Test
  void jh_d45_the_default_package_is_the_namespace_and_the_contract_in_lower_case() {
    List<GeneratedFile> files = JavaGenerator.generate(common(), Map.of(), GeneratorOptions.DEFAULTS);
    assertTrue(files.stream().allMatch(f -> f.path().startsWith("com/acme/common/")),
      files.stream().map(GeneratedFile::path).toList().toString());
    assertTrue(file(files, "Color.java").startsWith("package com.acme.common;"));
    assertTrue(file(files, "GoneException.java").startsWith("package com.acme.common;"));
    assertTrue(file(files, "package-info.java").contains("package com.acme.common;"));
  }

  @Test
  void jh_d45_the_package_option_maps_a_contract_id_and_the_id_stays() {
    GeneratorOptions options = GeneratorOptions.DEFAULTS.withPackage("com.acme.store.Store", "org.shop.api");
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(STORE), imported(),
      options.withPackage("com.acme.common.Common", "org.shop.common").withPackage("com.acme.engine.Engine", "org.shop.engine"));
    assertTrue(files.stream().allMatch(f -> f.path().startsWith("org/shop/api/")),
      files.stream().map(GeneratedFile::path).toList().toString());
    assertTrue(file(files, "Pen.java").contains("org.shop.common.Color color"), file(files, "Pen.java"));
    // ES-D30 point 2: the id does not change when the generator is given another package.
    assertTrue(file(files, "Store.java").contains("@com.diamondq.tengri.Contract(\"com.acme.store.Store\")"));
    assertEquals("org.shop.api", options.packageOf(SchemaReader.read(STORE)));
    assertEquals("com.acme.common", options.packageOf(common()));
  }

  @Test
  void jh_d45_a_package_that_is_not_a_name_is_refused() {
    assertThrows(IllegalArgumentException.class, () -> GeneratorOptions.DEFAULTS.withPackage("com.acme.a.A", "not a name"));
  }

  @Test
  void jh_d45_the_old_form_with_one_package_still_names_the_package_of_the_contract() {
    List<GeneratedFile> files = JavaGenerator.generate(common(), "org.mine");
    assertTrue(files.stream().allMatch(f -> f.path().startsWith("org/mine/")));
  }

  @Test
  void jh_d45_a_record_refers_to_an_imported_enum_and_record_and_writes_no_class_for_them() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(STORE), imported(), GeneratorOptions.DEFAULTS);
    String pen = file(files, "Pen.java");
    assertTrue(pen.contains("com.acme.common.Color color"), pen);
    assertTrue(pen.contains("com.acme.common.Point at"), pen);
    assertTrue(pen.contains("java.util.@org.jspecify.annotations.Nullable List<com.acme.common.Point> many"), pen);
    assertTrue(pen.contains("java.util.Map<com.acme.common.Color, java.lang.Long> byColor"), pen);
    assertFalse(has(files, "Color.java"));
    assertFalse(has(files, "Point.java"));
    assertFalse(has(files, "GoneException.java"));
    assertFalse(has(files, "MissingException.java"));
    assertFalse(has(files, "Common.java"));
    assertFalse(has(files, "Engine.java"));
    assertTrue(has(files, "Shelf.java"), "the types of the contract itself are written");
    assertTrue(file(files, "Pen.java").startsWith("package com.acme.store;"));
  }

  @Test
  void jh_d45_an_error_of_an_imported_contract_is_listed_and_extended_by_its_class() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(STORE), imported(), GeneratorOptions.DEFAULTS);
    String store = file(files, "Store.java");
    assertTrue(store.contains("com.acme.common.Point get() throws com.acme.common.GoneException, com.acme.store.LostException;"),
      store);
    assertTrue(store.contains("com.acme.engine.Engine motor();"), store);
    String lost = file(files, "LostException.java");
    assertTrue(lost.contains("class LostException extends com.acme.common.MissingException"), lost);
    // The family is checked as its imported root is, and the fields of the bases come first.
    assertTrue(lost.contains("The checked error Lost"), lost);
    assertTrue(lost.contains("java.lang.String what, java.lang.String place, java.lang.String since"), lost);
    assertTrue(lost.contains("super(cause, message, what, place);"), lost);
  }

  @Test
  void jh_d45_the_generated_source_compiles_against_the_classes_of_the_imported_contracts_only(@TempDir Path dir)
    throws Exception {
    Path commonOut = dir.resolve("common");
    Path engineOut = dir.resolve("engine");
    Path storeOut = dir.resolve("store");
    compile(JavaGenerator.generate(common(), Map.of(), GeneratorOptions.DEFAULTS), commonOut);
    compile(JavaGenerator.generate(SchemaReader.read(ENGINE), Map.of(), GeneratorOptions.DEFAULTS), engineOut);
    // Store alone, with only the classes of Common and Engine on the class path.
    compile(JavaGenerator.generate(SchemaReader.read(STORE), imported(), GeneratorOptions.DEFAULTS), storeOut, commonOut,
      engineOut);
    assertTrue(Files.exists(storeOut.resolve("com/acme/store/Pen.class")));
    assertFalse(Files.exists(storeOut.resolve("com/acme/common")), "no class of Common is written by Store");
    try (URLClassLoader loader = loader(storeOut, commonOut, engineOut)) {
      assertEquals(com.diamondq.tengri.Contract.class, loader.loadClass("com.diamondq.tengri.Contract"));
      Class<?> store = loader.loadClass("com.acme.store.Store");
      assertEquals("com.acme.store.Store", store.getAnnotation(com.diamondq.tengri.Contract.class).value());
      assertEquals(loader.loadClass("com.acme.common.Point"), store.getMethod("get").getReturnType());
      assertEquals(2, store.getMethod("get").getExceptionTypes().length);
      Class<?> lost = loader.loadClass("com.acme.store.LostException");
      assertEquals(loader.loadClass("com.acme.common.MissingException"), lost.getSuperclass());
      assertFalse(java.lang.reflect.Modifier.isFinal(lost.getModifiers()), "JH-D47: an error class is never final");
      assertEquals(loader.loadClass("com.acme.common.GoneException"), store.getMethod("get").getExceptionTypes()[0]);
    }
  }

  @Test
  void jh_d47_the_class_of_an_error_that_extends_an_imported_error_compiles_and_the_imported_class_is_not_final(
    @TempDir Path dir) throws Exception {
    Path commonOut = dir.resolve("common");
    Path engineOut = dir.resolve("engine");
    Path storeOut = dir.resolve("store");
    compile(JavaGenerator.generate(common(), Map.of(), GeneratorOptions.DEFAULTS), commonOut);
    compile(JavaGenerator.generate(SchemaReader.read(ENGINE), Map.of(), GeneratorOptions.DEFAULTS), engineOut);
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(STORE), imported(), GeneratorOptions.DEFAULTS);
    for (GeneratedFile file : files)
      if (file.path().endsWith("LostException.java"))
        assertTrue(file.content().contains("public class LostException extends com.acme.common.MissingException"),
          file.content());
    compile(files, storeOut, commonOut, engineOut);
    try (URLClassLoader loader = loader(storeOut, commonOut, engineOut)) {
      Class<?> missing = loader.loadClass("com.acme.common.MissingException");
      assertFalse(java.lang.reflect.Modifier.isFinal(missing.getModifiers()));
      assertEquals(missing, loader.loadClass("com.acme.store.LostException").getSuperclass());
    }
  }

  @Test
  void jh_d45_the_package_option_of_an_imported_contract_gives_the_classes_that_it_was_built_with(@TempDir Path dir)
    throws Exception {
    GeneratorOptions common = GeneratorOptions.DEFAULTS.withPackage("com.acme.common.Common", "org.shop.common");
    GeneratorOptions all = common.withPackage("com.acme.engine.Engine", "org.shop.engine");
    Path commonOut = dir.resolve("common");
    Path engineOut = dir.resolve("engine");
    Path storeOut = dir.resolve("store");
    compile(JavaGenerator.generate(common(), Map.of(), all), commonOut);
    compile(JavaGenerator.generate(SchemaReader.read(ENGINE), Map.of(), all), engineOut);
    compile(JavaGenerator.generate(SchemaReader.read(STORE), imported(), all), storeOut, commonOut, engineOut);
    try (URLClassLoader loader = loader(storeOut, commonOut, engineOut)) {
      assertNotNull(loader.loadClass("org.shop.common.Color"));
      assertEquals(loader.loadClass("org.shop.common.Point"), loader.loadClass("com.acme.store.Store").getMethod("get")
        .getReturnType());
    }
  }

  @Test
  void es_d31_a_contract_with_no_methods_gets_its_types_and_errors_and_no_interface() {
    List<GeneratedFile> files = JavaGenerator.generate(common(), Map.of(), GeneratorOptions.DEFAULTS);
    assertTrue(has(files, "Color.java"));
    assertTrue(has(files, "Point.java"));
    assertTrue(has(files, "GoneException.java"));
    assertFalse(has(files, "Common.java"), "no interface for a contract with no methods");
    assertFalse(has(files, "CommonCapabilities.java"));
    assertFalse(files.stream().anyMatch(f -> f.content().contains("@com.diamondq.tengri.Contract")));
  }

  @Test
  void es_d30_the_contract_annotation_carries_the_full_contract_id() {
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(ENGINE), Map.of(), GeneratorOptions.DEFAULTS);
    String engine = file(files, "Engine.java");
    assertTrue(engine.contains("@com.diamondq.tengri.Contract(\"com.acme.engine.Engine\")\npublic interface Engine {"),
      engine);
  }

  @Test
  void es_d34_a_generated_enum_reads_a_name_and_raises_the_invalid_call_error_for_an_unknown_one(@TempDir Path dir)
    throws Exception {
    Path commonOut = dir.resolve("common");
    List<GeneratedFile> files = JavaGenerator.generate(common(), Map.of(), GeneratorOptions.DEFAULTS);
    assertTrue(file(files, "Color.java").contains("public static Color fromName(java.lang.String name)"));
    assertFalse(file(files, "Color.java").contains("valueOf"));
    compile(files, commonOut);
    try (URLClassLoader loader = loader(commonOut)) {
      Class<?> color = loader.loadClass("com.acme.common.Color");
      assertEquals(color.getEnumConstants()[1], color.getMethod("fromName", String.class).invoke(null, "green"));
      for (String bad : new String[] {"blue", "Red", "", null}) {
        InvocationTargetException e = assertThrows(InvocationTargetException.class,
          () -> color.getMethod("fromName", String.class).invoke(null, bad));
        assertTrue(e.getCause() instanceof TengriInvalidCallException, String.valueOf(e.getCause()));
        assertTrue(e.getCause().getMessage().contains("'" + bad + "'") && e.getCause().getMessage().contains("'Color'"),
          e.getCause().getMessage());
      }
    }
  }

  @Test
  void es_d34_the_capability_reader_of_an_enum_raises_the_invalid_call_error_and_not_valueOf(@TempDir Path dir)
    throws Exception {
    Path commonOut = dir.resolve("common");
    Path engineOut = dir.resolve("engine");
    Path storeOut = dir.resolve("store");
    compile(JavaGenerator.generate(common(), Map.of(), GeneratorOptions.DEFAULTS), commonOut);
    compile(JavaGenerator.generate(SchemaReader.read(ENGINE), Map.of(), GeneratorOptions.DEFAULTS), engineOut);
    List<GeneratedFile> files = JavaGenerator.generate(SchemaReader.read(STORE), imported(), GeneratorOptions.DEFAULTS);
    assertFalse(file(files, "StoreCapabilities.java").contains("valueOf"));
    compile(files, storeOut, commonOut, engineOut);
    try (URLClassLoader loader = loader(storeOut, commonOut, engineOut)) {
      Class<?> capabilities = loader.loadClass("com.acme.store.StoreCapabilities");
      Object ok = capabilities.getMethod("fromValues", Map.class).invoke(null,
        Map.of("tint", new CapabilityValue(null, null, "green", null)));
      assertEquals(loader.loadClass("com.acme.common.Color").getEnumConstants()[1],
        capabilities.getMethod("tint").invoke(ok));
      InvocationTargetException e = assertThrows(InvocationTargetException.class, () -> capabilities
        .getMethod("fromValues", Map.class).invoke(null, Map.of("tint", new CapabilityValue(null, null, "blue", null))));
      assertTrue(e.getCause() instanceof TengriInvalidCallException, String.valueOf(e.getCause()));
      assertTrue(e.getCause().getMessage().contains("'blue'") && e.getCause().getMessage().contains("'Color'"),
        e.getCause().getMessage());
    }
  }

  @Test
  void jh_d45_the_command_line_generates_in_the_default_package_and_takes_the_package_option(@TempDir Path dir)
    throws Exception {
    Path path = dir.resolve("path");
    for (String[] entry : new String[][] {{"com/acme/common/Common.yaml", COMMON}, {"com/acme/engine/Engine.yaml", ENGINE}}) {
      Path file = path.resolve(entry[0]);
      Files.createDirectories(file.getParent());
      Files.writeString(file, entry[1], StandardCharsets.UTF_8);
    }
    Path schema = dir.resolve("com/acme/store/Store.yaml");
    Files.createDirectories(schema.getParent());
    Files.writeString(schema, STORE, StandardCharsets.UTF_8);
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8);
    PrintStream out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
    // Two arguments: the package is the default one, and Common and Engine are in the packages of the option.
    Path rootA = dir.resolve("a");
    int code = Main.run(new String[] {"--import-path=" + path, "--package=com.acme.common.Common=org.shop.common",
      schema.toString(), rootA.toString()}, out, errStream);
    assertEquals(0, code, err.toString(StandardCharsets.UTF_8));
    assertTrue(Files.isRegularFile(rootA.resolve("com/acme/store/Pen.java")));
    assertFalse(Files.exists(rootA.resolve("org")), "an imported contract is not generated");
    assertTrue(Files.readString(rootA.resolve("com/acme/store/Pen.java")).contains("org.shop.common.Color color"));
    // Three arguments: the package of the contract itself.
    Path rootB = dir.resolve("b");
    code = Main.run(new String[] {"--import-path=" + path, schema.toString(), rootB.toString(), "org.shop.api"}, out,
      errStream);
    assertEquals(0, code, err.toString(StandardCharsets.UTF_8));
    assertTrue(Files.isRegularFile(rootB.resolve("org/shop/api/Pen.java")));
    // The package of one contract given twice, and a package option that is not an id and a package.
    assertEquals(Main.EXIT_USAGE, Main.run(new String[] {"--import-path=" + path,
      "--package=com.acme.store.Store=org.a", schema.toString(), dir.resolve("c").toString(), "org.b"}, out, errStream));
    assertEquals(Main.EXIT_USAGE, Main.run(new String[] {"--package=nothing", schema.toString(),
      dir.resolve("d").toString()}, out, errStream));
    assertFalse(Files.exists(dir.resolve("c")));
  }
}
