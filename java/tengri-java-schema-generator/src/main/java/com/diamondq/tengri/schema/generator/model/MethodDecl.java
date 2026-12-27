package com.diamondq.tengri.schema.generator.model;

import java.util.List;
import java.util.Optional;

/**
 * A method of an interface (ES-D7).
 *
 * @param name the name as written
 * @param parameters the parameters in a fixed order
 * @param returns the type of the result as written, or empty for a method with no result
 * @param errors the names of the declared errors it may raise
 * @param position where it was read
 */
public record MethodDecl(String name, List<ParameterDecl> parameters, Optional<String> returns, List<String> errors,
  Position position) {

  public MethodDecl {
    parameters = List.copyOf(parameters);
    errors = List.copyOf(errors);
  }
}
