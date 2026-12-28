package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ConfigInvalidException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * EX-D3: how the program is resolved: an absolute path, then {@code programSearchPath}, then the host's
 * {@code PATH} with {@code inheritPath}, {@code PATHEXT} on Windows, and a {@code .cmd} or {@code .bat} refused.
 */
class ProgramResolverTest {

  @TempDir
  Path mTemp;

  private Path mOne;

  private Path mTwo;

  @BeforeEach
  void setUp() throws IOException {
    mOne = Files.createDirectory(mTemp.resolve("one"));
    mTwo = Files.createDirectory(mTemp.resolve("two"));
  }

  private static Path make(Path folder, String name) throws IOException {
    Path p = folder.resolve(name);
    Files.writeString(p, "x");
    p.toFile().setExecutable(true);
    return p;
  }

  private static Path resolve(String value, List<Path> search, boolean inherit, String hostPath, boolean windows,
    String pathExt)
    throws ConfigInvalidException {
    return ProgramResolver.resolve("python", value, search, inherit, hostPath, windows, pathExt);
  }

  @Test
  void ex_d3_an_absolute_path_wins_over_the_search_path() throws Exception {
    Path wanted = make(mOne, "tool");
    make(mTwo, "tool");
    assertEquals(wanted, resolve(wanted.toString(), List.of(mTwo), true, mTwo.toString(), false, null));
  }

  @Test
  void ex_d3_an_absolute_path_that_is_missing_is_config_invalid_for_the_entry() {
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> resolve(mOne.resolve("nope")
      .toString(), List.of(mTwo), true, mTwo.toString(), false, null));
    assertEquals("python", ex.entry());
  }

  @Test
  void ex_d3_a_bare_name_is_searched_in_the_search_path_in_order() throws Exception {
    Path first = make(mOne, "tool");
    make(mTwo, "tool");
    assertEquals(first, resolve("tool", List.of(mOne, mTwo), false, null, false, null));
    assertEquals(mTwo.resolve("tool"), resolve("tool", List.of(mTemp, mTwo), false, null, false, null));
  }

  @Test
  void ex_d3_the_host_path_is_used_only_with_inheritPath() throws Exception {
    make(mTwo, "tool");
    String hostPath = mOne + File.pathSeparator + mTwo;
    assertThrows(ConfigInvalidException.class, () -> resolve("tool", List.of(), false, hostPath, false, null));
    assertEquals(mTwo.resolve("tool"), resolve("tool", List.of(), true, hostPath, false, null));
  }

  @Test
  void ex_d3_the_search_path_comes_before_the_host_path() throws Exception {
    Path inSearch = make(mOne, "tool");
    make(mTwo, "tool");
    assertEquals(inSearch, resolve("tool", List.of(mOne), true, mTwo.toString(), false, null));
  }

  @Test
  void ex_d3_a_program_that_is_not_found_is_config_invalid() {
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> resolve("tool", List.of(mOne), true,
      mTwo.toString(), false, null));
    assertEquals("python", ex.entry());
    assertTrue(ex.reason().contains("not found"));
  }

  @Test
  void ex_d3_a_relative_path_with_a_separator_is_neither_absolute_nor_bare() throws Exception {
    make(mOne, "tool");
    assertThrows(ConfigInvalidException.class, () -> resolve("sub/tool", List.of(mOne), true, null, false, null));
    assertThrows(ConfigInvalidException.class, () -> resolve("", List.of(mOne), true, null, false, null));
  }

  @Test
  void ex_d3_a_file_that_is_not_executable_is_not_found_on_posix() throws Exception {
    Assumptions.assumeFalse(CommandRunner.isWindows());
    Path p = mOne.resolve("tool");
    Files.writeString(p, "x");
    p.toFile().setExecutable(false);
    assertThrows(ConfigInvalidException.class, () -> resolve("tool", List.of(mOne), false, null, false, null));
  }

  @Test
  void ex_d3_windows_tries_pathext_in_its_order() throws Exception {
    make(mOne, "tool.exe");
    make(mOne, "tool.foo");
    assertEquals(mOne.resolve("tool.foo"), resolve("tool", List.of(mOne), false, null, true, ".FOO;.EXE"));
    assertEquals(mOne.resolve("tool.exe"), resolve("tool", List.of(mOne), false, null, true, ".EXE;.FOO"));
  }

  @Test
  void ex_d3_windows_uses_the_default_pathext_when_the_host_has_none() throws Exception {
    make(mOne, "tool.exe");
    assertEquals(mOne.resolve("tool.exe"), resolve("tool", List.of(mOne), false, null, true, null));
    assertEquals(mOne.resolve("tool.exe"), resolve("tool.exe", List.of(mOne), false, null, true, null));
    assertEquals(mOne.resolve("tool.exe"), resolve(mOne.resolve("tool").toString(), List.of(), false, null, true,
      null));
  }

  @Test
  void ex_d3_windows_refuses_a_cmd_or_bat() throws Exception {
    make(mOne, "run.cmd");
    make(mTwo, "run2.bat");
    for (String value : List.of(mOne.resolve("run.cmd").toString(), "run", mTwo.resolve("run2.bat").toString())) {
      ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> resolve(value, List.of(mOne), false,
        null, true, ".COM;.EXE;.BAT;.CMD"));
      assertEquals("python", ex.entry());
      assertTrue(ex.reason().contains("refused"), ex.reason());
    }
    assertThrows(ConfigInvalidException.class, () -> resolve("run2", List.of(mTwo), false, null, true, null));
    // even when PATHEXT does not list them
    assertThrows(ConfigInvalidException.class, () -> resolve(mOne.resolve("run.cmd").toString(), List.of(), false, null,
      true, ".EXE"));
  }

  @Test
  void ex_d3_the_rules_of_windows_do_not_apply_elsewhere() throws Exception {
    Assumptions.assumeFalse(CommandRunner.isWindows());
    make(mOne, "run.cmd");
    assertEquals(mOne.resolve("run.cmd"), resolve("run.cmd", List.of(mOne), false, null, false, null));
    make(mOne, "tool.exe");
    assertThrows(ConfigInvalidException.class, () -> resolve("tool", List.of(mOne), false, null, false, null));
  }
}
