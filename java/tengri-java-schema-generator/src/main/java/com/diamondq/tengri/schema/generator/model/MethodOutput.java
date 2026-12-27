package com.diamondq.tengri.schema.generator.model;

/**
 * What a method gives back. A method does not stream in this version, but the model does not assume a single result, so
 * a streaming output can be added as another permitted case later (ES-D9).
 */
public sealed interface MethodOutput permits MethodOutput.NoOutput, MethodOutput.SingleOutput {

  /** The method has no result. */
  record NoOutput() implements MethodOutput {
  }

  /**
   * The method has one result.
   *
   * @param type the type of the result as written
   */
  record SingleOutput(String type) implements MethodOutput {
  }
}
