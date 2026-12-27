package com.diamondq.tengri.schema.generator.types;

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
 * or an enum or record that the schema declares. A declared type may not be named like a primitive.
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
    for (TypeDecl type : schema.types()) {
      if (TypeExpr.Kind.of(type.name()) != null)
        throw new SchemaException(type.position(),
          "The type name '" + type.name() + "' is the name of a primitive (JH-D12, and JH-D13 for file)");
      declared.add(type.name());
    }
    for (TypeDecl type : schema.types())
      if (type instanceof RecordDecl record)
        for (FieldDecl field : record.fields())
          check(field.type(), field.position(), declared);
    schema.errors().forEach(error -> error.fields().forEach(field -> check(field.type(), field.position(), declared)));
    schema.capabilities().forEach(capability -> check(capability.type(), capability.position(), declared));
    for (MethodDecl method : schema.methods()) {
      for (ParameterDecl parameter : method.parameters())
        check(parameter.type(), parameter.position(), declared);
      if (method.output() instanceof MethodOutput.SingleOutput single)
        check(single.type(), method.position(), declared);
    }
  }

  /**
   * Parses a type and checks its references.
   *
   * @param text the type as written
   * @param position where it was read
   * @param declared the names of the declared enums and records
   * @return the parsed type
   * @throws SchemaException if the type is not allowed or names an undeclared type
   */
  public static TypeExpr check(String text, Position position, Set<String> declared) {
    TypeExpr expr = TypeParser.parse(text, position);
    references(expr, text, position, declared);
    return expr;
  }

  private static void references(TypeExpr expr, String text, Position position, Set<String> declared) {
    switch (expr) {
      case TypeExpr.Primitive p -> {
      }
      case TypeExpr.ListOf l -> references(l.element(), text, position, declared);
      case TypeExpr.MapOf m -> references(m.value(), text, position, declared);
      case TypeExpr.Optional o -> references(o.inner(), text, position, declared);
      case TypeExpr.Reference r -> {
        if (!declared.contains(r.name()))
          throw new SchemaException(position, "The type '" + text + "' names '" + r.name()
            + "', which is neither a primitive nor an enum or record that the schema declares (ES-D2, JH-D12)");
      }
    }
  }
}
