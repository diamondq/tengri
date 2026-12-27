package com.diamondq.tengri.schema.generator.reader;

import com.diamondq.tengri.schema.generator.model.Position;

/**
 * A schema that is not YAML or that breaks the shape (ES-D1). The message starts with the position of the fault.
 */
public class SchemaException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient Position position;

  /**
   * @param position where the fault is
   * @param problem what is wrong
   */
  public SchemaException(Position position, String problem) {
    super(position + ": " + problem);
    this.position = position;
  }

  /**
   * @return where the fault is
   */
  public Position position() {
    return position;
  }
}
