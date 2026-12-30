package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A declared error (ES-D4, ES-D16).
 *
 * @param name the name as written
 * @param checked true for a checked error, false for an unchecked one; for an error with a base, the value that the
 *        base has (ES-D16 point 2), except for an error whose base is imported: its value is then the one that it
 *        states, and the family is resolved with the imported contract (ES-D29)
 * @param message the message
 * @param fields the optional fields of this error alone: those of a base come before them (ES-D16 point 3)
 * @param position where it was read
 * @param extendsName the name of the base error, or null for an error with no base (ES-D16 point 1); it is
 *        <code>Name</code> for an error of this schema or one that an import lists, and <code>Contract.Name</code> for
 *        an error of an imported contract (ES-D29)
 * @param statedChecked the <code>checked</code> as written, or null when it was not written; it is read only for an
 *        error whose base is imported
 */
public record ErrorDecl(String name, boolean checked, String message, List<FieldDecl> fields, Position position,
  String extendsName, Boolean statedChecked) {

  public ErrorDecl {
    fields = List.copyOf(fields);
  }

  /**
   * An error that does not say whether it is checked.
   *
   * @param name the name as written
   * @param checked true for a checked error, false for an unchecked one
   * @param message the message
   * @param fields the optional fields
   * @param position where it was read
   * @param extendsName the name of the base error, or null
   */
  public ErrorDecl(String name, boolean checked, String message, List<FieldDecl> fields, Position position,
    String extendsName) {
    this(name, checked, message, fields, position, extendsName, null);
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
    this(name, checked, message, fields, position, null, null);
  }
}
