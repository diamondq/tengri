package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriListener;
import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.DiscoverFailedException;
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
 * JP-D1 and EH-D1: the component files, the folders and discovery of the HTTP shim.
 */
class HttpShimTest {

  @TempDir
  Path mTemp;

  private Path mOne;

  private Path mTwo;

  private final HttpShim mShim = new HttpShim();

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

  /** The path with forward slashes, the way a folder is written on every system (JP-D18). */
  private static String fwd(Path p) {
    return p.toString().replace('\\', '/');
  }

  private void config(Path... folders) throws ConfigInvalidException {
    StringBuilder sb = new StringBuilder();
    for (Path f : folders)
      sb.append(fwd(f)).append('\n');
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, sb.toString())));
  }

  private static List<String> ids(List<ComponentRef> refs) {
    return refs.stream().map(r -> r.componentId() + ":" + r.contractId()).sorted().toList();
  }

  // ---- JP-D1: the folders entry ----

  @Test
  void jp_d1_describeShim_has_one_required_texts_entry() {
    List<ConfigEntryDescription> entries = mShim.describeShim().entries();
    assertEquals(1, entries.size());
    ConfigEntryDescription e = entries.get(0);
    assertEquals("folders", e.name());
    assertEquals(ConfigEntryKind.texts, e.kind());
    assertTrue(e.required());
    assertFalse(e.secret());
  }

  @Test
  void jp_d1_configShim_refuses_missing_empty_and_non_folder_entries() throws IOException {
    ConfigInvalidException missing = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of())));
    assertEquals("folders", missing.entry());
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", " \n \n"))));
    assertThrows(ConfigInvalidException.class, () -> mShim.configShim(null));
    Path plain = write(mOne, "plain.txt", "x");
    ConfigInvalidException notFolder = assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", fwd(mOne) + "\n" + fwd(plain)))));
    assertEquals("folders", notFolder.entry());
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", fwd(mTemp.resolve("absent"))))));
  }

  @Test
  void jp_d1_every_operation_but_the_config_needs_configShim() {
    assertThrows(ShimNotConfiguredException.class, () -> mShim.discover(null));
    assertThrows(ShimNotConfiguredException.class, () -> mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.B")));
    assertThrows(ShimNotConfiguredException.class, mShim::running);
  }

  @Test
  void jp_d1_a_failed_configShim_keeps_the_old_folders() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertThrows(ConfigInvalidException.class,
      () -> mShim.configShim(new ShimConfig(Map.of("folders", fwd(mTemp.resolve("absent"))))));
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  // ---- JP-D1: discovery ----

  @Test
  void jp_d1_one_file_is_one_component_with_its_capability_values() throws Exception {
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
  void jp_d1_a_component_with_no_capabilities_has_none() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertTrue(mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Greeter")).capabilities().isEmpty());
  }

  @Test
  void jp_d1_several_files_in_several_folders() throws Exception {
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
  void jp_d19_a_broken_file_with_an_id_and_a_contract_is_a_failing_candidate() throws Exception {
    write(mOne, "good.yaml", file("good", "com.diamondq.tengri.test.Greeter", null));
    write(mOne, "nobinding.yaml", "componentId: nb\ncontractId: com.diamondq.tengri.test.Greeter\n");
    write(mOne, "badcap.yaml", file("badcap", "com.diamondq.tengri.test.Greeter", "{ratio: 1.5}"));
    write(mOne, "badlist.yaml", file("badlist", "com.diamondq.tengri.test.Greeter", "{tags: [1, 2]}"));
    write(mOne, "capsnotmap.yaml", file("capsnotmap", "com.diamondq.tengri.test.Greeter", "[a]"));
    config(mOne);
    assertEquals(List.of("badcap:com.diamondq.tengri.test.Greeter", "badlist:com.diamondq.tengri.test.Greeter",
      "capsnotmap:com.diamondq.tengri.test.Greeter", "good:com.diamondq.tengri.test.Greeter",
      "nb:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
    assertEquals("good", mShim.describe(new ComponentRef("good", "com.diamondq.tengri.test.Greeter")).component()
      .componentId());
    for (String id : List.of("nb", "badcap", "badlist", "capsnotmap")) {
      String file = id.equals("nb") ? "nobinding" : id;
      ComponentRef ref = new ComponentRef(id, "com.diamondq.tengri.test.Greeter");
      for (ComponentFailedException ex : new ComponentFailedException[] {assertThrows(ComponentFailedException.class,
        () -> mShim.describe(ref)), assertThrows(ComponentFailedException.class, () -> mShim.start(ref, new ComponentConfig(
          Map.of("baseUrl", "http://localhost:1"))))}) {
        assertEquals(id, ex.componentId());
        assertTrue(ex.reason().contains(file + ".yaml") && ex.reason().contains("'" + id + "'"), ex.reason());
      }
    }
  }

  @Test
  void jp_d19_a_file_with_no_component_id_or_no_contract_id_makes_discover_raise() throws Exception {
    config(mOne);
    String good = file("good", "com.diamondq.tengri.test.Greeter", null);
    write(mOne, "good.yaml", good);
    String[][] bad = {{"noid.yaml", "contractId: com.diamondq.tengri.test.Greeter\nbinding: {}\n"},
      {"nocontract.yaml", "componentId: n\nbinding: {}\n"}, {"badid.yaml", file("bad id", "com.diamondq.tengri.test.Greeter", null)},
      {"shortcontract.yaml", file("short", "Greeter", null)}, {"notyaml.yaml", "a: [unclosed\n"}, {"list.yaml", "- a\n- b\n"},
      {"dup.yaml", "componentId: d\ncomponentId: e\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {}\n"},
      {"empty.yaml", ""}, {"descriptorless.yaml", "other: value\n"}};
    for (String[] b : bad) {
      Path p = write(mOne, b[0], b[1]);
      DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null), b[0]);
      assertTrue(ex.reason().contains(b[0]), ex.reason());
      assertThrows(DiscoverFailedException.class, () -> mShim.discover("tengri-http-seed-1\n"), b[0]);
      Files.delete(p);
      assertEquals(List.of("good:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
    }
  }

  @Test
  void eo_d47_a_broken_file_is_listed_and_a_file_with_no_descriptor_raises() throws Exception {
    write(mOne, "broken.yaml", "componentId: broken\ncontractId: com.diamondq.tengri.test.Greeter\n");
    config(mOne);
    assertEquals(List.of("broken:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("broken", "com.diamondq.tengri.test.Greeter")));
    assertTrue(ex.reason().contains("broken.yaml") && ex.reason().contains("'broken'") && ex.reason().contains("binding"),
      ex.reason());
    write(mOne, "plain.yaml", "just: text\n");
    DiscoverFailedException raised = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(raised.reason().contains("plain.yaml"), raised.reason());
  }

  @Test
  void jp_d19_a_file_with_text_that_is_not_utf8_makes_discover_raise() throws Exception {
    config(mOne);
    Files.write(mOne.resolve("bytes.yaml"), new byte[] {(byte) 0xC3, (byte) 0x28, (byte) 0xFF});
    DiscoverFailedException ex = assertThrows(DiscoverFailedException.class, () -> mShim.discover(null));
    assertTrue(ex.reason().contains("bytes.yaml"), ex.reason());
  }

  @Test
  void jp_d19_two_files_with_one_id_and_two_contracts_the_loser_is_a_failing_candidate() throws Exception {
    write(mOne, "a.yaml", file("same", "com.diamondq.tengri.test.First", null));
    write(mTwo, "a.yaml", file("same", "com.diamondq.tengri.test.Second", null));
    config(mOne, mTwo);
    assertEquals(List.of("same:com.diamondq.tengri.test.First", "same:com.diamondq.tengri.test.Second"),
      ids(mShim.discover(null).components()));
    assertEquals("same", mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.First")).component().componentId());
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.Second")));
    assertTrue(ex.reason().contains(mTwo.resolve("a.yaml").toString()) && ex.reason().contains(mOne.resolve("a.yaml").toString()),
      ex.reason());
    assertThrows(ComponentFailedException.class, () -> mShim.start(new ComponentRef("same", "com.diamondq.tengri.test.Second"),
      new ComponentConfig(Map.of("baseUrl", "http://localhost:1"))));
    config(mTwo, mOne);
    assertEquals("same", mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.Second")).component().componentId());
    assertThrows(ComponentFailedException.class, () -> mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.First")));
  }

  private static final String GREETER = "com.diamondq.tengri.test.Greeter";

  private void assertDuplicateFails(ComponentRef ref, List<Path> named) throws Exception {
    assertEquals(1, ids(mShim.discover(null).components()).stream().filter(i -> i.equals(ref.componentId() + ":" + ref.contractId()))
      .count());
    for (ComponentFailedException ex : new ComponentFailedException[] {assertThrows(ComponentFailedException.class,
      () -> mShim.describe(ref)), assertThrows(ComponentFailedException.class, () -> mShim.start(ref, new ComponentConfig(
        Map.of("baseUrl", "http://localhost:1"))))}) {
      assertEquals(ref.componentId(), ex.componentId());
      for (Path p : named)
        assertTrue(ex.reason().contains(p.toString()), ex.reason());
    }
  }

  @Test
  void eo_d52_two_files_with_one_id_and_one_contract_are_listed_once_and_fail() throws Exception {
    Path one = write(mOne, "a.yaml", file("same", GREETER, "{from: one}"));
    Path two = write(mTwo, "a.yaml", file("same", GREETER, "{from: two}"));
    config(mOne, mTwo);
    assertEquals(List.of("same:" + GREETER), ids(mShim.discover(null).components()));
    assertDuplicateFails(new ComponentRef("same", GREETER), List.of(one, two));
    // no file wins, whatever the order
    config(mTwo, mOne);
    assertDuplicateFails(new ComponentRef("same", GREETER), List.of(one, two));
  }

  @Test
  void eo_d52_two_files_in_one_folder_fail() throws Exception {
    Path b = write(mOne, "b.yaml", file("same", GREETER, "{from: b}"));
    Path a = write(mOne, "a.yaml", file("same", GREETER, "{from: a}"));
    config(mOne);
    assertEquals(List.of("same:" + GREETER), ids(mShim.discover(null).components()));
    assertDuplicateFails(new ComponentRef("same", GREETER), List.of(a, b));
  }

  @Test
  void eo_d52_three_files_are_all_named() throws Exception {
    Path a = write(mOne, "a.yaml", file("same", GREETER, null));
    Path b = write(mOne, "b.yaml", file("same", GREETER, null));
    Path c = write(mTwo, "c.yaml", file("same", GREETER, null));
    config(mOne, mTwo);
    assertDuplicateFails(new ComponentRef("same", GREETER), List.of(a, b, c));
  }

  @Test
  void eo_d52_a_broken_first_file_is_named_too() throws Exception {
    Path a = write(mOne, "a.yaml", "componentId: same\ncontractId: " + GREETER + "\n");
    Path b = write(mOne, "b.yaml", file("same", GREETER, null));
    config(mOne);
    assertEquals(List.of("same:" + GREETER), ids(mShim.discover(null).components()));
    assertDuplicateFails(new ComponentRef("same", GREETER), List.of(a, b));
  }

  @Test
  void eo_d52_the_same_id_with_another_contract_is_a_separate_ref() throws Exception {
    Path a = write(mOne, "a.yaml", file("same", GREETER, null));
    Path b = write(mOne, "b.yaml", file("same", "com.diamondq.tengri.test.Namer", null));
    write(mOne, "c.yaml", file("same", GREETER, null));
    config(mOne);
    assertEquals(List.of("same:" + GREETER, "same:com.diamondq.tengri.test.Namer"), ids(mShim.discover(null).components()));
    assertDuplicateFails(new ComponentRef("same", GREETER), List.of(a, mOne.resolve("c.yaml")));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("same", "com.diamondq.tengri.test.Namer")));
    assertTrue(ex.reason().contains(b.toString()) && ex.reason().contains(a.toString()), ex.reason());
  }

  @Test
  void jp_d19_an_unreadable_file_goes_to_the_listener_and_is_read_again() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    List<String> sources = new java.util.ArrayList<>();
    config(mOne);
    mShim.attach(tengriWith(new TengriListener() {

      @Override
      public void unreadable(String source, Throwable error) {
        sources.add(source);
      }
    }));
    // a lock that stops a read (Windows) or a file that is not readable (POSIX)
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
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }

  @Test
  void jp_d19_a_folder_that_cannot_be_read_goes_to_the_listener_and_is_read_again() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    write(mTwo, "b.yaml", file("b", "com.diamondq.tengri.test.Greeter", null));
    List<String> sources = new java.util.ArrayList<>();
    config(mOne, mTwo);
    mShim.attach(tengriWith(new TengriListener() {

      @Override
      public void unreadable(String source, Throwable error) {
        sources.add(source);
      }
    }));
    // the folder goes away between configShim and the scan, as one that is being replaced does
    Path moved = mTemp.resolve("moved");
    Files.move(mTwo, moved);
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
    assertEquals(1, sources.size());
    assertTrue(sources.get(0).endsWith("two"), sources.toString());
    Files.move(moved, mTwo);
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter", "b:com.diamondq.tengri.test.Greeter"),
      ids(mShim.discover(null).components()));
    assertEquals(1, sources.size());
  }

  private static Tengri tengriWith(TengriListener listener) {
    return (Tengri) java.lang.reflect.Proxy.newProxyInstance(Tengri.class.getClassLoader(), new Class<?>[] {Tengri.class},
      (proxy, method, args) -> {
        if (method.getName().equals("listener")) return listener;
        throw new UnsupportedOperationException(method.getName());
      });
  }

  @Test
  void jp_d1_describe_of_an_unknown_component_or_contract_fails() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("zzz", "com.diamondq.tengri.test.Greeter")));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Other")));
    assertThrows(ComponentNotFoundException.class, () -> mShim.describe(null));
  }

  // ---- JP-D1: the seed ----

  @Test
  void jp_d1_a_scan_with_a_seed_gives_only_the_changes() throws Exception {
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
  void jp_d1_a_stale_or_unknown_seed_gives_a_full_result() throws Exception {
    write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    for (String seed : new String[] {"garbage", "tengri-http-seed-1\nX\tq", "tengri-http-seed-1\nP\ta\tb", "\n"}) {
      DiscoverResult r = mShim.discover(seed);
      assertTrue(r.full(), seed);
      assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.components()));
    }
    assertTrue(mShim.discover("").full());
  }

  @Test
  void jp_d1_a_changed_a_removed_and_an_added_file() throws Exception {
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
  void jp_d1_a_changed_contract_id_removes_the_old_component_and_adds_the_new() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, file("a", "com.diamondq.tengri.test.Namer", null));
    DiscoverResult r = mShim.discover(seed);
    assertEquals(List.of("a:com.diamondq.tengri.test.Namer"), ids(r.components()));
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.removed()));
  }

  @Test
  void jp_d19_a_file_that_becomes_broken_is_listed_again_and_one_that_loses_its_id_makes_discover_raise() throws Exception {
    Path a = write(mOne, "a.yaml", file("a", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    String seed = mShim.discover(null).seed();
    Files.writeString(a, "componentId: a\ncontractId: com.diamondq.tengri.test.Greeter\n");
    DiscoverResult r = mShim.discover(seed);
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter"), ids(r.components()));
    assertTrue(r.removed().isEmpty());
    assertThrows(ComponentFailedException.class, () -> mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Greeter")));
    Files.writeString(a, "not: [valid");
    assertThrows(DiscoverFailedException.class, () -> mShim.discover(r.seed()));
  }

  @Test
  void jp_d1_a_folder_added_and_removed_by_a_later_configShim() throws Exception {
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
  void jp_d1_a_component_whose_winning_file_goes_away_is_taken_over_by_the_other_file() throws Exception {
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

  // ---- EH-D1: the component file ----

  @Test
  void eh_d1_the_file_holds_the_descriptor_and_the_binding() throws Exception {
    write(mOne, "kokoro-tts.yaml", String.join("\n", "componentId: kokoro-tts", "contractId: com.diamondq.tengri.test.TextToSpeech",
      "capabilities: {streaming: false}", "binding:", "  health: {request: {verb: GET, path: /health}}", "  methods:",
      "    synthesize:", "      request: {verb: POST, path: /v1/audio/speech}",
      "      response: {result: {encoding: bytes}}", ""));
    config(mOne);
    ComponentDescription d = mShim.describe(new ComponentRef("kokoro-tts", "com.diamondq.tengri.test.TextToSpeech"));
    assertEquals(new CapabilityValue(Boolean.FALSE, null, null, null), d.capabilities().get("streaming"));
  }

  @Test
  void eh_d13_a_file_without_the_binding_is_a_failing_candidate() throws Exception {
    write(mOne, "a.yaml", "componentId: a\ncontractId: com.diamondq.tengri.test.Greeter\n");
    write(mOne, "b.yaml", "componentId: b\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: text\n");
    config(mOne);
    assertEquals(List.of("a:com.diamondq.tengri.test.Greeter", "b:com.diamondq.tengri.test.Greeter"),
      ids(mShim.discover(null).components()));
    assertThrows(ComponentFailedException.class, () -> mShim.describe(new ComponentRef("a", "com.diamondq.tengri.test.Greeter")));
    assertThrows(ComponentFailedException.class, () -> mShim.describe(new ComponentRef("b", "com.diamondq.tengri.test.Greeter")));
  }

  @Test
  void eh_d1_the_component_id_is_the_one_in_the_file() throws Exception {
    write(mOne, "other-name.yaml", file("the-id", "com.diamondq.tengri.test.Greeter", null));
    config(mOne);
    assertEquals(List.of("the-id:com.diamondq.tengri.test.Greeter"), ids(mShim.discover(null).components()));
  }
}
