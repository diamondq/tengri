package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A declared error (ES-D4).
 *
 * @param name the name as written
 * @param checked true for a checked error, false for an unchecked one
 * @param message the message
 * @param fields the optional fields
 * @param position where it was read
 */
public record ErrorDecl(String name, boolean checked, String message, List<FieldDecl> fields, Position position) {

  public ErrorDecl {
    fields = List.copyOf(fields);
  }
}
