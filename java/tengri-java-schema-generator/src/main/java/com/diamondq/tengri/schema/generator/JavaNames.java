package com.diamondq.tengri.schema.generator;

import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.types.TypeScope;

/**
 * The Java names of the declarations that a schema writes (ES-D30, JH-D45): a type or an error of the contract itself
 * is written by its simple name, because it is in the same package, and a type or an error of an imported contract is
 * written in full, in the package of the contract that declares it, so that the generated code refers to the class
 * of the imported contract and never writes it (JH-D45 point 4). The class of an error is
 * <code>&lt;package of the contract that declares it&gt;.&lt;name&gt;Exception</code> (JP-D10).
 *
 * <p>
 * {@link #NONE} has no imports: it writes every name bare, which is what a schema that imports nothing needs.
 * </p>
 */
public final class JavaNames {

  /** The names of a schema that imports nothing, written bare. */
  public static final JavaNames NONE = new JavaNames(null, null, null);

  private final TypeScope scope;
  private final GeneratorOptions options;
  private final String ownPackage;

  private JavaNames(TypeScope scope, GeneratorOptions options, String ownPackage) {
    this.scope = scope;
    this.options = options;
    this.ownPackage = ownPackage;
  }

  /**
   * @param schema the contract to generate
   * @param imported the contracts that it imports, by id, as loaded by <code>ImportLoader</code>
   * @param options the options, which map a contract id to a package (JH-D45 point 3)
   * @return the names of the schema
   * @throws SchemaException if two bare names of the schema clash, or two imports have one qualifier
   */
  public static JavaNames of(Schema schema, java.util.Map<String, Schema> imported, GeneratorOptions options) {
    return new JavaNames(TypeScope.of(schema, imported), options, options.packageOf(schema));
  }

  /**
   * @return the scope of the schema, or null for {@link #NONE}
   */
  public TypeScope scope() {
    return scope;
  }

  /**
   * @return the Java package of the contract to generate
   */
  public String ownPackage() {
    return ownPackage;
  }

  /**
   * @param contract the contract to generate or an imported one
   * @return its Java package
   */
  public String packageOf(Schema contract) {
    return options.packageOf(contract);
  }

  /**
   * The names as an imported contract writes them: the names of its own declarations are bare there, and the names that
   * it imports are written in full.
   *
   * @param owner the contract of a declaration, which is the schema or a contract that it imports
   * @return the names in that contract
   */
  public JavaNames in(Schema owner) {
    if (scope == null || owner == scope.schema())
      return this;
    return new JavaNames(scope.scopeOf(owner), options, options.packageOf(owner));
  }

  /**
   * @param reference a reference to an enum or a record
   * @param position where it was written
   * @return the Java class: the simple name for a declaration of the contract, and the name in the package of the
   *         declaring contract for an imported one
   * @throws SchemaException if the name is not resolved
   */
  public String type(TypeExpr.Reference reference, Position position) {
    if (scope == null)
      return reference.name();
    TypeScope.Resolved resolved = scope.resolve(reference.qualifier(), reference.name(), position);
    if (resolved == null || !resolved.imported())
      return reference.name();
    return options.packageOf(resolved.owner()) + "." + resolved.name();
  }

  /**
   * @param enumName the name of an enum as a capability writes it, <code>Name</code> or <code>Contract.Name</code>
   * @param position where it was written
   * @return the Java class of the enum
   * @throws SchemaException if the name is not resolved
   */
  public String enumClass(String enumName, Position position) {
    String[] parts = TypeScope.split(enumName, position);
    return type(new TypeExpr.Reference(parts[0], parts[1]), position);
  }

  /**
   * @param written the name of an error as a method lists it or an error extends it, <code>Name</code> or
   *          <code>Contract.Name</code>
   * @param position where it was written
   * @return the full name of its exception class, in the package of the contract that declares it
   * @throws SchemaException if the name is not an error that the scope resolves
   */
  public String errorClass(String written, Position position) {
    if (scope == null) {
      String[] parts = TypeScope.split(written, position);
      return parts[1] + com.diamondq.tengri.schema.generator.errors.Errors.SUFFIX;
    }
    TypeScope.Resolved resolved = scope.error(written, position);
    if (resolved == null)
      throw new SchemaException(position, "The error '" + written + "' is not declared and no import lists it (ES-D4, ES-D29)");
    return errorClass(resolved);
  }

  /**
   * @param error an error that the scope resolved
   * @return the full name of its exception class
   */
  public String errorClass(TypeScope.Resolved error) {
    return options.packageOf(error.owner()) + "." + error.name() + com.diamondq.tengri.schema.generator.errors.Errors.SUFFIX;
  }

  /**
   * @param instance an <code>instance(Name)</code> type
   * @param text the type as written, for a message
   * @param position where it was written
   * @return the Java interface of the contract: the simple name for the contract itself, and the full name in its package
   *         for an imported one
   * @throws SchemaException if the name is neither the contract nor an import
   */
  public String contract(TypeExpr.Instance instance, String text, Position position) {
    if (scope == null)
      return instance.name();
    Schema contract = scope.contract(instance.name(), text, position);
    return contract == scope.schema() ? contract.name() : options.packageOf(contract) + "." + contract.name();
  }
}
