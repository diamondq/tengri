package com.diamondq.tengri.schema.generator.model;

/**
 * A parsed type expression (ES-D2, JH-D12): a primitive, text or bytes, a list, a map from text, an optional value or
 * a reference to a declared enum or record.
 */
public sealed interface TypeExpr
  permits TypeExpr.Primitive, TypeExpr.ListOf, TypeExpr.MapOf, TypeExpr.Optional, TypeExpr.Reference,
    TypeExpr.Instance {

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
    FILE("file"),
    /** A value of one of the allowed types, tagged (ES-D23, JH-D32), Java Object. */
    ANY("any");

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
   * A map; the key is text or an enum that the schema declares (ES-D22).
   *
   * @param key the key type: the primitive text, or a reference to a declared enum
   * @param value the value type
   */
  record MapOf(TypeExpr key, TypeExpr value) implements TypeExpr {

    /**
     * A map keyed by text.
     *
     * @param value the value type
     */
    public MapOf(TypeExpr value) {
      this(new Primitive(Kind.TEXT), value);
    }
  }

  /**
   * @param inner the type of the value when present
   */
  record Optional(TypeExpr inner) implements TypeExpr {
  }

  /**
   * A name of a declared or imported enum or record, bare (<code>Kind</code>) or qualified (<code>Common.Kind</code>,
   * ES-D29 point 2).
   *
   * @param qualifier the short name or the alias of an imported contract, or null for a bare name
   * @param name the name of the enum or record, with no period
   */
  record Reference(String qualifier, String name) implements TypeExpr {

    /**
     * A bare name.
     *
     * @param name the name of a declared enum or record, or one that an import lists
     */
    public Reference(String name) {
      this(null, name);
    }

    /**
     * @return the name as written: <code>Name</code> or <code>Qualifier.Name</code>
     */
    public String written() {
      return qualifier == null ? name : qualifier + "." + name;
    }
  }

  /**
   * An instance of a contract, written <code>instance(Name)</code> (ES-D20, ES-D27): allowed only as the result of a
   * method.
   *
   * @param name the name of the contract that the schema declares
   */
  record Instance(String name) implements TypeExpr {
  }
}
