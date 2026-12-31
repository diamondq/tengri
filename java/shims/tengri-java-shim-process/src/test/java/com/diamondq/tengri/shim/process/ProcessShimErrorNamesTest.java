package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.process.lib.BoomChildException;
import com.diamondq.tengri.shim.process.lib.BoomException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * EX-D18, EX-D19: the names in {@code exitCodes.errors} and in the patterns of {@code stderr} are resolved against the
 * contract (a bare name) or read as a full id (any other name), and the contract id of a file is the full id.
 */
class ProcessShimErrorNamesTest {

  private static final String ID = "com.diamondq.tengri.test.ImportedErrorsApi";

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  @TempDir
  Path mTemp;

  private Path mFolder;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws Exception {
    mFolder = Files.createDirectory(mTemp.resolve("components"));
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, mFolder.toString().replace('\\', '/'))));
  }

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String method(String name, String extra) {
    return "    " + name + ":\n      args: [-cp, \"{config.cp}\", " + ToolHelper.class.getName() + ", fail, \"3\", \"{\\\"code\\\":3}\"]\n"
      + "      result: {encoding: text}\n" + extra;
  }

  private ImportedErrorsApi api(String errors, String id) throws Exception {
    String codes = "      exitCodes: {errors: {3: " + errors + "}}\n";
    String patterns = "      stderr: {policy: patterns, patterns: [{match: code, error: " + errors + "}]}\n";
    Files.writeString(mFolder.resolve("api.yaml"), "componentId: api\ncontractId: " + id + "\njavaInterface: "
      + ImportedErrorsApi.class.getName() + "\nbinding:\n  program: {name: java, config: java}\n  methods:\n"
      + method("own", codes) + method("imported", codes) + method("qualified", codes) + method("unknown", codes)
      + method("pattern", patterns), StandardCharsets.UTF_8);
    return (ImportedErrorsApi) mShim.resolve(mShim.start(new ComponentRef("api", id), new ComponentConfig(Map.of("java",
      JAVA, "cp", classesDir()))));
  }

  @Test
  void ex_d18_a_bare_error_that_the_contract_declares_is_in_the_package_of_the_contract() throws Exception {
    ImportedErrorsApi api = api("BadInput", ID);
    BadInputException ex = assertThrows(BadInputException.class, api::own);
    assertInstanceOf(ProcessShimFailureException.class, ex.getCause());
  }

  @Test
  void ex_d18_a_bare_error_that_the_contract_imports_is_the_class_of_the_contract_that_declares_it() throws Exception {
    ImportedErrorsApi api = api("Boom", ID);
    BoomException ex = assertThrows(BoomException.class, api::imported);
    assertEquals("{\"code\":3}", ex.getMessage());
    assertInstanceOf(ProcessShimFailureException.class, ex.getCause());
  }

  @Test
  void ex_d19_a_family_member_that_the_method_does_not_list_is_raised_by_its_full_id() throws Exception {
    ImportedErrorsApi api = api("com.diamondq.tengri.shim.process.lib.BoomChild", ID);
    BoomChildException ex = assertThrows(BoomChildException.class, api::qualified);
    assertInstanceOf(ProcessShimFailureException.class, ex.getCause());
  }

  @Test
  void ex_d19_the_contract_name_form_is_refused() throws Exception {
    ImportedErrorsApi api = api("Lib.Boom", ID);
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::qualified);
    assertTrue(ex.getMessage().contains("Lib.Boom"), ex.getMessage());
  }

  @Test
  void ex_d19_an_unknown_full_id_is_the_failure_of_the_shim() throws Exception {
    ImportedErrorsApi api = api("com.diamondq.tengri.shim.process.lib.Nope", ID);
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::qualified);
    assertTrue(ex.getMessage().contains("Nope"), ex.getMessage());
  }

  @Test
  void ex_d18_an_unknown_name_is_the_failure_of_the_shim() throws Exception {
    ImportedErrorsApi api = api("Nope", ID);
    ProcessShimFailureException ex = assertThrows(ProcessShimFailureException.class, api::unknown);
    assertTrue(ex.getMessage().contains("Nope"), ex.getMessage());
  }

  @Test
  void ex_d19_a_pattern_that_names_a_family_member_by_its_full_id_raises_it() throws Exception {
    ImportedErrorsApi api = api("com.diamondq.tengri.shim.process.lib.BoomChild", ID);
    assertThrows(BoomChildException.class, api::pattern);
  }

  @Test
  void ex_d18_a_file_with_a_short_contract_id_makes_discover_raise() throws Exception {
    Files.writeString(mFolder.resolve("short.yaml"), "componentId: short\ncontractId: ImportedErrorsApi\nbinding:\n"
      + "  methods: {}\n", StandardCharsets.UTF_8);
    Files.writeString(mFolder.resolve("full.yaml"), "componentId: full\ncontractId: " + ID + "\nbinding:\n"
      + "  methods: {}\n", StandardCharsets.UTF_8);
    com.diamondq.tengri.shim.DiscoverFailedException ex = assertThrows(com.diamondq.tengri.shim.DiscoverFailedException.class,
      () -> mShim.discover(null));
    assertTrue(ex.reason().contains("short.yaml"), ex.reason());
    Files.delete(mFolder.resolve("short.yaml"));
    var components = mShim.discover(null).components();
    assertEquals(1, components.size());
    assertEquals("full", components.get(0).componentId());
    assertEquals(ID, components.get(0).contractId());
  }
}
