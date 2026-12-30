package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.Contract;
import java.nio.file.Path;

/**
 * The contract of the tests of the calls of the process shim, in the shape that the schema generator gives
 * (JH-D12, JH-D13): it is compiled with {@code -parameters}. A {@code Boolean} or a {@code Long} is an optional value.
 */
@Contract("com.diamondq.tengri.test.Tool")
public interface ToolApi {

  /** A record. */
  record Doc(String name, long count) {
  }

  String run(String first, String second, Boolean flag, Long number);

  String ids(String value);

  String env(String param);

  String dirs();

  String inFolder(String folder);

  byte[] bytes(byte[] data);

  String text(String text);

  Doc doc(Doc doc);

  String fields(String name, long count, String note);

  long count();

  Doc whole();

  void nothing();

  String fileText();

  byte[] fileBytes();

  Doc fileDoc();

  String withFile(Path file);

  String hang();

  String flood();

  String exit();

  String ghost();

  String failing() throws BadInputException;

  String detailed() throws DetailedException;

  String family() throws DetailedException;

  String oldStyle() throws OldStyleException;

  String undeclared();

  String slow() throws BadInputException;
}
