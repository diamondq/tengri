package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JP-D6 and EH-D5: the folders text is one folder on each line, and a file with no binding map is not a component.
 */
class HttpShimFolderRulesTest {

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private final List<String> mWarnings = new CopyOnWriteArrayList<>();

  private final Logger mLog = Logger.getLogger(HttpShim.class.getName());

  private final Handler mHandler = new Handler() {

    @Override
    public void publish(LogRecord record) {
      if (record.getLevel().intValue() >= Level.WARNING.intValue())
        mWarnings.add(new java.util.logging.SimpleFormatter().formatMessage(record));
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }
  };

  @BeforeEach
  void setUp() {
    mLog.addHandler(mHandler);
  }

  @AfterEach
  void tearDown() {
    mLog.removeHandler(mHandler);
  }

  private Path folder(String name, String componentId) throws Exception {
    Path folder = Files.createDirectory(mTemp.resolve(name));
    Files.writeString(folder.resolve(componentId + ".yaml"), "componentId: " + componentId
      + "\ncontractId: com.diamondq.tengri.test.Greeter\nbinding:\n  methods: {}\n", StandardCharsets.UTF_8);
    return folder;
  }

  private List<String> ids(String folders) throws Exception {
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, folders.replace('\\', '/'))));
    return mShim.discover(null).components().stream().map(ComponentRef::componentId).sorted().toList();
  }

  @Test
  void jp_d6_each_line_is_one_folder_and_empty_lines_and_both_line_ends_are_handled() throws Exception {
    Path one = folder("one", "a");
    Path two = folder("two", "b");
    Path three = folder("three", "c");
    assertEquals(List.of("a", "b", "c"), ids(one + "\n\n" + two + "\r\n" + three + "\n"));
  }

  @Test
  void jp_d18_a_forward_slash_and_a_doubled_backslash_give_the_same_folder() throws Exception {
    Path one = folder("one", "a");
    String slash = one.toString().replace('\\', '/');
    String doubled = one.toString().replace("\\", "\\\\");
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, slash)));
    List<String> viaSlash = mShim.discover(null).components().stream().map(ComponentRef::componentId).sorted().toList();
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, doubled)));
    List<String> viaDoubled = mShim.discover(null).components().stream().map(ComponentRef::componentId).sorted()
      .toList();
    assertEquals(List.of("a"), viaSlash);
    assertEquals(viaSlash, viaDoubled);
  }

  @Test
  void jp_d18_a_line_is_not_trimmed() throws Exception {
    Path one = folder("one", "a");
    ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim
      .configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, " " + one.toString().replace('\\', '/')))));
    assertEquals("folders", ex.entry());
  }

  @Test
  void jp_d18_a_single_backslash_before_a_non_escape_is_config_invalid_for_folders() {
    for (String text : List.of("C:\\data", "C:/data\\", "a\\x")) {
      ConfigInvalidException ex = assertThrows(ConfigInvalidException.class, () -> mShim
        .configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, text))), text);
      assertEquals("folders", ex.entry());
    }
  }

  @Test
  void jp_d6_a_folder_name_may_hold_a_path_separator_character() throws Exception {
    String separator = File.pathSeparator;
    Path odd = folder("odd" + separator + "name", "odd");
    Path plain = folder("plain", "plain");
    assertEquals(List.of("odd", "plain"), ids(odd + "\n" + plain));
  }

  @Test
  void jp_d6_one_line_with_two_folders_is_one_path_and_not_two_folders() throws Exception {
    Path one = folder("one", "a");
    Path two = folder("two", "b");
    assertThrows(ConfigInvalidException.class, () -> mShim
      .configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, (one + File.pathSeparator + two).replace('\\', '/')))));
  }

  @Test
  void eh_d13_a_file_with_no_binding_key_is_a_failing_candidate() throws Exception {
    Path folder = Files.createDirectory(mTemp.resolve("f"));
    Files.writeString(folder.resolve("nokey.yaml"), "componentId: nokey\ncontractId: com.diamondq.tengri.test.Greeter\n",
      StandardCharsets.UTF_8);
    assertEquals(List.of("nokey"), ids(folder.toString()));
    ComponentFailedException ex = assertThrows(ComponentFailedException.class,
      () -> mShim.describe(new ComponentRef("nokey", "com.diamondq.tengri.test.Greeter")));
    assertTrue(ex.reason().contains("nokey.yaml") && ex.reason().contains("'nokey'") && ex.reason().contains("binding"),
      ex.reason());
    assertThrows(ComponentFailedException.class, () -> mShim.start(new ComponentRef("nokey",
      "com.diamondq.tengri.test.Greeter"), new ComponentConfig(Map.of("baseUrl", "http://localhost:1"))));
  }

  @Test
  void eh_d13_a_file_whose_binding_is_not_a_map_is_a_failing_candidate_and_the_others_stay() throws Exception {
    Path folder = folder("f", "good");
    Files.writeString(folder.resolve("text.yaml"), "componentId: text\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: text\n",
      StandardCharsets.UTF_8);
    Files.writeString(folder.resolve("list.yaml"), "componentId: list\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: [a]\n",
      StandardCharsets.UTF_8);
    assertEquals(List.of("good", "list", "text"), ids(folder.toString()));
    assertEquals("good", mShim.describe(new ComponentRef("good", "com.diamondq.tengri.test.Greeter")).component()
      .componentId());
    for (String id : List.of("text", "list")) {
      ComponentFailedException ex = assertThrows(ComponentFailedException.class,
        () -> mShim.describe(new ComponentRef(id, "com.diamondq.tengri.test.Greeter")));
      assertTrue(ex.reason().contains(id + ".yaml"), ex.reason());
    }
  }

  @Test
  void eh_d5_an_empty_binding_map_is_still_a_component() throws Exception {
    Path folder = Files.createDirectory(mTemp.resolve("f"));
    Files.writeString(folder.resolve("empty.yaml"), "componentId: empty\ncontractId: com.diamondq.tengri.test.Greeter\nbinding: {}\n",
      StandardCharsets.UTF_8);
    assertEquals(List.of("empty"), ids(folder.toString()));
  }
}
