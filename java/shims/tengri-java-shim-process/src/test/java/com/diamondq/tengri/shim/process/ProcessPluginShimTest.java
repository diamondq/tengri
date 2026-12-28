package com.diamondq.tengri.shim.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.DiscoverResult;
import com.diamondq.tengri.shim.PluginDescription;
import com.diamondq.tengri.shim.PluginNotFoundException;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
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
 * JX-D1 and EX-D1: the plugin files, the folders and discovery of the process shim.
 */
class ProcessPluginShimTest {

  @TempDir
  Path mTemp;

  private Path mOne;

  private Path mTwo;

  private final ProcessPluginShim mShim = new ProcessPluginShim();

  @BeforeEach
  void setUp() throws IOException {
    mOne = Files.createDirectory(mTemp.resolve("one"));
    mTwo = Files.createDirectory(mTemp.resolve("two"));
  }

  // ---- helpers ----

  private static String file(String id, String interfaceId, String capabilities) {
    return "pluginId: " + id + "\ninterfaceId: " + interfaceId + "\n" + (capabilities == null ? "" : "capabilities: "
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
    mShim.configShim(new PluginShimConfig(Map.of(ProcessPluginShim.ENTRY_FOLDERS, sb.toString())));
  }

  private static List<String> ids(List<PluginRef> refs) {
    return refs.stream().map(r -> r.pluginId() + ":" + r.interfaceId()).sorted().toList();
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
      () -> mShim.configShim(new PluginShimConfig(Map.of())));
    assertEquals("folders", missing.entry());
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new PluginShimConfig(Map.of("folders", " \n \n"))));
    assertThrows(ConfigInvalidException.class, () -> mShim.configShim(null));
    Path plain = write(mOne, "plain.txt", "x");
    ConfigInvalidException notFolder = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new PluginShimConfig(Map.of("folders", mOne + "\n" + plain))));
    assertEquals("folders", notFolder.entry());
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new PluginShimConfig(Map.of("folders", mTemp.resolve("absent").toString()))));
  }

  @Test
  void jx_d1_every_operation_but_the_config_needs_configShim() {
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.describe(new PluginRef("a", "B")));
    assertThrows(ShimNotConfiguredException.class, mShim::running);
  }

  @Test
  void jx_d1_a_failed_configShim_keeps_the_old_folders() throws Exception {
    write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new PluginShimConfig(Map.of("folders", mTemp.resolve("absent").toString()))));
    assertEquals(List.of("a:Greeter"), ids(mShim.discover(null).plugins()));
  }

  // ---- JX-D1: discovery ----

  @Test
  void jx_d1_one_file_is_one_plugin_with_its_capability_values() throws Exception {
    write(mOne, "kokoro.yaml", file("kokoro", "TextToSpeech", "{streaming: false, quality: 3, voice: af, tags: [a, b]}"));
    config(mOne);
    DiscoverResult result = mShim.discover(null);
    assertTrue(result.full());
    assertEquals(List.of("kokoro:TextToSpeech"), ids(result.plugins()));
    assertTrue(result.removed().isEmpty());
    PluginDescription d = mShim.describe(new PluginRef("kokoro", "TextToSpeech"));
    assertEquals(new CapabilityValue(Boolean.FALSE, null, null, null), d.capabilities().get("streaming"));
    assertEquals(new CapabilityValue(null, 3L, null, null), d.capabilities().get("quality"));
    assertEquals(new CapabilityValue(null, null, "af", null), d.capabilities().get("voice"));
    assertEquals(new CapabilityValue(null, null, null, List.of("a", "b")), d.capabilities().get("tags"));
    assertEquals(4, d.capabilities().size());
  }

  @Test
  void jx_d1_a_plugin_with_no_capabilities_has_none() throws Exception {
    write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    assertTrue(mShim.describe(new PluginRef("a", "Greeter")).capabilities().isEmpty());
  }

  @Test
  void jx_d1_several_files_in_several_folders() throws Exception {
    write(mOne, "a.yaml", file("a", "Greeter", null));
    write(mOne, "b.yaml", file("b", "Namer", null));
    write(mTwo, "c.yaml", file("c", "Greeter", null));
    write(mOne, "ignored.txt", file("x", "Greeter", null));
    Path sub = Files.createDirectory(mOne.resolve("sub"));
    write(sub, "deep.yaml", file("deep", "Greeter", null));
    config(mOne, mTwo);
    assertEquals(List.of("a:Greeter", "b:Namer", "c:Greeter"), ids(mShim.discover(null).plugins()));
  }

  @Test
  void jx_d1_a_malformed_file_is_skipped_and_the_others_stay() throws Exception {
    write(mOne, "good.yaml", file("good", "Greeter", null));
    write(mOne, "notyaml.yaml", "a: [unclosed\n");
    write(mOne, "list.yaml", "- a\n- b\n");
    write(mOne, "noid.yaml", "interfaceId: Greeter\nbinding: {}\n");
    write(mOne, "nointerface.yaml", "pluginId: n\nbinding: {}\n");
    write(mOne, "nobinding.yaml", "pluginId: nb\ninterfaceId: Greeter\n");
    write(mOne, "badid.yaml", file("bad id", "Greeter", null));
    write(mOne, "badcap.yaml", file("badcap", "Greeter", "{ratio: 1.5}"));
    write(mOne, "badlist.yaml", file("badlist", "Greeter", "{tags: [1, 2]}"));
    write(mOne, "capsnotmap.yaml", file("capsnotmap", "Greeter", "[a]"));
    write(mOne, "dup.yaml", "pluginId: d\npluginId: e\ninterfaceId: Greeter\nbinding: {}\n");
    write(mOne, "empty.yaml", "");
    config(mOne);
    assertEquals(List.of("good:Greeter"), ids(mShim.discover(null).plugins()));
  }

  @Test
  void jx_d1_two_files_with_one_id_the_first_folder_wins() throws Exception {
    write(mOne, "a.yaml", file("same", "First", null));
    write(mTwo, "a.yaml", file("same", "Second", null));
    config(mOne, mTwo);
    assertEquals(List.of("same:First"), ids(mShim.discover(null).plugins()));
    config(mTwo, mOne);
    assertEquals(List.of("same:Second"), ids(mShim.discover(null).plugins()));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(new PluginRef("same", "First")));
  }

  @Test
  void jx_d1_two_files_with_one_id_in_one_folder_the_first_file_name_wins() throws Exception {
    write(mOne, "b.yaml", file("same", "FromB", null));
    write(mOne, "a.yaml", file("same", "FromA", null));
    config(mOne);
    assertEquals(List.of("same:FromA"), ids(mShim.discover(null).plugins()));
  }

  @Test
  void jx_d1_describe_of_an_unknown_plugin_or_interface_fails() throws Exception {
    write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(new PluginRef("zzz", "Greeter")));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(new PluginRef("a", "Other")));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(null));
  }

  // ---- JX-D1: the seed ----

  @Test
  void jx_d1_a_scan_with_a_seed_gives_only_the_changes() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "Greeter", null));
    write(mOne, "b.yaml", file("b", "Greeter", null));
    config(mOne);
    DiscoverResult first = mShim.discover(null);
    DiscoverResult same = mShim.discover(first.seed());
    assertFalse(same.full());
    assertTrue(same.plugins().isEmpty());
    assertTrue(same.removed().isEmpty());
    assertEquals(first.seed(), same.seed());
    assertTrue(Files.exists(a));
  }

  @Test
  void jx_d1_a_stale_or_unknown_seed_gives_a_full_result() throws Exception {
    write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    for (String seed : new String[] {"garbage", "tengri-process-seed-1\nX\tq", "tengri-process-seed-1\nP\ta\tb", "\n"}) {
      DiscoverResult r = mShim.discover(seed);
      assertTrue(r.full(), seed);
      assertEquals(List.of("a:Greeter"), ids(r.plugins()));
    }
    assertTrue(mShim.discover("").full());
  }

  @Test
  void jx_d1_a_changed_a_removed_and_an_added_file() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "Greeter", "{v: 1}"));
    Path b = write(mOne, "b.yaml", file("b", "Greeter", null));
    write(mOne, "c.yaml", file("c", "Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();

    // changed: the same size, a new modification time
    Files.setLastModifiedTime(a, FileTime.fromMillis(Files.getLastModifiedTime(a).toMillis() + 5000));
    // removed
    Files.delete(b);
    // added
    write(mOne, "d.yaml", file("d", "Greeter", null));

    DiscoverResult r = mShim.discover(seed);
    assertFalse(r.full());
    assertEquals(List.of("a:Greeter", "d:Greeter"), ids(r.plugins()));
    assertEquals(List.of("b:Greeter"), ids(r.removed()));

    // the next scan with the new seed has no more changes
    DiscoverResult next = mShim.discover(r.seed());
    assertTrue(next.plugins().isEmpty());
    assertTrue(next.removed().isEmpty());
  }

  @Test
  void jx_d1_a_changed_interface_id_removes_the_old_plugin_and_adds_the_new() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, file("a", "Namer", null));
    DiscoverResult r = mShim.discover(seed);
    assertEquals(List.of("a:Namer"), ids(r.plugins()));
    assertEquals(List.of("a:Greeter"), ids(r.removed()));
  }

  @Test
  void jx_d1_a_file_that_becomes_malformed_is_removed() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, "not: [valid");
    DiscoverResult r = mShim.discover(seed);
    assertTrue(r.plugins().isEmpty());
    assertEquals(List.of("a:Greeter"), ids(r.removed()));
  }

  @Test
  void jx_d1_a_folder_added_and_removed_by_a_later_configShim() throws Exception {
    write(mOne, "a.yaml", file("a", "Greeter", null));
    write(mTwo, "c.yaml", file("c", "Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();

    config(mOne, mTwo);
    DiscoverResult added = mShim.discover(seed);
    assertFalse(added.full());
    assertEquals(List.of("c:Greeter"), ids(added.plugins()));
    assertTrue(added.removed().isEmpty());

    config(mTwo);
    DiscoverResult dropped = mShim.discover(added.seed());
    assertFalse(dropped.full());
    assertTrue(dropped.plugins().isEmpty());
    assertEquals(List.of("a:Greeter"), ids(dropped.removed()));
  }

  @Test
  void jx_d1_a_plugin_whose_winning_file_goes_away_is_taken_over_by_the_other_file() throws Exception {
    Path first = write(mOne, "a.yaml", file("same", "Greeter", null));
    write(mTwo, "a.yaml", file("same", "Greeter", "{from: two}"));
    config(mOne, mTwo);
    String seed = mShim.discover(null).seed();
    Files.delete(first);
    DiscoverResult r = mShim.discover(seed);
    assertEquals(List.of("same:Greeter"), ids(r.plugins()));
    assertTrue(r.removed().isEmpty());
    assertEquals(new CapabilityValue(null, null, "two", null),
      mShim.describe(new PluginRef("same", "Greeter")).capabilities().get("from"));
  }

  // ---- EX-D1: the plugin file ----

  @Test
  void ex_d1_the_file_holds_the_descriptor_and_a_methods_binding() throws Exception {
    write(mOne, "tts.yaml", String.join("\n", "pluginId: tts", "interfaceId: TextToSpeech",
      "capabilities: {streaming: false}", "binding:", "  program: {name: piper, config: piperProgram}", "  methods:",
      "    synthesize:", "      args: [--text, '{text}']", "      result: {encoding: bytes}", ""));
    config(mOne);
    PluginDescription d = mShim.describe(new PluginRef("tts", "TextToSpeech"));
    assertEquals(new CapabilityValue(Boolean.FALSE, null, null, null), d.capabilities().get("streaming"));
  }

  @Test
  void ex_d1_the_file_holds_the_descriptor_and_a_service_binding() throws Exception {
    write(mOne, "web.yaml", String.join("\n", "pluginId: web", "interfaceId: Service", "binding:",
      "  program: {name: docker, config: dockerProgram}", "  service:", "    launch: {args: [run, img]}",
      "    exports: {baseUrl: 'http://127.0.0.1:{port}'}", ""));
    config(mOne);
    assertEquals(List.of("web:Service"), ids(mShim.discover(null).plugins()));
  }

  @Test
  void ex_d1_a_file_with_neither_methods_nor_service_is_not_a_plugin() throws Exception {
    write(mOne, "a.yaml", "pluginId: a\ninterfaceId: Greeter\nbinding: {program: {name: x, config: y}}\n");
    write(mOne, "b.yaml", "pluginId: b\ninterfaceId: Greeter\nbinding: {methods: text}\n");
    write(mOne, "c.yaml", "pluginId: c\ninterfaceId: Greeter\nbinding: {}\n");
    write(mOne, "good.yaml", file("good", "Greeter", null));
    config(mOne);
    assertEquals(List.of("good:Greeter"), ids(mShim.discover(null).plugins()));
  }

  @Test
  void jx_d5_a_file_with_both_methods_and_service_is_skipped() throws Exception {
    write(mOne, "both.yaml", "pluginId: both\ninterfaceId: Greeter\nbinding: {methods: {}, service: {}}\n");
    write(mOne, "good.yaml", file("good", "Greeter", null));
    config(mOne);
    assertEquals(List.of("good:Greeter"), ids(mShim.discover(null).plugins()));
    assertThrows(PluginNotFoundException.class, () -> mShim.describe(new PluginRef("both", "Greeter")));
  }

  @Test
  void jx_d5_a_file_with_both_keys_where_one_is_not_a_map_is_skipped() throws Exception {
    write(mOne, "both.yaml", "pluginId: both\ninterfaceId: Greeter\nbinding: {methods: {}, service: text}\n");
    config(mOne);
    assertTrue(mShim.discover(null).plugins().isEmpty());
  }

  @Test
  void jx_d5_a_file_that_gains_the_second_key_is_removed() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, "pluginId: a\ninterfaceId: Greeter\nbinding: {methods: {}, service: {}}\n");
    DiscoverResult r = mShim.discover(seed);
    assertTrue(r.plugins().isEmpty());
    assertEquals(List.of("a:Greeter"), ids(r.removed()));
  }

  @Test
  void ex_d1_a_file_without_the_binding_is_not_a_plugin() throws Exception {
    write(mOne, "a.yaml", "pluginId: a\ninterfaceId: Greeter\n");
    write(mOne, "b.yaml", "pluginId: b\ninterfaceId: Greeter\nbinding: text\n");
    config(mOne);
    assertTrue(mShim.discover(null).plugins().isEmpty());
  }

  @Test
  void ex_d1_the_plugin_id_is_the_one_in_the_file() throws Exception {
    write(mOne, "other-name.yaml", file("the-id", "Greeter", null));
    config(mOne);
    assertEquals(List.of("the-id:Greeter"), ids(mShim.discover(null).plugins()));
  }
}
