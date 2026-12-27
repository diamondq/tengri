package com.diamondq.tengri.schema.generator.model;

/**
 * A field of a record or of an error. The type is kept as written; its meaning is checked by the value types (ES-D2).
 *
 * @param name the name as written
 * @param type the type as written
 * @param position where it was read
 */
public record FieldDecl(String name, String type, Position position) {
}
