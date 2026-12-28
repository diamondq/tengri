package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A declared record.
 *
 * @param name the name as written
 * @param fields the fields in the order written
 * @param rules the rules (ES-D15) in the order written, possibly none
 * @param position where it was read
 */
public record RecordDecl(String name, List<FieldDecl> fields, List<RuleDecl> rules, Position position)
  implements TypeDecl {

  public RecordDecl {
    fields = List.copyOf(fields);
    rules = List.copyOf(rules);
  }

  /**
   * A record with no rules.
   *
   * @param name the name as written
   * @param fields the fields in the order written
   * @param position where it was read
   */
  public RecordDecl(String name, List<FieldDecl> fields, Position position) {
    this(name, fields, List.of(), position);
  }
}
