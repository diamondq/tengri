package com.diamondq.tengri.schema.generator.model;

/**
 * A rule of a record (ES-D15): a name and a CEL expression that is true for a valid record.
 *
 * @param name the name, used once in a record
 * @param expression the CEL expression, over the names of the fields
 * @param position where the expression was read
 */
public record RuleDecl(String name, String expression, Position position) {
}
