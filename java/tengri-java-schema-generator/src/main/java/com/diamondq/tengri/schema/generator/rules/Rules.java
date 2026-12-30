package com.diamondq.tengri.schema.generator.rules;

import com.diamondq.tengri.RecordRules;
import com.diamondq.tengri.schema.generator.capabilities.Capabilities;
import com.diamondq.tengri.schema.generator.capabilities.CapabilityType;
import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.RuleDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import com.diamondq.tengri.schema.generator.types.TypeScope;
import dev.cel.common.types.CelType;
import dev.cel.common.types.ListType;
import dev.cel.common.types.MapType;
import dev.cel.common.types.NullableType;
import dev.cel.common.types.SimpleType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * The type check of the rules of every record of a schema (ES-D15 point 2, JH-D25 point 3). It uses the CEL engine of
 * the core API: each expression is checked against the types of the fields, written bare, and a rule that names an
 * unknown field, does not parse or is not boolean is refused with the position of the expression.
 *
 * <p>
 * A field is a CEL value as JH-D25 point 4 says: <code>int</code> is an int, <code>float</code> a double, <code>text</code> and
 * <code>file</code> a string, an enum its name (a string), a record a map of string to dynamic values. A field that
 * is optional is a nullable value when its type is a primitive and a dynamic value otherwise, and is tested with
 * <code>has(field)</code>.
 * </p>
 */
public final class Rules {

  private Rules() {
  }

  /**
   * @param schema the schema, whose types were checked
   * @throws SchemaException for the first rule that is not valid
   */
  public static void check(Schema schema) {
    check(schema, TypeScope.of(schema, Map.of()));
  }

  /**
   * @param schema the schema, whose types were checked
   * @param scope its scope: a field may have an enum or a record that the schema imports (ES-D29)
   * @throws SchemaException for the first rule that is not valid
   */
  public static void check(Schema schema, TypeScope scope) {
    Function<TypeExpr.Reference, TypeDecl> declared = r -> {
      TypeScope.Resolved resolved = scope.resolve(r.qualifier(), r.name(), null);
      return resolved != null && resolved.decl() instanceof TypeDecl t ? t : null;
    };
    checkCapabilityRules(schema);
    for (TypeDecl type : schema.types()) {
      if (!(type instanceof RecordDecl record) || record.rules().isEmpty())
        continue;
      Map<String, CelType> variables = new LinkedHashMap<>();
      for (FieldDecl field : record.fields())
        variables.put(field.name(), celType(TypeParser.parse(field.type(), field.position()), declared, false));
      for (RuleDecl rule : record.rules()) {
        String problem = RecordRules.validate(variables, rule.expression());
        if (problem != null)
          throw new SchemaException(rule.position(), "The rule '" + rule.name() + "' of the record '" + record.name()
            + "' is not valid (ES-D15): " + problem.strip());
      }
    }
  }

  /**
   * The type check of <code>capabilityRules</code> (ES-D25 point 2): each expression is over the names of the
   * capabilities, written bare. A capability is a bool, an int, a string (text, or the name of an enum) or a list of
   * strings, and an optional one (ES-D26) is a nullable value, tested with <code>has(name)</code>.
   */
  private static void checkCapabilityRules(Schema schema) {
    if (schema.capabilityRules().isEmpty())
      return;
    Map<String, CelType> variables = new LinkedHashMap<>();
    for (CapabilityDecl capability : schema.capabilities()) {
      CelType type = switch (Capabilities.typeOf(capability)) {
        case BOOL -> SimpleType.BOOL;
        case INT -> SimpleType.INT;
        case TEXT, ENUM -> SimpleType.STRING;
        case TEXT_LIST, ENUM_LIST -> ListType.create(SimpleType.STRING);
      };
      variables.put(capability.name(),
        CapabilityType.isOptional(capability.type()) ? NullableType.create(type) : type);
    }
    for (RuleDecl rule : schema.capabilityRules()) {
      String problem = RecordRules.validate(variables, rule.expression());
      if (problem != null)
        throw new SchemaException(rule.position(), "The rule '" + rule.name() + "' of 'capabilityRules' of the contract '"
          + schema.name() + "' is not valid (ES-D25): " + problem.strip());
    }
  }

  private static CelType celType(TypeExpr expr, Function<TypeExpr.Reference, TypeDecl> declared, boolean nested) {
    return switch (expr) {
      case TypeExpr.Primitive p -> switch (p.kind()) {
        case BOOL -> SimpleType.BOOL;
        case INT -> SimpleType.INT;
        case FLOAT -> SimpleType.DOUBLE;
        case TEXT, FILE -> SimpleType.STRING;
        case BYTES -> SimpleType.BYTES;
        // ES-D23 point 5, ES-D15 point 2: an any is the pair {type, value}.
        case ANY -> MapType.create(SimpleType.STRING, SimpleType.DYN);
      };
      case TypeExpr.ListOf l -> ListType.create(celType(l.element(), declared, true));
      case TypeExpr.MapOf m -> MapType.create(celType(m.key(), declared, true), celType(m.value(), declared, true));
      case TypeExpr.Optional o -> {
        CelType inner = celType(o.inner(), declared, true);
        yield nested || !(o.inner() instanceof TypeExpr.Primitive p && p.kind() != TypeExpr.Kind.ANY) ? SimpleType.DYN : NullableType.create(inner);
      }
      case TypeExpr.Reference r -> declared.apply(r) instanceof EnumDecl ? SimpleType.STRING
        : MapType.create(SimpleType.STRING, SimpleType.DYN);
      case TypeExpr.Instance p -> SimpleType.DYN;
    };
  }
}
