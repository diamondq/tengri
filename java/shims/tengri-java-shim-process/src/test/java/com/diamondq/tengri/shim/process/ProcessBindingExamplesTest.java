package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The example bindings of the manual page {@code manual/process-binding.md} (EX-I1): the page shows these files
 * word for word, and this class loads them with the shim. The method and the service example run against the helper
 * program of the other tests; the three examples of EX-R1 (a Python script, {@code docker run}, a docker web server)
 * need programs that are not installed everywhere, so they are only loaded and described.
 */
class ProcessBindingExamplesTest {

  private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", CommandRunner.isWindows()
    ? "java.exe" : "java").toString();

  private static final List<String> EXAMPLES = List.of("py-transcriber", "docker-tts", "docker-kokoro-service",
    "tool-example", "web-example");

  private final ProcessShim mShim = new ProcessShim();

  @TempDir
  Path mTemp;

  private static Path examples() {
    try {
      return Path.of(ProcessBindingExamplesTest.class.getResource("/examples").toURI());
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String classesDir() {
    try {
      return Path.of(ToolHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
    catch (URISyntaxException ex) {
      throw new IllegalStateException(ex);
    }
  }

  @BeforeEach
  void setUp() throws Exception {
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, examples().toString().replace('\\', '/'))));
  }

  @AfterEach
  void tearDown() {
    mShim.stopAllProcesses();
  }

  private ComponentConfig config(String... pairs) {
    Map<String, String> config = new LinkedHashMap<>();
    config.put("java", JAVA);
    config.put("cp", classesDir());
    for (int i = 0; i < pairs.length; i += 2)
      config.put(pairs[i], pairs[i + 1]);
    return new ComponentConfig(config);
  }

  private Set<String> entryNames(String id, String contractId) throws Exception {
    Set<String> names = new TreeSet<>();
    for (ConfigEntryDescription e : mShim.describe(new ComponentRef(id, contractId)).entries())
      names.add(e.name());
    return names;
  }

  private static int get(String url) throws Exception {
    HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
    c.setConnectTimeout(2000);
    c.setReadTimeout(2000);
    return c.getResponseCode();
  }

  // ---- the page shows the files ----

  @Test
  void ex_i1_the_page_shows_each_example_binding_word_for_word() throws Exception {
    Path page = Path.of("..", "..", "..", "manual", "process-binding.md").toAbsolutePath().normalize();
    String text = Files.readString(page, StandardCharsets.UTF_8).replace("\r\n", "\n");
    for (String name : EXAMPLES) {
      String file = Files.readString(examples().resolve(name + ".yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
      assertTrue(text.contains("```yaml\n" + file + "```"), "the page does not show " + name + ".yaml word for word");
    }
  }

  // ---- the three examples of EX-R1: loaded, not run ----

  @Test
  void ex_i1_every_example_file_is_a_component_of_the_shim() throws Exception {
    Set<String> ids = new TreeSet<>();
    mShim.discover(null).components().forEach(p -> ids.add(p.componentId()));
    assertEquals(new TreeSet<>(List.of("py-transcriber", "docker-tts", "docker-kokoro-service", "tool-example",
      "web-example")), ids);
  }

  @Test
  void ex_i1_the_script_example_has_the_config_entries_that_the_page_names() throws Exception {
    assertEquals(new TreeSet<>(List.of("python", "workDir", "programSearchPath", "inheritPath", "script", "modelDir")),
      entryNames("py-transcriber", "com.diamondq.tengri.test.Transcriber"));
    for (ConfigEntryDescription e : mShim.describe(new ComponentRef("py-transcriber", "com.diamondq.tengri.test.Transcriber")).entries())
      assertEquals(e.name().equals("modelDir"), e.secret(), e.name());
  }

  @Test
  void ex_i1_the_docker_run_example_has_the_config_entries_that_the_page_names() throws Exception {
    assertEquals(new TreeSet<>(List.of("docker", "workDir", "programSearchPath", "inheritPath", "image")), entryNames(
      "docker-tts", "com.diamondq.tengri.test.TextToSpeech"));
  }

  @Test
  void ex_i1_the_docker_service_example_has_the_shared_entry() throws Exception {
    assertEquals(new TreeSet<>(List.of("docker", "workDir", "programSearchPath", "inheritPath", "shared", "image")),
      entryNames("docker-kokoro-service", "com.diamondq.tengri.service.Service"));
  }

  // ---- the method example, run ----

  private ToolApi tool() throws Exception {
    InstanceRef instance = mShim.start(new ComponentRef("tool-example", "com.diamondq.tengri.test.Tool"), config("label", "L"));
    return (ToolApi) mShim.resolve(instance);
  }

  @Test
  void ex_i1_the_method_example_builds_its_arguments_with_groups_and_a_quoted_number() throws Exception {
    ToolApi api = tool();
    assertEquals(List.of("one", "--second=two", "--flag", "two", "--number", "5", "3"), List.of(api.run("one", "two",
      true, 5L).split("\u001f")));
    assertEquals(List.of("one", "--second=two", "--noflag", "3"), List.of(api.run("one", "two", null, null).split(
      "\u001f")));
  }

  @Test
  void ex_i1_the_method_example_gives_the_child_only_the_env_entries_of_the_binding() throws Exception {
    String printed = tool().env("p q");
    assertTrue(printed.contains("TOOL_LABEL=L\n"), printed);
    assertTrue(printed.contains("TOOL_PARAM=p q\n"), printed);
    assertFalse(printed.contains("USERPROFILE="), printed);
  }

  @Test
  void ex_i1_the_method_example_takes_its_cwd_from_a_parameter_when_it_opts_in() throws Exception {
    Path folder = Files.createDirectory(mTemp.resolve("work")).toRealPath();
    assertEquals(folder.toString(), tool().inFolder(folder.toString()));
  }

  @Test
  void ex_i1_the_method_example_has_the_text_json_and_file_results() throws Exception {
    ToolApi api = tool();
    assertEquals("some text", api.text("some text"));
    assertEquals(3L, api.count());
    assertEquals("hello", api.fileText());
  }

  @Test
  void ex_i1_the_method_example_maps_an_exit_code_and_a_stderr_pattern_to_declared_errors() throws Exception {
    ToolApi api = tool();
    assertThrows(BadInputException.class, api::failing);
    assertThrows(DetailedException.class, api::detailed);
  }

  // ---- the service example, run ----

  @Test
  void ex_i1_the_service_example_starts_a_server_and_instances_share_it_unless_shared_is_false() throws Exception {
    ComponentRef ref = new ComponentRef("web-example", "com.diamondq.tengri.service.Service");
    InstanceRef first = mShim.start(ref, config());
    String base = ((ServiceApi) mShim.resolve(first)).endpoints().get("baseUrl");
    assertEquals(200, get(base + "/health"));
    InstanceRef second = mShim.start(ref, config());
    assertEquals(1, mShim.processCount());
    assertEquals(base, ((ServiceApi) mShim.resolve(second)).endpoints().get("baseUrl"));
    InstanceRef own = mShim.start(ref, config("shared", "false"));
    assertEquals(2, mShim.processCount());
    assertFalse(base.equals(((ServiceApi) mShim.resolve(own)).endpoints().get("baseUrl")));
    mShim.stop(own);
    mShim.stop(second);
    mShim.stop(first);
    assertEquals(0, mShim.processCount());
  }
}
