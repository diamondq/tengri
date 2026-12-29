package com.diamondq.tengri;

import dev.cel.bundle.Cel;
import dev.cel.bundle.CelFactory;
import dev.cel.common.CelAbstractSyntaxTree;
import dev.cel.common.CelValidationResult;
import dev.cel.common.ast.CelConstant;
import dev.cel.common.ast.CelExpr;
import dev.cel.common.types.CelType;
import dev.cel.common.types.SimpleType;
import dev.cel.common.values.CelByteString;
import dev.cel.common.values.NullValue;
import dev.cel.parser.CelMacro;
import dev.cel.parser.CelStandardMacro;
import dev.cel.runtime.CelRuntime.Program;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The rules of a record (ES-D15, JH-D25): a list of named CEL expressions that are all true for a valid record. The
 * checker takes a rule list and a map of name to value, so it is not tied to a record, and compiles each expression
 * once, when it is made. A generated record keeps one in a static field and calls {@link #check(Map)} from its
 * compact constructor, so a rule holds wherever the record is made, also when a binding reads it.
 *
 * <p>
 * The expression is over the names of the values, written bare. {@code has(name)} tests that an optional value is
 * present, and is false for a null and for an empty {@link Optional} alike; {@code has(a.b)} keeps its CEL meaning.
 * A Java value is a CEL value as {@link #toCel(Object)} says (JH-D25 point 4).
 * </p>
 */
public final class RecordRules {

  /**
   * One rule.
   *
   * @param name the name of the rule, used once in a record
   * @param expression the CEL expression, true for a valid value
   */
  public record Rule(String name, String expression) {
  }

  /**
   * The macro {@code has}, which also takes a bare name (the optional value of a record) and then tests that it is not
   * null; for a field selection it is the standard macro.
   */
  private static final CelMacro HAS = CelMacro.newGlobalMacro("has", 1, (factory, target, arguments) -> {
    CelExpr argument = arguments.get(0);
    if (argument.exprKind().getKind() == CelExpr.ExprKind.Kind.IDENT)
      return Optional.of(factory.newGlobalCall("_!=_", argument, factory.newConstant(CelConstant.ofValue(NullValue.NULL_VALUE))));
    return CelStandardMacro.HAS.getDefinition().getExpander().expandMacro(factory, target, arguments);
  });

  private static final Set<CelStandardMacro> STANDARD_MACROS = Set.of(CelStandardMacro.ALL, CelStandardMacro.EXISTS,
    CelStandardMacro.EXISTS_ONE, CelStandardMacro.MAP, CelStandardMacro.FILTER);

  private final String owner;
  private final List<Rule> rules;
  private final List<Program> programs;

  private RecordRules(String owner, List<Rule> rules, List<Program> programs) {
    this.owner = owner;
    this.rules = rules;
    this.programs = programs;
  }

  /**
   * Makes the rules of a record from alternating names and expressions; this is what the generated code calls.
   *
   * @param owner the name of the record, for the messages
   * @param names the names of the values that the expressions are over
   * @param namesAndExpressions the name of the first rule, its expression, the name of the second, and so on
   * @return the rules, with every expression compiled
   * @throws IllegalArgumentException if the list is not in pairs or an expression does not compile
   */
  public static RecordRules of(String owner, List<String> names, String... namesAndExpressions) {
    if (namesAndExpressions.length % 2 != 0)
      throw new IllegalArgumentException("The rules of " + owner + " are not in pairs of a name and an expression");
    List<Rule> list = new ArrayList<>();
    for (int i = 0; i < namesAndExpressions.length; i += 2)
      list.add(new Rule(namesAndExpressions[i], namesAndExpressions[i + 1]));
    return of(owner, names, list);
  }

  /**
   * @param owner the name of the record, for the messages
   * @param names the names of the values that the expressions are over
   * @param rules the rules
   * @return the rules, with every expression compiled; a value is bound as a dynamic value, because the types were
   *         checked when the schema was read
   * @throws IllegalArgumentException if an expression does not compile
   */
  public static RecordRules of(String owner, List<String> names, List<Rule> rules) {
    Map<String, CelType> types = new LinkedHashMap<>();
    for (String name : names)
      types.put(name, SimpleType.DYN);
    Cel cel = cel(types);
    List<Program> programs = new ArrayList<>();
    for (Rule rule : rules) {
      try {
        programs.add(cel.createProgram(cel.compile(rule.expression()).getAst()));
      }
      catch (Exception e) {
        throw new IllegalArgumentException("The rule '" + rule.name() + "' of " + owner + " does not compile: "
          + e.getMessage(), e);
      }
    }
    return new RecordRules(owner, List.copyOf(rules), programs);
  }

  /**
   * @return the rules, in the order written
   */
  public List<Rule> rules() {
    return rules;
  }

  /**
   * Checks the values against every rule, in the order written.
   *
   * @param values the name and value of each component; a null or an empty {@link Optional} is absent
   * @throws TengriInvalidCallException naming the first rule that is violated or cannot be evaluated
   */
  public void check(Map<String, ?> values) {
    Map<String, Object> variables = new LinkedHashMap<>();
    for (Map.Entry<String, ?> entry : values.entrySet())
      variables.put(entry.getKey(), toCel(entry.getValue()));
    for (int i = 0; i < rules.size(); i++) {
      Rule rule = rules.get(i);
      Object result;
      try {
        result = programs.get(i).eval(variables);
      }
      catch (Exception e) {
        throw new TengriInvalidCallException("The rule '" + rule.name() + "' of " + owner + " could not be evaluated: "
          + e.getMessage());
      }
      if (!Boolean.TRUE.equals(result))
        throw new TengriInvalidCallException("The rule '" + rule.name() + "' of " + owner + " is violated: "
          + rule.expression());
    }
  }

  /**
   * Checks a CEL expression against the types of the names that it may use (the type check that the schema reader makes,
   * JH-D25 point 3).
   *
   * @param variables the type of each name
   * @param expression the expression
   * @return the problem, or null if the expression is valid and its result is boolean
   */
  public static @Nullable String validate(Map<String, CelType> variables, String expression) {
    CelValidationResult result = cel(variables).compile(expression);
    if (result.hasError())
      return result.getErrorString();
    CelAbstractSyntaxTree ast;
    try {
      ast = result.getAst();
    }
    catch (Exception e) {
      return e.getMessage();
    }
    CelType type = ast.getResultType();
    if (!type.equals(SimpleType.BOOL) && !type.equals(SimpleType.DYN))
      return "the expression is " + type.name() + ", not bool";
    return null;
  }

  private static Cel cel(Map<String, CelType> variables) {
    var builder = CelFactory.standardCelBuilder().setStandardMacros(STANDARD_MACROS).addMacros(HAS);
    for (Map.Entry<String, CelType> variable : variables.entrySet())
      builder.addVar(variable.getKey(), variable.getValue());
    return builder.build();
  }

  /**
   * The value of a Java value in CEL (JH-D25 point 4): a {@code long} is an int, a {@code double} a double, and
   * {@code boolean}, {@code String}, {@code List}, {@code Map} and {@code byte[]} are their CEL types; a record is the
   * map of its fields, in which an absent field is left out; an enum is its name; a {@link Path} is its text; a null
   * and an empty {@link Optional} are the CEL null.
   *
   * @param value a Java value
   * @return the CEL value
   */
  public static Object toCel(@Nullable Object value) {
    if (value == null)
      return NullValue.NULL_VALUE;
    if (value instanceof Optional<?> optional)
      return optional.isPresent() ? toCel(optional.get()) : NullValue.NULL_VALUE;
    if (value instanceof Boolean || value instanceof Long || value instanceof Double || value instanceof String)
      return value;
    if (value instanceof Integer || value instanceof Short || value instanceof Byte)
      return ((Number) value).longValue();
    if (value instanceof Float f)
      return f.doubleValue();
    if (value instanceof byte[] bytes)
      return CelByteString.of(bytes);
    if (value instanceof Enum<?> e)
      return e.name();
    if (value instanceof Path path)
      return path.toString();
    if (value instanceof List<?> list) {
      List<Object> result = new ArrayList<>(list.size());
      for (Object element : list)
        result.add(toCel(element));
      return result;
    }
    if (value instanceof Map<?, ?> map) {
      Map<Object, Object> result = new LinkedHashMap<>();
      for (Map.Entry<?, ?> entry : map.entrySet())
        result.put(toCel(entry.getKey()), toCel(entry.getValue()));
      return result;
    }
    if (value.getClass().isRecord()) {
      Map<String, Object> fields = new HashMap<>();
      try {
        for (RecordComponent component : value.getClass().getRecordComponents()) {
          component.getAccessor().setAccessible(true);
          Object field = component.getAccessor().invoke(value);
          boolean absent = field == null || (field instanceof Optional<?> o && o.isEmpty());
          if (!absent)
            fields.put(component.getName(),
              componentToCel(component.getGenericType(), field, AnyCallCheck.declaredIn(value.getClass())));
        }
      }
      catch (ReflectiveOperationException e) {
        throw new IllegalStateException("A record cannot be read for a rule: " + e.getMessage(), e);
      }
      return fields;
    }
    throw new IllegalArgumentException("A value of " + value.getClass().getName() + " is not a value of a rule");
  }

  /**
   * The CEL value of a component of a nested record (JH-D35 point 3): a component of the type {@link Object} is an
   * {@code any}, so it is the pair {@code {type, value}} as in the rules of the record itself (JH-D25 point 4), also
   * inside an optional, a list and a map.
   */
  private static Object componentToCel(Type type, @Nullable Object value, Set<Class<?>> declared) {
    if (value == null)
      return NullValue.NULL_VALUE;
    if (type == Object.class) {
      Map<String, Object> pair = new LinkedHashMap<>();
      pair.put("type", TengriAny.tag(value, declared));
      pair.put("value", value);
      return toCel(pair);
    }
    if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw) {
      Type[] arguments = parameterized.getActualTypeArguments();
      if (raw == Optional.class && arguments.length == 1) {
        if (value instanceof Optional<?> optional)
          return optional.isPresent() ? componentToCel(arguments[0], optional.get(), declared) : NullValue.NULL_VALUE;
      }
      else if (raw == List.class && arguments.length == 1 && value instanceof List<?> list) {
        List<Object> result = new ArrayList<>(list.size());
        for (Object element : list)
          result.add(componentToCel(arguments[0], element, declared));
        return result;
      }
      else if (raw == Map.class && arguments.length == 2 && value instanceof Map<?, ?> map) {
        Map<Object, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet())
          result.put(toCel(entry.getKey()), componentToCel(arguments[1], entry.getValue(), declared));
        return result;
      }
    }
    return toCel(value);
  }
}
