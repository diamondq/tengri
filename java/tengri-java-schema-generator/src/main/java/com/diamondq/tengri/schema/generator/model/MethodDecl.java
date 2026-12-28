package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * A method of an interface (ES-D7).
 *
 * @param name the name as written; it is the identity of the method (ES-D19)
 * @param as the name that a generator for a language with overloads gives the call (ES-D19), or null when the method
 *          presents its own name
 * @param parameters the parameters in a fixed order
 * @param output what the method gives back; it does not assume a single result (ES-D9)
 * @param errors the names of the declared errors it may raise
 * @param position where it was read
 */
public record MethodDecl(String name, String as, List<ParameterDecl> parameters, MethodOutput output,
  List<String> errors, Position position) {

  public MethodDecl {
    parameters = List.copyOf(parameters);
    errors = List.copyOf(errors);
  }

  /** A method with no {@code as:}. */
  public MethodDecl(String name, List<ParameterDecl> parameters, MethodOutput output, List<String> errors,
    Position position) {
    this(name, null, parameters, output, errors, position);
  }

  /**
   * @return the name that a language with overloads gives the call: the {@code as:}, or the name when there is none
   *         (ES-D19 point 1)
   */
  public String presentedName() {
    return as != null ? as : name;
  }
}
