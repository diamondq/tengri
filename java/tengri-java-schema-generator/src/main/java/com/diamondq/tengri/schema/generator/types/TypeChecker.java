package com.diamondq.tengri.schema.generator.types;

import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.MethodOutput;
import com.diamondq.tengri.schema.generator.model.ParameterDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.Map;

/**
 * The check of every type expression of a schema (ES-D2, JH-D12): each one parses, and each name in it is a primitive
 * or an enum or record that the schema declares, or that one of its imports lists (bare) or that an imported contract
 * declares (<code>Contract.Name</code>, ES-D29). A declared type may not be named like a primitive. The key of a map is
 * text or an enum (ES-D22), declared or imported. <code>instance(Name)</code> may name the contract of the schema or an
 * imported one, and only as a result (ES-D32).
 */
public final class TypeChecker {

  private TypeChecker() {
  }

  /**
   * Checks a schema that imports nothing, or whose imports no name uses.
   *
   * @param schema the schema
   * @throws SchemaException for the first type that is not allowed or names an undeclared type
   */
  public static void check(Schema schema) {
    check(schema, Map.of());
  }

  /**
   * @param schema the schema
   * @param imported the contracts that it imports, by id, as loaded by <code>ImportLoader</code>
   * @throws SchemaException for the first type that is not allowed, names an undeclared type, or clashes with an import
   */
  public static void check(Schema schema, Map<String, Schema> imported) {
    check(schema, TypeScope.of(schema, imported));
  }

  /**
   * @param schema the schema
   * @param scope its scope
   * @throws SchemaException for the first type that is not allowed or names an undeclared type
   */
  public static void check(Schema schema, TypeScope scope) {
    for (TypeDecl type : schema.types())
      if (TypeExpr.Kind.of(type.name()) != null)
        throw new SchemaException(type.position(),
          "The type name '" + type.name() + "' is the name of a primitive (JH-D12, and JH-D13 for file)");
    for (TypeDecl type : schema.types())
      if (type instanceof RecordDecl record)
        for (FieldDecl field : record.fields())
          check(field.type(), field.position(), scope);
    schema.errors().forEach(error -> error.fields().forEach(field -> check(field.type(), field.position(), scope)));
    schema.capabilities().forEach(capability -> check(capability.type(), capability.position(), scope));
    for (MethodDecl method : schema.methods()) {
      for (ParameterDecl parameter : method.parameters())
        check(parameter.type(), parameter.position(), scope);
      if (method.output() instanceof MethodOutput.SingleOutput single)
        checkResult(single.type(), method.position(), scope);
    }
  }

  /**
   * Parses a type and checks its references.
   *
   * @param text the type as written
   * @param position where it was read
   * @param scope the names that the schema can write
   * @return the parsed type
   * @throws SchemaException if the type is not allowed or names an undeclared type
   */
  public static TypeExpr check(String text, Position position, TypeScope scope) {
    TypeExpr expr = TypeParser.parse(text, position);
    references(expr, text, position, scope);
    return expr;
  }

  private static void checkResult(String text, Position position, TypeScope scope) {
    TypeExpr expr = TypeParser.parse(text, position);
    TypeExpr inner = expr instanceof TypeExpr.Optional o ? o.inner() : expr;
    if (inner instanceof TypeExpr.Instance instance) {
      // ES-D20 point 2 as ES-D32 changes it: the contract of the schema, or an imported one.
      Schema contract = scope.contract(instance.name(), text, position);
      if (contract != scope.schema() && contract.methods().isEmpty())
        throw new SchemaException(position, "The type '" + text + "' names the contract '" + contract.id()
          + "', which has no methods, so it has no component to return (ES-D31 point 3, ES-D32)");
      return;
    }
    references(expr, text, position, scope);
  }

  private static void references(TypeExpr expr, String text, Position position, TypeScope scope) {
    switch (expr) {
      case TypeExpr.Primitive p -> {
      }
      case TypeExpr.ListOf l -> references(l.element(), text, position, scope);
      case TypeExpr.MapOf m -> {
        if (m.key() instanceof TypeExpr.Reference key) {
          TypeScope.Resolved resolved = scope.type(key, text, position);
          if (!(resolved.decl() instanceof EnumDecl))
            throw new SchemaException(position, "The type '" + text + "' uses '" + key.written()
              + "' as the key of a map, but the key of a map is text or an enum, and '" + key.written()
              + "' is not an enum that the schema declares or imports (ES-D22)");
        }
        references(m.value(), text, position, scope);
      }
      case TypeExpr.Optional o -> references(o.inner(), text, position, scope);
      case TypeExpr.Instance p -> throw new SchemaException(position, "The type '" + text
        + "' holds an instance, which is allowed only as the result of a method, plain or optional (ES-D20)");
      case TypeExpr.Reference r -> scope.type(r, text, position);
    }
  }
}
