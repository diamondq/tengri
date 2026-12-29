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
import java.util.HashSet;
import java.util.Set;

/**
 * The check of every type expression of a schema (ES-D2, JH-D12): each one parses, and each name in it is a primitive
 * or an enum or record that the schema declares. A declared type may not be named like a primitive. The key of a map is
 * text or an enum that the schema declares (ES-D22).
 */
public final class TypeChecker {

  private TypeChecker() {
  }

  /**
   * @param schema the schema
   * @throws SchemaException for the first type that is not allowed or names an undeclared type
   */
  public static void check(Schema schema) {
    Set<String> declared = new HashSet<>();
    Set<String> enums = new HashSet<>();
    for (TypeDecl type : schema.types()) {
      if (TypeExpr.Kind.of(type.name()) != null)
        throw new SchemaException(type.position(),
          "The type name '" + type.name() + "' is the name of a primitive (JH-D12, and JH-D13 for file)");
      declared.add(type.name());
      if (type instanceof EnumDecl)
        enums.add(type.name());
    }
    for (TypeDecl type : schema.types())
      if (type instanceof RecordDecl record)
        for (FieldDecl field : record.fields())
          check(field.type(), field.position(), declared, enums);
    schema.errors()
      .forEach(error -> error.fields().forEach(field -> check(field.type(), field.position(), declared, enums)));
    schema.capabilities().forEach(capability -> check(capability.type(), capability.position(), declared, enums));
    for (MethodDecl method : schema.methods()) {
      for (ParameterDecl parameter : method.parameters())
        check(parameter.type(), parameter.position(), declared, enums);
      if (method.output() instanceof MethodOutput.SingleOutput single)
        checkResult(single.type(), method.position(), declared, enums, schema.name());
    }
  }

  /**
   * Parses a type and checks its references.
   *
   * @param text the type as written
   * @param position where it was read
   * @param declared the names of the declared enums and records
   * @param enums the names of the declared enums, which a map may use as its key (ES-D22)
   * @return the parsed type
   * @throws SchemaException if the type is not allowed or names an undeclared type
   */
  public static TypeExpr check(String text, Position position, Set<String> declared, Set<String> enums) {
    TypeExpr expr = TypeParser.parse(text, position);
    references(expr, text, position, declared, enums);
    return expr;
  }

  private static void checkResult(String text, Position position, Set<String> declared, Set<String> enums,
    String contractName) {
    TypeExpr expr = TypeParser.parse(text, position);
    TypeExpr inner = expr instanceof TypeExpr.Optional o ? o.inner() : expr;
    if (inner instanceof TypeExpr.Instance instance) {
      // ES-D20 point 2: the instance is of the contract that the schema itself declares.
      if (!instance.name().equals(contractName))
        throw new SchemaException(position, "The type '" + text + "' names the contract '" + instance.name()
          + "', but a method may return only an instance of the contract that the schema declares, '" + contractName
          + "' (ES-D20)");
      return;
    }
    references(expr, text, position, declared, enums);
  }

  private static void references(TypeExpr expr, String text, Position position, Set<String> declared,
    Set<String> enums) {
    switch (expr) {
      case TypeExpr.Primitive p -> {
      }
      case TypeExpr.ListOf l -> references(l.element(), text, position, declared, enums);
      case TypeExpr.MapOf m -> {
        if (m.key() instanceof TypeExpr.Reference key) {
          references(key, text, position, declared, enums);
          if (!enums.contains(key.name()))
            throw new SchemaException(position, "The type '" + text + "' uses '" + key.name()
              + "' as the key of a map, but the key of a map is text or an enum, and '" + key.name()
              + "' is not an enum that the schema declares (ES-D22)");
        }
        references(m.value(), text, position, declared, enums);
      }
      case TypeExpr.Optional o -> references(o.inner(), text, position, declared, enums);
      case TypeExpr.Instance p -> throw new SchemaException(position, "The type '" + text
        + "' holds an instance, which is allowed only as the result of a method, plain or optional (ES-D20)");
      case TypeExpr.Reference r -> {
        if (!declared.contains(r.name()))
          throw new SchemaException(position, "The type '" + text + "' names '" + r.name()
            + "', which is neither a primitive nor an enum or record that the schema declares (ES-D2, JH-D12)");
      }
    }
  }
}
