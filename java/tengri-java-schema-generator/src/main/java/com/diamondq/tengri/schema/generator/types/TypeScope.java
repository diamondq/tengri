package com.diamondq.tengri.schema.generator.types;

import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.ImportDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The names that a schema can write (ES-D29, ES-D32): the types and errors that it declares, the names that its
 * imports list, which are written bare, and every name of an imported contract, written <code>Contract.Name</code>
 * with the short name or the alias of the import. Types and errors share one namespace (ES-D29 point 3).
 *
 * <p>
 * The scope is made from a schema and the contracts that were loaded for it (<code>ImportLoader.Loaded.imported()</code>).
 * The constructor refuses two bare names that clash and two imports with one qualifier, at the import line. A contract
 * that an import names and that was not loaded is refused when a name of it is resolved, so that an import that no
 * name uses needs no loaded contract. Imports are not transitive (ES-D29 point 4): a name resolves only through the
 * imports of the schema itself.
 * </p>
 */
public final class TypeScope {

  /**
   * A name that was resolved.
   *
   * @param owner the contract that declares it
   * @param name the name in that contract
   * @param decl the {@link TypeDecl} or the {@link ErrorDecl}
   * @param imported true if the owner is an imported contract and not the schema of the scope
   */
  public record Resolved(Schema owner, String name, Object decl, boolean imported) {

    /**
     * @return the full id of the declaration (ES-D30 point 2), which tells whether two names are one declaration
     */
    public String id() {
      return owner.idOf(name);
    }

    /**
     * @return true if it is an enum or a record
     */
    public boolean isType() {
      return decl instanceof TypeDecl;
    }

    /**
     * @return true if it is an error
     */
    public boolean isError() {
      return decl instanceof ErrorDecl;
    }
  }

  private final Schema schema;
  private final Map<String, Schema> loaded;
  private final Map<String, ImportDecl> byQualifier = new LinkedHashMap<>();
  private final Map<String, ImportDecl> byListedName = new HashMap<>();

  private TypeScope(Schema schema, Map<String, Schema> loaded) {
    this.schema = schema;
    this.loaded = loaded;
    Map<String, Object> own = new HashMap<>();
    schema.types().forEach(t -> own.putIfAbsent(t.name(), t));
    schema.errors().forEach(e -> own.putIfAbsent(e.name(), e));
    for (ImportDecl imp : schema.imports()) {
      ImportDecl other = byQualifier.putIfAbsent(imp.qualifier(), imp);
      if (other != null)
        throw new SchemaException(imp.position(), "The imports '" + other.contractId() + "' and '" + imp.contractId()
          + "' are both written '" + imp.qualifier() + "' in a type; give one of them an alias with {as: ..., names: [...]}"
          + " (ES-D29 point 3)");
      for (String listed : imp.names()) {
        if (own.containsKey(listed))
          throw new SchemaException(imp.position(), "The import '" + imp.contractId() + "' lists '" + listed
            + "', which the schema declares itself: types and errors share one namespace (ES-D29 point 3)");
        ImportDecl first = byListedName.putIfAbsent(listed, imp);
        if (first != null)
          throw new SchemaException(imp.position(), "The imports '" + first.contractId() + "' and '" + imp.contractId()
            + "' both list '" + listed + "', so the bare name is ambiguous; write it qualified instead (ES-D29 point 3)");
      }
    }
  }

  /**
   * @param schema the schema
   * @param imported the contracts that were loaded for it, by id; may be empty for a schema that imports nothing
   * @return its scope
   * @throws SchemaException if two bare names clash, or two imports have one qualifier
   */
  public static TypeScope of(Schema schema, Map<String, Schema> imported) {
    return new TypeScope(schema, imported);
  }

  /**
   * @return the schema of this scope
   */
  public Schema schema() {
    return schema;
  }

  /**
   * The scope of another loaded contract, with the same loaded contracts, to read the family of an imported error.
   *
   * @param owner a contract of this scope, or one that it imports
   * @return the scope in which the names of that contract are resolved
   */
  public TypeScope scopeOf(Schema owner) {
    return owner == schema ? this : new TypeScope(owner, loaded);
  }

  private Schema target(ImportDecl imp) {
    Schema target = loaded.get(imp.contractId());
    if (target == null)
      throw new SchemaException(imp.position(), "The contract '" + imp.contractId() + "' that '" + schema.id()
        + "' imports was not loaded, so its names cannot be resolved (ES-D31)");
    return target;
  }

  private static Object declared(Schema in, String name) {
    for (TypeDecl type : in.types())
      if (type.name().equals(name))
        return type;
    for (ErrorDecl error : in.errors())
      if (error.name().equals(name))
        return error;
    return null;
  }

  /**
   * Resolves a name that a type, a capability, a raised error or a base error writes.
   *
   * @param qualifier the short name or alias of an import, or null for a bare name
   * @param name the name
   * @param position where it was written
   * @return the declaration, or null for a bare name that the schema neither declares nor lists
   * @throws SchemaException for a qualifier that no import has, or a name that the qualified contract does not declare
   */
  public Resolved resolve(String qualifier, String name, Position position) {
    if (qualifier == null) {
      Object own = declared(schema, name);
      if (own != null)
        return new Resolved(schema, name, own, false);
      ImportDecl imp = byListedName.get(name);
      if (imp == null)
        return null;
      Schema target = target(imp);
      Object found = declared(target, name);
      if (found == null)
        throw new SchemaException(imp.position(), "The contract '" + target.id() + "' that '" + schema.id()
          + "' imports does not declare the type or error '" + name + "' (ES-D31)");
      return new Resolved(target, name, found, true);
    }
    ImportDecl imp = byQualifier.get(qualifier);
    if (imp == null)
      throw new SchemaException(position, "The name '" + qualifier + "." + name + "' uses the qualifier '" + qualifier
        + "', but the schema imports no contract with that short name or alias; add the contract to 'imports:' (ES-D29"
        + " point 2)");
    Schema target = target(imp);
    Object found = declared(target, name);
    if (found == null)
      throw new SchemaException(position, "The contract '" + target.id() + "' does not declare the type or error '"
        + name + "' that '" + qualifier + "." + name + "' names (ES-D29 point 2)");
    return new Resolved(target, name, found, true);
  }

  /**
   * Resolves a reference in a type expression to an enum or a record.
   *
   * @param reference the reference
   * @param text the type as written, for the message
   * @param position where it was written
   * @return the enum or the record, with its contract
   * @throws SchemaException if the name is not declared or listed, is a qualified name that is not imported, or is an
   *         error and not a type
   */
  public Resolved type(TypeExpr.Reference reference, String text, Position position) {
    Resolved resolved = resolve(reference.qualifier(), reference.name(), position);
    if (resolved == null)
      throw new SchemaException(position, "The type '" + text + "' names '" + reference.name()
        + "', which is neither a primitive nor an enum or record that the schema declares or lists in an import"
        + " (ES-D2, ES-D29, JH-D12)");
    if (!resolved.isType())
      throw new SchemaException(position, "The type '" + text + "' names '" + reference.written()
        + "', which is an error and not an enum or a record (ES-D29 point 3)");
    return resolved;
  }

  /**
   * Resolves the name of an error, as a method lists it in <code>errors</code> or an error writes it in
   * <code>extends</code>.
   *
   * @param written the name as written, <code>Name</code> or <code>Contract.Name</code>
   * @param position where it was written
   * @return the error with its contract, or null for a bare name that is neither declared nor listed
   * @throws SchemaException for a name with more than one period, a qualified name that is not imported, or a name that
   *         is a type and not an error
   */
  public Resolved error(String written, Position position) {
    String[] parts = split(written, position);
    Resolved resolved = resolve(parts[0], parts[1], position);
    if (resolved != null && !resolved.isError())
      throw new SchemaException(position, "'" + written + "' is an enum or a record and not an error (ES-D4, ES-D29)");
    return resolved;
  }

  /**
   * @param written a name as written
   * @param position where it was written
   * @return the qualifier, or null, and the name
   * @throws SchemaException if the name has more than one period
   */
  public static String[] split(String written, Position position) {
    int dot = written.indexOf('.');
    if (dot < 0)
      return new String[] {null, written};
    if (written.indexOf('.', dot + 1) >= 0 || dot == 0 || dot == written.length() - 1)
      throw new SchemaException(position, "The name '" + written + "' has more than one period, or an empty part; a"
        + " name is 'Name' or 'Contract.Name' (ES-D29 point 2)");
    return new String[] {written.substring(0, dot), written.substring(dot + 1)};
  }

  /**
   * Resolves the contract that <code>instance(Name)</code> names (ES-D32): the contract that the schema declares, or an
   * imported one by its short name or its alias.
   *
   * @param name the name in <code>instance(...)</code>
   * @param text the type as written, for the message
   * @param position where it was written
   * @return the contract, which may be the schema of this scope
   * @throws SchemaException if the name is neither, or is both
   */
  public Schema contract(String name, String text, Position position) {
    ImportDecl imp = byQualifier.get(name);
    boolean own = name.equals(schema.name());
    if (own && imp != null)
      throw new SchemaException(position, "The type '" + text + "' names '" + name + "', which is both the contract that"
        + " the schema declares and the " + (imp.alias() != null ? "alias" : "short name") + " of the import '"
        + imp.contractId() + "'; give the import an alias (ES-D32)");
    if (own)
      return schema;
    if (imp != null)
      return target(imp);
    throw new SchemaException(position, "The type '" + text + "' names the contract '" + name
      + "', but a method may return an instance only of the contract that the schema declares, '" + schema.name()
      + "', or of a contract that it imports, by its short name or alias (ES-D20, ES-D32)");
  }
}
