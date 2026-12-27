package com.diamondq.tengri.schema.generator.model;

/**
 * A type that an interface declares itself: an enum or a record (ES-D2).
 */
public sealed interface TypeDecl permits EnumDecl, RecordDecl {

  /**
   * @return the name as written
   */
  String name();

  /**
   * @return where it was read
   */
  Position position();
}
