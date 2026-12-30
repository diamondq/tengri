package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.Contract;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The contract of the tests of the calls of the HTTP shim, in the shape that the schema generator gives
 * (JH-D12, JH-D13): it is compiled with {@code -parameters}.
 */
@Contract("com.diamondq.tengri.test.CallApi")
public interface CallApi {

  /** An enum. */
  enum Mode {
    FAST, SLOW
  }

  /** A record. */
  record Info(String id, long count, double ratio, boolean ok, Mode mode, List<String> tags, Map<String, Long> sizes) {
  }

  byte[] synthesize(String text, String voice) throws InvalidTextException;

  String plain(String id, String filter, long count, double ratio, boolean flag, Mode mode);

  Info info(String id) throws NotFoundException;

  String clip(String id) throws ClipSilentException;

  void ping();

  String uploadFile(Path file);

  String uploadBytes(byte[] data);

  String form(String user, String note);

  String multi(String title, byte[] data, Path file);

  String jsonTyped(long count, double ratio, boolean flag, List<String> tags, Map<String, Long> sizes, Info info,
    Mode mode, String note, String absent);

  String jsonParam(Info info);

  String listInText(List<String> items);

  List<Info> list();

  Map<String, Long> counts();

  Mode mode();

  long number();

  Info withHeaders();

  String text();

  byte[] raw();

  long none();

  String missingFromBinding();

}
