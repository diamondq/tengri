package com.diamondq.tengri.schema.generator.model;

/**
 * A parsed type expression (ES-D2, JH-D12): a primitive, text or bytes, a list, a map from text, an optional value or
 * a reference to a declared enum or record.
 */
public sealed interface TypeExpr
  permits TypeExpr.Primitive, TypeExpr.ListOf, TypeExpr.MapOf, TypeExpr.Optional, TypeExpr.Reference {

  /**
   * The primitives, text and bytes, by their schema spelling (JH-D12 point 1).
   */
  enum Kind {
    /** Java boolean. */
    BOOL("bool"),
    /** A 64-bit integer, Java long. */
    INT("int"),
    /** A 64-bit float, Java double. */
    FLOAT("float"),
    /** Java String. */
    TEXT("text"),
    /** Java byte[]. */
    BYTES("bytes"),
    /** A file reference (ES-D8, JH-D13), Java java.nio.file.Path; distinct from bytes. */
    FILE("file");

    private final String spelling;

    Kind(String spelling) {
      this.spelling = spelling;
    }

    /**
     * @return the spelling in a schema
     */
    public String spelling() {
      return spelling;
    }

    /**
     * @param name a name
     * @return the kind spelled so, or null
     */
    public static Kind of(String name) {
      for (Kind kind : values())
        if (kind.spelling.equals(name))
          return kind;
      return null;
    }
  }

  /**
   * @param kind which primitive
   */
  record Primitive(Kind kind) implements TypeExpr {
  }

  /**
   * @param element the element type
   */
  record ListOf(TypeExpr element) implements TypeExpr {
  }

  /**
   * A map; the key is always text.
   *
   * @param value the value type
   */
  record MapOf(TypeExpr value) implements TypeExpr {
  }

  /**
   * @param inner the type of the value when present
   */
  record Optional(TypeExpr inner) implements TypeExpr {
  }

  /**
   * @param name the name of a declared enum or record
   */
  record Reference(String name) implements TypeExpr {
  }
}
