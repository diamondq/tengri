package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A declared error (ES-D4, ES-D16).
 *
 * @param name the name as written
 * @param checked true for a checked error, false for an unchecked one; for an error with a base, the value that the
 *        base has (ES-D16 point 2)
 * @param message the message
 * @param fields the optional fields of this error alone: those of a base come before them (ES-D16 point 3)
 * @param position where it was read
 * @param extendsName the name of the base error, or null for an error with no base (ES-D16 point 1)
 */
public record ErrorDecl(String name, boolean checked, String message, List<FieldDecl> fields, Position position,
  String extendsName) {

  public ErrorDecl {
    fields = List.copyOf(fields);
  }

  /**
   * An error with no base.
   *
   * @param name the name as written
   * @param checked true for a checked error
   * @param message the message
   * @param fields the optional fields
   * @param position where it was read
   */
  public ErrorDecl(String name, boolean checked, String message, List<FieldDecl> fields, Position position) {
    this(name, checked, message, fields, position, null);
  }
}
