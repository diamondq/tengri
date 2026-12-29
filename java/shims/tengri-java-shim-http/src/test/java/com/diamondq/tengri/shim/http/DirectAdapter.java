package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.shim.ComponentConfig;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * An adapter class for the tests (JP-D4 point 3, JP-D7 point 2): it implements {@link CallApi} itself and keeps the
 * config that the shim gave it.
 */
public class DirectAdapter
  implements CallApi {

  private final ComponentConfig mConfig;

  /**
   * @param config the effective config of the instance
   */
  public DirectAdapter(ComponentConfig config) {
    mConfig = config;
  }

  /**
   * @return the config that the adapter was made with
   */
  public ComponentConfig config() {
    return mConfig;
  }

  @Override
  public byte[] synthesize(String text, String voice) {
    return text.getBytes();
  }

  @Override
  public String plain(String id, String filter, long count, double ratio, boolean flag, Mode mode) {
    return "adapter";
  }

  @Override
  public Info info(String id) {
    return null;
  }

  @Override
  public String clip(String id) {
    return null;
  }

  @Override
  public void ping() {
  }

  @Override
  public String uploadFile(Path file) {
    return null;
  }

  @Override
  public String uploadBytes(byte[] data) {
    return null;
  }

  @Override
  public String form(String user, String note) {
    return null;
  }

  @Override
  public String multi(String title, byte[] data, Path file) {
    return null;
  }

  @Override
  public String jsonTyped(long count, double ratio, boolean flag, List<String> tags, Map<String, Long> sizes,
    Info info, Mode mode, String note, String absent) {
    return null;
  }

  @Override
  public String jsonParam(Info info) {
    return null;
  }

  @Override
  public String listInText(List<String> items) {
    return null;
  }

  @Override
  public List<Info> list() {
    return null;
  }

  @Override
  public Map<String, Long> counts() {
    return null;
  }

  @Override
  public Mode mode() {
    return null;
  }

  @Override
  public long number() {
    return 0;
  }

  @Override
  public Info withHeaders() {
    return null;
  }

  @Override
  public String text() {
    return null;
  }

  @Override
  public byte[] raw() {
    return null;
  }

  @Override
  public long none() {
    return 0;
  }

  @Override
  public String missingFromBinding() {
    return null;
  }

}
