package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A declared enum.
 *
 * @param name the name as written
 * @param values the constants as written
 * @param position where it was read
 */
public record EnumDecl(String name, List<String> values, Position position) implements TypeDecl {

  public EnumDecl {
    values = List.copyOf(values);
  }
}
