package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriListener;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.DiscoverFailedException;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A broken component file is a failing candidate, a file that cannot be named makes {@code discover} raise, and an
 * unreadable file or folder goes to the listener and is read again (JX-D13, EX-D23, EO-D47).
 */
class ProcessShimFaultTest {

  private static final String CONTRACT = "com.diamondq.tengri.test.Tool";

  @TempDir
  Path mTemp;

  private Path mOne;

  private Path mTwo;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws Exception {
    mOne = Files.createDirectory(mTemp.resolve("one"));
    mTwo = Files.createDirectory(mTemp.resolve("two"));
  }

  @AfterEach
  void tearDown() {
    mShim.close();
  }

  private void config(Path... folders) throws Exception {
    StringBuilder sb = new StringBuilder();
    for (Path f : folders)
      sb.append(f.toString().replace('\\', '/')).append('\n');
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, sb.toString().replace('\\', '/'))));
  }

  private Path write(Path folder, String id, String binding) throws IOException {
    Path p = folder.resolve(id + ".yaml");
    Files.writeString(p, "componentId: " + id + "\ncontractId: " + CONTRACT + "\nbinding:\n  program: {name: tool}\n" + binding,
      StandardCharsets.UTF_8);
    return p;
  }

  private static String methods(String methodLines) {
    return "  methods:\n    run:\n      args: [x]\n" + methodLines;
  }

  /** Asserts that the file is a failing candidate whose reason names the file, the component and the fault. */
  private void assertFailing(String id, String... reasonParts) throws Exception {
    ComponentRef ref = new ComponentRef(id, CONTRACT);
    assertTrue(mShim.discover(null).components().contains(ref), "listed: " + id);
    ComponentFailedException described = assertThrows(ComponentFailedException.class, () -> mShim.describe(ref));
    ComponentFailedException started = assertThrows(ComponentFailedException.class, () -> mShim.start(ref, null));
    for (ComponentFailedException ex : List.of(described, started)) {
      assertEquals(id, ex.componentId());
      assertTrue(ex.reason().contains(id + ".yaml"), ex.reason());
      assertTrue(ex.reason().contains("'" + id + "'"), ex.reason());
      for (String part : reasonParts)
        assertTrue(ex.reason().contains(part), ex.reason());
    }
  }

  // ---- EX-D23 point 1: the faults of a binding ----

  @Test
  void ex_d23_error_if_nonempty_without_error_is_a_failing_candidate() throws Exception {
    write(mOne, "noerror", methods("      stderr: {policy: error-if-nonempty}\n"));
    config(mOne);
    assertFailing("noerror", "error");
  }

  @Test
  void ex_d23_a_match_that_is_not_portable_is_a_failing_candidate() throws Exception {
    write(mOne, "regex", methods("      stderr: {policy: patterns, patterns: [{match: '(?<=a)b', error: BadInput}]}\n"));
    config(mOne);
    assertFailing("regex");
  }

  @Test
  void ex_d23_a_placeholder_of_an_optional_parameter_outside_a_group_is_a_failing_candidate() throws Exception {
    Files.writeString(mOne.resolve("opt.yaml"), "componentId: opt\ncontractId: com.diamondq.tengri.test.Tool\njavaInterface: "
      + ToolApi.class.getName() + "\nbinding:\n  program: {name: tool}\n  methods:\n    run:\n      args: [\"{flag}\"]\n",
      StandardCharsets.UTF_8);
    config(mOne);
    assertFailing("opt", "'{flag}'");
  }

  @Test
  void ex_d23_a_found_placeholder_outside_exports_or_of_a_name_values_lacks_is_a_failing_candidate() throws Exception {
    String discover = "    discover: {args: [x], values: {p: {match: '(x)'}}}\n";
    Files.writeString(mOne.resolve("outside.yaml"), "componentId: outside\ncontractId: " + CONTRACT + "\nbinding:\n"
      + "  program: {name: java}\n  service:\n    launch: {args: [\"{found.p}\"]}\n" + discover
      + "    exports: {p: \"{found.p}\"}\n", StandardCharsets.UTF_8);
    Files.writeString(mOne.resolve("lacks.yaml"), "componentId: lacks\ncontractId: " + CONTRACT + "\nbinding:\n"
      + "  program: {name: java}\n  service:\n    launch: {args: [x]}\n" + discover + "    exports: {p: \"{found.q}\"}\n",
      StandardCharsets.UTF_8);
    config(mOne);
    assertFailing("outside", "found");
    assertFailing("lacks", "found");
  }

  @Test
  void ex_d23_a_report_beside_a_service_is_refused_and_the_reason_names_the_key() throws Exception {
    Files.writeString(mOne.resolve("both.yaml"), "componentId: both\ncontractId: " + CONTRACT + "\nbinding:\n"
      + "  program: {name: java}\n  service:\n    launch: {args: [x]}\n    exports: {a: \"x\"}\n  report:\n    args: [y]\n"
      + "    stdin: {encoding: json, param: described}\n    result: {encoding: json}\n", StandardCharsets.UTF_8);
    config(mOne);
    assertFailing("both", "'report'");
  }

  // ---- JX-D13: a file that cannot be named, a duplicate id ----

  @Test
  void jx_d13_a_binding_with_both_methods_and_service_or_neither_is_a_failing_candidate() throws Exception {
    Files.writeString(mOne.resolve("both.yaml"), "componentId: both\ncontractId: " + CONTRACT
      + "\nbinding: {methods: {}, service: {}}\n", StandardCharsets.UTF_8);
    Files.writeString(mOne.resolve("neither.yaml"), "componentId: neither\ncontractId: " + CONTRACT + "\nbinding: {}\n",
      StandardCharsets.UTF_8);
    config(mOne);
    assertFailing("both", "methods");
    assertFailing("neither", "neither");
  }

  @Test
  void jx_d13_a_cwd_placeholder_of_a_parameter_without_cwd_from_parameter_is_a_failing_candidate() throws Exception {
    Files.writeString(mOne.resolve("cwd.yaml"), "componentId: cwd\ncontractId: " + CONTRACT + "\njavaInterface: "
      + ToolApi.class.getName() + "\nbinding:\n  program: {name: tool}\n  methods:\n    ids:\n      args: []\n"
      + "      cwd: \"{value}\"\n", StandardCharsets.UTF_8);
    config(mOne);
    assertFailing("cwd", "cwdFromParameter");
  }

  @Test
  void jx_d13_a_duplicate_id_with_another_contract_id_loses_as_a_failing_candidate() throws Exception {
    write(mOne, "same", methods(""));
    Files.writeString(mTwo.resolve("same.yaml"), "componentId: same\ncontractId: com.diamondq.tengri.test.Other\nbinding:\n"
      + "  program: {name: tool}\n" + methods(""), StandardCharsets.UTF_8);
    config(mOne, mTwo);
    ComponentRef loser = new ComponentRef("same", "com.diamondq.tengri.test.Other");
    assertTrue(mShim.discover(null).components().contains(loser));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class, () -> mShim.describe(loser));
    assertTrue(ex.reason().contains("already defined") && ex.reason().contains(mOne.resolve("same.yaml").toString()),
      ex.reason());
    mShim.describe(new ComponentRef("same", CONTRACT));
  }

  private void assertDuplicateFails(ComponentRef ref, List<Path> named) throws Exception {
    assertEquals(1, mShim.discover(null).components().stream().filter(ref::equals).count());
    for (ComponentFailedException ex : List.of(assertThrows(ComponentFailedException.class, () -> mShim.describe(ref)),
      assertThrows(ComponentFailedException.class, () -> mShim.start(ref, null)))) {
      assertEquals(ref.componentId(), ex.componentId());
      for (Path p : named)
        assertTrue(ex.reason().contains(p.toString()), ex.reason());
    }
  }

  @Test
  void eo_d52_two_files_with_one_id_and_one_contract_are_listed_once_and_fail() throws Exception {
    Path one = write(mOne, "same", methods(""));
    Path two = write(mTwo, "same", methods(""));
    config(mOne, mTwo);
    assertDuplicateFails(new ComponentRef("same", CONTRACT), List.of(one, two));
    config(mTwo, mOne);
    assertDuplicateFails(new ComponentRef("same", CONTRACT), List.of(one, two));
  }

  @Test
  void eo_d52_three_files_are_all_named() throws Exception {
    Path one = write(mOne, "same", methods(""));
    Path two = Files.copy(one, mOne.resolve("b.yaml"));
    Path three = write(mTwo, "same", methods(""));
    config(mOne, mTwo);
    assertDuplicateFails(new ComponentRef("same", CONTRACT), List.of(one, two, three));
  }

  @Test
  void eo_d52_a_broken_first_file_is_named_too() throws Exception {
    Path broken = Files.writeString(mOne.resolve("a.yaml"), "componentId: same\ncontractId: " + CONTRACT + "\n",
      StandardCharsets.UTF_8);
    Path good = write(mOne, "same", methods(""));
    config(mOne);
    assertDuplicateFails(new ComponentRef("same", CONTRACT), List.of(broken, good));
  }

  @Test
  void eo_d52_the_same_id_with_another_contract_id_is_a_separate_ref() throws Exception {
    Path a = write(mOne, "same", methods(""));
    Path b = Files.writeString(mOne.resolve("z.yaml"), "componentId: same\ncontractId: com.diamondq.tengri.test.Other\n"
      + "binding:\n  program: {name: tool}\n" + methods(""), StandardCharsets.UTF_8);
    Path c = Files.copy(a, mTwo.resolve("same.yaml"));
    config(mOne, mTwo);
    assertEquals(2, mShim.discover(null).components().size());
    assertDuplicateFails(new ComponentRef("same", CONTRACT), List.of(a, c));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.Other")));
    assertTrue(ex.reason().contains(b.toString()) && ex.reason().contains(a.toString()), ex.reason());
  }

  @Test
  void jx_d13_a_yaml_file_with_no_descriptor_makes_discover_raise_and_names_the_file() throws Exception {
    write(mOne, "good", methods(""));
    Files.writeString(mOne.resolve("nothing.yaml"), "other: 1\n", StandardCharsets.UTF_8);
    config(mOne);
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("nothing.yaml"), ex.reason());
  }

  @Test
  void jx_d13_a_file_with_no_component_id_or_no_contract_id_makes_discover_raise() throws Exception {
    Path noId = Files.writeString(mOne.resolve("noid.yaml"), "contractId: " + CONTRACT + "\nbinding: {methods: {}}\n",
      StandardCharsets.UTF_8);
    config(mOne);
    assertTrue(assertThrows(DiscoverFailedException.class, () -> mShim.discover(null)).reason().contains("noid.yaml"));
    Files.delete(noId);
    Files.writeString(mOne.resolve("nocontract.yaml"), "componentId: n\nbinding: {methods: {}}\n", StandardCharsets.UTF_8);
    assertTrue(assertThrows(DiscoverFailedException.class, () -> mShim.discover(null)).reason().contains("nocontract.yaml"));
  }

  // ---- EO-D47 point 3: unreadable ----

  private static Tengri tengriWith(TengriListener listener) {
    return (Tengri) java.lang.reflect.Proxy.newProxyInstance(Tengri.class.getClassLoader(), new Class<?>[] {Tengri.class},
      (proxy, method, args) -> {
        if (method.getName().equals("listener")) return listener;
        throw new UnsupportedOperationException(method.getName());
      });
  }

  @Test
  void eo_d47_a_folder_that_cannot_be_read_goes_to_the_listener_and_is_read_again() throws Exception {
    write(mOne, "a", methods(""));
    write(mTwo, "b", methods(""));
    List<String> sources = new ArrayList<>();
    config(mOne, mTwo);
    mShim.attach(tengriWith(new TengriListener() {

      @Override
      public void unreadable(String source, Throwable error) {
        sources.add(source);
      }
    }));
    Path moved = mTemp.resolve("moved");
    Files.move(mTwo, moved);
    assertEquals(1, mShim.discover(null).components().size());
    assertEquals(1, sources.size());
    assertTrue(sources.get(0).endsWith("two"), sources.toString());
    Files.move(moved, mTwo);
    assertEquals(2, mShim.discover(null).components().size());
    assertEquals(1, sources.size());
  }

  @Test
  void eo_d47_an_unreadable_file_goes_to_the_listener_and_is_read_again() throws Exception {
    Path a = write(mOne, "a", methods(""));
    List<String> sources = new ArrayList<>();
    config(mOne);
    mShim.attach(tengriWith(new TengriListener() {

      @Override
      public void unreadable(String source, Throwable error) {
        sources.add(source);
      }
    }));
    try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(a, java.nio.file.StandardOpenOption.WRITE);
      java.nio.channels.FileLock lock = channel.tryLock()) {
      boolean blocked;
      try (java.io.InputStream in = Files.newInputStream(a)) {
        in.read();
        blocked = false;
      }
      catch (IOException ex) {
        blocked = true;
      }
      org.junit.jupiter.api.Assumptions.assumeTrue(blocked, "this platform lets a locked file be read");
      assertTrue(mShim.discover(null).components().isEmpty());
      assertEquals(1, sources.size());
      assertTrue(sources.get(0).endsWith("a.yaml"), sources.toString());
    }
    assertEquals(1, mShim.discover(null).components().size());
  }
}
