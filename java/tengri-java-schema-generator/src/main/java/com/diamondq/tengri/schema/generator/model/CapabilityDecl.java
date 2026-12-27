package com.diamondq.tengri.schema.generator.model;

/**
 * A capability with the type of its single value (ES-D5).
 *
 * @param name the name as written
 * @param type the type as written
 * @param position where it was read
 */
public record CapabilityDecl(String name, String type, Position position) {
}
