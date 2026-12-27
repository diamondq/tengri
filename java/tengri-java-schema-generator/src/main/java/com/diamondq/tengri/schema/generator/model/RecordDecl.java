package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A declared record.
 *
 * @param name the name as written
 * @param fields the fields in the order written
 * @param position where it was read
 */
public record RecordDecl(String name, List<FieldDecl> fields, Position position) implements TypeDecl {

  public RecordDecl {
    fields = List.copyOf(fields);
  }
}
