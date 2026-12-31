package com.diamondq.tengri.shim.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.common.ConfigEntryKind;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.InstanceRef;
import com.diamondq.tengri.shim.ComponentRef;
import com.diamondq.tengri.shim.ShimConfig;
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
class HttpShimTrustTest {

  private static final ComponentRef REF = new ComponentRef("tts", "com.diamondq.tengri.test.TextToSpeech");

  @TempDir
  Path mTemp;

  private final HttpShim mShim = new HttpShim();

  private CallApiSupport.Tls mTls;

  @BeforeEach
  void setUp() throws Exception {
    Path components = Files.createDirectory(mTemp.resolve("components"));
    Files.writeString(components.resolve("tts.yaml"), "componentId: tts\ncontractId: com.diamondq.tengri.test.TextToSpeech\ncapabilities: {gpu: "
      + "true}\nbinding:\n  health: {request: {verb: GET, path: /health}}\n  methods: {}\n", StandardCharsets.UTF_8);
    mShim.configShim(new ShimConfig(Map.of(HttpShim.ENTRY_FOLDERS, components.toString().replace('\\', '/'))));
    mTls = CallApiSupport.tls(Files.createDirectory(mTemp.resolve("tls")));
  }

  @AfterEach
  void tearDown() {
    mTls.stop();
    mShim.close();
  }

  private ComponentConfig config(Path store, String password) {
    Map<String, String> m = new LinkedHashMap<>();
    m.put(HttpShim.ENTRY_BASE_URL, mTls.url());
    if (store != null) m.put(HttpShim.ENTRY_TRUST_STORE, store.toString());
    if (password != null) m.put(HttpShim.ENTRY_TRUST_STORE_PASSWORD, password);
    return new ComponentConfig(m);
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
    InstanceRef instance = mShim.start(REF, config(mTls.passwordTrustStore(), mTls.password()));
    assertEquals(List.of(instance), mShim.running());
  }

  @Test
  void jp_d11_a_store_with_no_password_is_read_with_none_as_before() throws Exception {
    InstanceRef instance = mShim.start(REF, config(mTls.trustStore(), null));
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
    assertThrows(ComponentFailedException.class, () -> mShim.start(REF, config(mTemp.resolve("missing.p12"), "x")));
  }

  @Test
  void jp_d11_reconfigure_with_a_wrong_password_is_config_invalid_and_keeps_the_instance() throws Exception {
    InstanceRef instance = mShim.start(REF, config(mTls.passwordTrustStore(), mTls.password()));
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
    InstanceRef instance = mShim.start(REF, config(copy, mTls.password()));
    mShim.restart(instance);
    Files.writeString(copy, "not a store", StandardCharsets.UTF_8);
    assertInvalid(assertThrows(ConfigInvalidException.class, () -> mShim.restart(instance)));
    assertEquals(List.of(instance), mShim.running(), "a failed restart keeps the instance");
  }
}
