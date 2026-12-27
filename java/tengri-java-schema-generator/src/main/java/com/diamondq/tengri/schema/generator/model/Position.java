package com.diamondq.tengri.schema.generator.model;

/**
 * A place in the schema source, counted from 1 (ES-D1).
 *
 * @param line the line
 * @param column the column
 */
public record Position(int line, int column) {

  @Override
  public String toString() {
    return "line " + line + ", column " + column;
  }
}
