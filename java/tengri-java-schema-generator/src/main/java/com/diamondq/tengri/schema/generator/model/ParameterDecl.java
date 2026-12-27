package com.diamondq.tengri.schema.generator.model;

/**
 * A parameter of a method (ES-D7).
 *
 * @param name the name as written
 * @param type the type as written
 * @param optional true when the parameter may be absent
 * @param position where it was read
 */
public record ParameterDecl(String name, String type, boolean optional, Position position) {
}
