package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentNotFoundException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
import com.diamondq.tengri.shim.ShimNotConfiguredException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JX-D1 and EX-D1: the component files, the folders and discovery of the process shim.
 */
class ProcessShimTest {

  @TempDir
  Path mTemp;

  private Path mOne;

  private Path mTwo;

  private final ProcessShim mShim = new ProcessShim();

  @BeforeEach
  void setUp() throws IOException {
    mOne = Files.createDirectory(mTemp.resolve("one"));
    mTwo = Files.createDirectory(mTemp.resolve("two"));
  }

  // ---- helpers ----

  private static String file(String id, String contractId, String capabilities) {
    return "componentId: " + id + "\ncontractId: " + contractId + "\n" + (capabilities == null ? "" : "capabilities: "
      + capabilities + "\n") + "binding:\n  methods: {}\n";
  }

  private static Path write(Path folder, String name, String content) throws IOException {
    Path p = folder.resolve(name);
    Files.writeString(p, content, StandardCharsets.UTF_8);
    return p;
  }

  private void config(Path... folders) throws ConfigInvalidException {
    StringBuilder sb = new StringBuilder();
    for (Path f : folders)
      sb.append(f).append('\n');
    mShim.configShim(new ShimConfig(Map.of(ProcessShim.ENTRY_FOLDERS, sb.toString())));
  }

  private static List<String> ids(List<ComponentRef> refs) {
    return refs.stream().map(r -> r.componentId() + ":" + r.contractId()).sorted().toList();
  }

  // ---- JX-D1: the folders entry ----

  @Test
  void jx_d1_describeShim_has_one_required_texts_entry() {
    List<ConfigEntryDescription> entries = mShim.describeShim().entries();
    assertEquals(1, entries.size());
    ConfigEntryDescription e = entries.get(0);
    assertEquals("folders", e.name());
    assertEquals(ConfigEntryKind.texts, e.kind());
    assertTrue(e.required());
    assertFalse(e.secret());
  }

  @Test
  void jx_d1_configShim_refuses_missing_empty_and_non_folder_entries() throws IOException {
    ConfigInvalidException missing = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of())));
    assertEquals("folders", missing.entry());
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", " \n \n"))));
    assertThrows(ConfigInvalidException.class, () -> mShim.configShim(null));
    Path plain = write(mOne, "plain.txt", "x");
    ConfigInvalidException notFolder = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", mOne + "\n" + plain))));
    assertEquals("folders", notFolder.entry());
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", mTemp.resolve("absent").toString()))));
  }

  @Test
  void jx_d1_every_operation_but_the_config_needs_configShim() {
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.B")));
    assertThrows(ShimNotConfiguredException.class, mShim::running);
  }

  @Test
  void jx_d1_a_failed_configShim_keeps_the_old_folders() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", mTemp.resolve("absent").toString()))));
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  // ---- JX-D1: discovery ----

  @Test
  void jx_d1_one_file_is_one_component_with_its_capability_values() throws Exception {
    write(mOne, "kokoro.yaml", file("kokoro", "com.diamondq.tengri.test.TextToSpeech", "{streaming: false, quality: 3, voice: af, tags: [a, b]}"));
    config(mOne);
    DiscoverResult result = mShim.discover(null);
    assertTrue(result.full());
    assertEquals(List.of("kokoro:com.diamondq.tengri.test.TextToSpeech"), ids(result.components()));
    assertTrue(result.removed().isEmpty());
    ComponentDescription d = mShim.describe(new ComponentRef("kokoro", "com.diamondq.tengri.test.TextToSpeech"));
    assertEquals(new CapabilityValue(Boolean.FALSE, null, null, null), d.capabilities().get("streaming"));
    assertEquals(new CapabilityValue(null, 3L, null, null), d.capabilities().get("quality"));
    assertEquals(new CapabilityValue(null, null, "af", null), d.capabilities().get("voice"));
    assertEquals(new CapabilityValue(null, null, null, List.of("a", "b")), d.capabilities().get("tags"));
    assertEquals(4, d.capabilities().size());
  }

  @Test
  void jx_d1_a_component_with_no_capabilities_has_none() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertTrue(mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Greeter")).capabilities().isEmpty());
  }

  @Test
  void jx_d1_several_files_in_several_folders() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "b.yaml", file("b", "com.diamondq.tengri.test.Namer", null));
    write(mTwo, "c.yaml", file("c", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "ignored.txt", file("x", "com.diamondq.tengri.test.Greeter", null));
    Path sub = Files.createDirectory(mOne.resolve("sub"));
    write(sub, "deep.yaml", file("deep", "com.diamondq.tengri.test.Greeter", null));
    config(mOne, mTwo);
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter", "b:com.diamondq.tengri.test.Namer", "c:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  @Test
  void jh_d46_a_file_with_a_short_contract_id_is_skipped() throws Exception {
    write(mOne, "good.yaml", file("good", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "short.yaml", file("short", "Greeter", null));
    config(mOne);
    assertEquals(List.of("good:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  @Test
  void jx_d1_a_malformed_file_is_skipped_and_the_others_stay() throws Exception {
    write(mOne, "good.yaml", file("good", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "notyaml.yaml", "a: [unclosed\n");
    write(mOne, "list.yaml", "- a\n- b\n");
    write(mOne, "noid.yaml", "contractId: com.diamondq.tengri.test.Greeter\nbinding: {}\n");
    write(mOne, "nointerface.yaml", "componentId: n\nbinding: {}\n");
    write(mOne, "nobinding.yaml", "componentId: nb\ncontractId: com.diamondq.tengri.test.Greeter\n");
    write(mOne, "badid.yaml", file("bad id", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "badcap.yaml", file("badcap", "com.diamondq.tengri.test.Greeter", "{ratio: 1.5}"));
    write(mOne, "badlist.yaml", file("badlist", "com.diamondq.tengri.test.Greeter", "{tags: [1, 2]}"));
    write(mOne, "capsnotmap.yaml", file("capsnotmap", "com.diamondq.tengri.test.Greeter", "[a]"));
    write(mOne, "dup.yaml", "componentId: d\ncomponentId: e\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {}\n");
    write(mOne, "empty.yaml", "");
    config(mOne);
    assertEquals(List.of("good:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  @Test
  void jx_d1_two_files_with_one_id_the_first_folder_wins() throws Exception {
    write(mOne, "a.yaml", file("same", "com.diamondq.tengri.test.First", null));
    write(mTwo, "a.yaml", file("same", "com.diamondq.tengri.test.Second", null));
    config(mOne, mTwo);
    assertEquals(List.of("same:com.diamondq.tengri.test.First"), ids(mShim.discover(null).components()));
    config(mTwo, mOne);
    assertEquals(List.of("same:com.diamondq.tengri.test.Second"), ids(mShim.discover(null).components()));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.First")));
  }

  @Test
  void jx_d1_two_files_with_one_id_in_one_folder_the_first_file_name_wins() throws Exception {
    write(mOne, "b.yaml", file("same", "FromB", null));
    write(mOne, "a.yaml", file("same", "com.diamondq.tengri.test.FromA", null));
    config(mOne);
    assertEquals(List.of("same:com.diamondq.tengri.test.FromA"), ids(mShim.discover(null).components()));
  }

  @Test
  void jx_d1_describe_of_an_unknown_component_or_contract_fails() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("zzz", "com.diamondq.tengri.test.Greeter")));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Other")));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(null));
  }

  // ---- JX-D1: the seed ----

  @Test
  void jx_d1_a_scan_with_a_seed_gives_only_the_changes() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "b.yaml", file("b", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    DiscoverResult first = mShim.discover(null);
    DiscoverResult same = mShim.discover(first.seed());
    assertFalse(same.full());
    assertTrue(same.components().isEmpty());
    assertTrue(same.removed().isEmpty());
    assertEquals(first.seed(), same.seed());
    assertTrue(Files.exists(a));
  }

  @Test
  void jx_d1_a_stale_or_unknown_seed_gives_a_full_result() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    for (String seed : new String[] {"garbage", "tengri-process-seed-1\nX\tq", "tengri-process-seed-1\nP\ta\tb", "\n"}) {
      DiscoverResult r = mShim.discover(seed);
      assertTrue(r.full(), seed);
      assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.components()));
    }
    assertTrue(mShim.discover("").full());
  }

  @Test
  void jx_d1_a_changed_a_removed_and_an_added_file() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", "{v: 1}"));
    Path b = write(mOne, "b.yaml", file("b", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "c.yaml", file("c", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();

    // changed: the same size, a new modification time
    Files.setLastModifiedTime(a, FileTime.fromMillis(Files.getLastModifiedTime(a).toMillis() + 5000));
    // removed
    Files.delete(b);
    // added
    write(mOne, "d.yaml", file("d", "com.diamondq.tengri.test.Greeter", null));

    DiscoverResult r = mShim.discover(seed);
    assertFalse(r.full());
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter", "d:com.diamondq.tengri.test.Greeter"), ids(r.components()));
    assertEquals(List.of("b:com.diamondq.tengri.test.Greeter"), ids(r.removed()));

    // the next scan with the new seed has no more changes
    DiscoverResult next = mShim.discover(r.seed());
    assertTrue(next.components().isEmpty());
    assertTrue(next.removed().isEmpty());
  }

  @Test
  void jx_d1_a_changed_contract_id_removes_the_old_component_and_adds_the_new() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, file("a", "com.diamondq.tengri.test.Namer", null));
    DiscoverResult r = mShim.discover(seed);
    assertEquals(List.of("a:com.diamondq.tengri.test.Namer"), ids(r.components()));
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.removed()));
  }

  @Test
  void jx_d1_a_file_that_becomes_malformed_is_removed() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, "not: [valid");
    DiscoverResult r = mShim.discover(seed);
    assertTrue(r.components().isEmpty());
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.removed()));
  }

  @Test
  void jx_d1_a_folder_added_and_removed_by_a_later_configShim() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    write(mTwo, "c.yaml", file("c", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();

    config(mOne, mTwo);
    DiscoverResult added = mShim.discover(seed);
    assertFalse(added.full());
    assertEquals(List.of("c:com.diamondq.tengri.test.Greeter"), ids(added.components()));
    assertTrue(added.removed().isEmpty());

    config(mTwo);
    DiscoverResult dropped = mShim.discover(added.seed());
    assertFalse(dropped.full());
    assertTrue(dropped.components().isEmpty());
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(dropped.removed()));
  }

  @Test
  void jx_d1_a_component_whose_winning_file_goes_away_is_taken_over_by_the_other_file() throws Exception {
    Path first = write(mOne, "a.yaml", file("same", "com.diamondq.tengri.test.Greeter", null));
    write(mTwo, "a.yaml", file("same", "com.diamondq.tengri.test.Greeter", "{from: two}"));
    config(mOne, mTwo);
    String seed = mShim.discover(null).seed();
    Files.delete(first);
    DiscoverResult r = mShim.discover(seed);
    assertEquals(List.of("same:com.diamondq.tengri.test.Greeter"), ids(r.components()));
    assertTrue(r.removed().isEmpty());
    assertEquals(new CapabilityValue(null, null, "two", null),
      mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.Greeter")).capabilities().get("from"));
  }

  // ---- EX-D1: the component file ----

  @Test
  void ex_d1_the_file_holds_the_descriptor_and_a_methods_binding() throws Exception {
    write(mOne, "tts.yaml", String.join("\n", "componentId: tts", "contractId: com.diamondq.tengri.test.TextToSpeech",
      "capabilities: {streaming: false}", "binding:", "  program: {name: piper, config: piperProgram}", "  methods:",
      "    synthesize:", "      args: [--text, '{text}']", "      result: {encoding: bytes}", ""));
    config(mOne);
    ComponentDescription d = mShim.describe(new ComponentRef("tts", "com.diamondq.tengri.test.TextToSpeech"));
    assertEquals(new CapabilityValue(Boolean.FALSE, null, null, null), d.capabilities().get("streaming"));
  }

  @Test
  void ex_d1_the_file_holds_the_descriptor_and_a_service_binding() throws Exception {
    write(mOne, "web.yaml", String.join("\n", "componentId: web", "contractId: com.diamondq.tengri.service.Service", "binding:",
      "  program: {name: docker, config: dockerProgram}", "  service:", "    launch: {args: [run, img]}",
      "    exports: {baseUrl: 'http://127.0.0.1:{port}'}", ""));
    config(mOne);
    assertEquals(List.of("web:com.diamondq.tengri.service.Service"), ids(mShim.discover(null).components()));
  }

  @Test
  void ex_d1_a_file_with_neither_methods_nor_service_is_not_a_component() throws Exception {
    write(mOne, "a.yaml", "componentId: a\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {program: {name: x, config: y}}\n");
    write(mOne, "b.yaml", "componentId: b\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {methods: text}\n");
    write(mOne, "c.yaml", "componentId: c\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {}\n");
    write(mOne, "good.yaml", file("good", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertEquals(List.of("good:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  @Test
  void jx_d5_a_file_with_both_methods_and_service_is_skipped() throws Exception {
    write(mOne, "both.yaml", "componentId: both\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {methods: {}, service: {}}\n");
    write(mOne, "good.yaml", file("good", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertEquals(List.of("good:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("both", "com.diamondq.tengri.test.Greeter")));
  }

  @Test
  void jx_d5_a_file_with_both_keys_where_one_is_not_a_map_is_skipped() throws Exception {
    write(mOne, "both.yaml", "componentId: both\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {methods: {}, service: text}\n");
    config(mOne);
    assertTrue(mShim.discover(null).components().isEmpty());
  }

  @Test
  void jx_d5_a_file_that_gains_the_second_key_is_removed() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, "componentId: a\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {methods: {}, service: {}}\n");
    DiscoverResult r = mShim.discover(seed);
    assertTrue(r.components().isEmpty());
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.removed()));
  }

  @Test
  void ex_d1_a_file_without_the_binding_is_not_a_component() throws Exception {
    write(mOne, "a.yaml", "componentId: a\ncontractId: com.diamondq.tengri.test.Greeter\n");
    write(mOne, "b.yaml", "componentId: b\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: text\n");
    config(mOne);
    assertTrue(mShim.discover(null).components().isEmpty());
  }

  @Test
  void ex_d1_the_component_id_is_the_one_in_the_file() throws Exception {
    write(mOne, "other-name.yaml", file("the-id", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertEquals(List.of("the-id:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }
}
