package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A method of an interface (ES-D7).
 *
 * @param name the name as written
 * @param parameters the parameters in a fixed order
 * @param output what the method gives back; it does not assume a single result (ES-D9)
 * @param errors the names of the declared errors it may raise
 * @param position where it was read
 */
public record MethodDecl(String name, List<ParameterDecl> parameters, MethodOutput output, List<String> errors,
  Position position) {

  public MethodDecl {
    parameters = List.copyOf(parameters);
    errors = List.copyOf(errors);
  }
}
