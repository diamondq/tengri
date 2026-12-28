package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.shim.ConfigEntryDescription;
import com.diamondq.tengri.shim.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginFailedException;
import com.diamondq.tengri.shim.PluginInstance;
import com.diamondq.tengri.shim.PluginRef;
import com.diamondq.tengri.shim.PluginShimConfig;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JP-D11: the {@code trustStorePassword} entry, against an HTTPS server with a certificate that keytool made.
 */
class HttpPluginShimTrustTest {

  private static final PluginRef REF = new PluginRef("tts", "TextToSpeech");

  @TempDir
  Path mTemp;

  private final HttpPluginShim mShim = new HttpPluginShim();

  private CallApiSupport.Tls mTls;

  @BeforeEach
  void setUp() throws Exception {
    Path plugins = Files.createDirectory(mTemp.resolve("plugins"));
    Files.writeString(plugins.resolve("tts.yaml"), "pluginId: tts\ninterfaceId: TextToSpeech\ncapabilities: {gpu: "
      + "true}\nbinding:\n  health: {request: {verb: GET, path: /health}}\n  methods: {}\n", StandardCharsets.UTF_8);
    mShim.configShim(new PluginShimConfig(Map.of(HttpPluginShim.ENTRY_FOLDERS, plugins.toString())));
    mTls = CallApiSupport.tls(Files.createDirectory(mTemp.resolve("tls")));
  }

  @AfterEach
  void tearDown() {
    mTls.stop();
    mShim.close();
  }

  private PluginConfig config(Path store, String password) {
    Map<String, String> m = new LinkedHashMap<>();
    m.put(HttpPluginShim.ENTRY_BASE_URL, mTls.url());
    if (store != null) m.put(HttpPluginShim.ENTRY_TRUST_STORE, store.toString());
    if (password != null) m.put(HttpPluginShim.ENTRY_TRUST_STORE_PASSWORD, password);
    return new PluginConfig(m);
  }

  private static void assertInvalid(ConfigInvalidException ex) {
    assertEquals("trustStore", ex.entry());
  }

  @Test
  void jp_d11_describe_has_an_optional_secret_text_entry_trust_store_password() throws Exception {
    List<ConfigEntryDescription> entries = mShim.describe(REF).entries();
    ConfigEntryDescription e = entries.stream().filter(x -> x.name().equals("trustStorePassword")).findFirst()
      .orElseThrow();
    assertEquals(ConfigEntryKind.text, e.kind());
    assertFalse(e.required());
    assertTrue(e.secret());
    assertNull(e.defaultValue());
  }

  @Test
  void jp_d11_a_pkcs12_store_of_keytool_opens_with_its_password() throws Exception {
    PluginInstance instance = mShim.start(REF, config(mTls.passwordTrustStore(), mTls.password()));
    assertEquals(List.of(instance), mShim.running());
  }

  @Test
  void jp_d11_a_store_with_no_password_is_read_with_none_as_before() throws Exception {
    PluginInstance instance = mShim.start(REF, config(mTls.trustStore(), null));
    assertEquals(List.of(instance), mShim.running());
  }

  @Test
  void jp_d11_a_wrong_password_is_config_invalid_for_the_trust_store() throws Exception {
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.start(REF, config(mTls.passwordTrustStore(),
      "wrong"))));
    assertTrue(mShim.running().isEmpty());
  }

  @Test
  void jp_d11_a_pkcs12_store_read_with_no_password_is_not_read_as_an_empty_one() throws Exception {
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.start(REF, config(mTls.passwordTrustStore(),
      null))));
  }

  @Test
  void jp_d11_a_store_with_no_certificate_is_config_invalid_for_the_trust_store() throws Exception {
    Path empty = mTemp.resolve("empty.p12");
    KeyStore store = KeyStore.getInstance("PKCS12");
    store.load(null, null);
    try (OutputStream out = Files.newOutputStream(empty)) {
      store.store(out, "secret".toCharArray());
    }
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.start(REF, config(empty, "secret"))));
  }

  @Test
  void jp_d11_a_file_that_is_no_store_is_config_invalid_for_the_trust_store() throws Exception {
    Path junk = mTemp.resolve("junk.p12");
    Files.writeString(junk, "not a store", StandardCharsets.UTF_8);
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.start(REF, config(junk, "x"))));
  }

  @Test
  void jp_d11_a_missing_file_still_fails_the_start() throws Exception {
    assertThrows(PluginFailedException.class, () -> mShim.start(REF, config(mTemp.resolve("missing.p12"), "x")));
  }

  @Test
  void jp_d11_reconfigure_with_a_wrong_password_is_config_invalid_and_keeps_the_instance() throws Exception {
    PluginInstance instance = mShim.start(REF, config(mTls.passwordTrustStore(), mTls.password()));
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.reconfigure(instance, config(mTls
      .passwordTrustStore(), "wrong"))));
    assertEquals(List.of(instance), mShim.running());
    mShim.reconfigure(instance, config(mTls.passwordTrustStore(), mTls.password()));
    mShim.restart(instance);
  }

  @Test
  void eo_d20_restart_is_config_invalid_when_the_stored_trust_store_no_longer_opens() throws Exception {
    Path copy = mTemp.resolve("copy.p12");
    Files.copy(mTls.passwordTrustStore(), copy);
    PluginInstance instance = mShim.start(REF, config(copy, mTls.password()));
    mShim.restart(instance);
    Files.writeString(copy, "not a store", StandardCharsets.UTF_8);
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.restart(instance)));
    assertEquals(List.of(instance), mShim.running(), "a failed restart keeps the instance");
  }
}
