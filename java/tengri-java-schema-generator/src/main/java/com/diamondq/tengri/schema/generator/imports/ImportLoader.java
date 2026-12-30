package com.diamondq.tengri.schema.generator.imports;

import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.ImportDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.MethodOutput;
import com.diamondq.tengri.schema.generator.model.ParameterDecl;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.types.TypeParser;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads the contracts that a schema imports from a search path (ES-D31, JH-D45).
 *
 * <p>
 * All declarations are loaded first and linked after: a contract is put in the table before its own imports are
 * followed, so a cycle ends. The cycles are then checked on the imports that are used by value, which are the imports
 * that list names or that write a qualified name. A cycle of those is an error. An import that is used only in
 * <code>instance(...)</code> results is no edge, so a cycle through such results is allowed.
 * </p>
 */
public final class ImportLoader {

  /**
   * The contracts that were loaded.
   *
   * @param roots the contracts to generate, in the order given
   * @param imported the contracts that they import, directly or through other imports, by id; none of them is
   *          generated (JH-D45 point 1)
   */
  public record Loaded(List<Schema> roots, Map<String, Schema> imported) {

    public Loaded {
      roots = List.copyOf(roots);
      imported = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(imported));
    }
  }

  private ImportLoader() {
  }

  /**
   * Loads the imports of the contracts to generate.
   *
   * @param roots the contracts to generate
   * @param path the search path, which only resolves imports
   * @return the contracts loaded
   * @throws SchemaException a contract or a name is missing, two files for one id differ, or a cycle goes through
   *           types and errors
   * @throws IOException a file of the path cannot be read
   */
  public static Loaded load(List<Schema> roots, SearchPath path) throws IOException {
    Map<String, Schema> all = new LinkedHashMap<>();
    Set<String> rootIds = new HashSet<>();
    for (Schema root : roots) {
      if (all.put(root.id(), root) != null) {
        throw new SchemaException(root.position(), "The contract '" + root.id() + "' is given twice");
      }
      rootIds.add(root.id());
    }
    Deque<Schema> pending = new ArrayDeque<>(roots);
    while (!pending.isEmpty()) {
      Schema schema = pending.removeFirst();
      for (ImportDecl imp : schema.imports()) {
        if (!all.containsKey(imp.contractId())) {
          Schema found = find(schema, imp, path);
          all.put(found.id(), found);
          pending.addLast(found);
        }
      }
    }
    for (Schema schema : all.values()) {
      for (ImportDecl imp : schema.imports()) {
        checkNames(schema, imp, all.get(imp.contractId()));
      }
    }
    checkCycles(all);
    Map<String, Schema> imported = new LinkedHashMap<>();
    all.forEach((id, schema) -> {
      if (!rootIds.contains(id)) {
        imported.put(id, schema);
      }
    });
    return new Loaded(roots, imported);
  }

  private static Schema find(Schema importer, ImportDecl imp, SearchPath path) throws IOException {
    String relative = imp.contractId().replace('.', '/') + ".yaml";
    List<SearchPath.Found> found = path.findAll(relative);
    String names = imp.listsNames() ? " (it takes " + imp.names() + ")" : "";
    if (found.isEmpty()) {
      throw new SchemaException(imp.position(), "The contract '" + imp.contractId() + "' that '" + importer.id()
        + "' imports" + names + " is not on the search path " + path + ": no entry has '" + relative + "' (ES-D31)");
    }
    SearchPath.Found first = found.get(0);
    for (SearchPath.Found other : found.subList(1, found.size())) {
      if (!Arrays.equals(first.content(), other.content())) {
        throw new SchemaException(imp.position(), "The contract '" + imp.contractId() + "' is on the search path twice,"
          + " in '" + first.entry() + "' and in '" + other.entry() + "', and the two files differ (JH-D45)");
      }
    }
    try {
      return SchemaReader.read(new String(first.content(), StandardCharsets.UTF_8), relative);
    }
    catch (SchemaException e) {
      throw new SchemaException(imp.position(), "The contract '" + imp.contractId() + "' in '" + first.entry()
        + "' is refused: " + e.getMessage());
    }
  }

  private static void checkNames(Schema importer, ImportDecl imp, Schema target) {
    Set<String> declared = new HashSet<>();
    target.types().forEach(t -> declared.add(t.name()));
    target.errors().forEach(e -> declared.add(e.name()));
    for (String name : imp.names()) {
      if (!declared.contains(name)) {
        throw new SchemaException(imp.position(), "The contract '" + target.id() + "' that '" + importer.id()
          + "' imports does not declare the type or error '" + name + "' (ES-D31)");
      }
    }
  }

  private static void checkCycles(Map<String, Schema> all) {
    Map<String, List<ImportDecl>> edges = new LinkedHashMap<>();
    all.forEach((id, schema) -> edges.put(id, schema.imports().stream().filter(i -> usedByValue(schema, i)).toList()));
    Set<String> done = new HashSet<>();
    for (String start : all.keySet()) {
      walk(start, new ArrayList<>(), edges, done, all);
    }
  }

  private static void walk(String id, List<String> stack, Map<String, List<ImportDecl>> edges, Set<String> done,
    Map<String, Schema> all) {
    if (done.contains(id)) {
      return;
    }
    stack.add(id);
    for (ImportDecl imp : edges.get(id)) {
      int at = stack.indexOf(imp.contractId());
      if (at >= 0) {
        List<String> cycle = new ArrayList<>(stack.subList(at, stack.size()));
        cycle.add(imp.contractId());
        throw new SchemaException(imp.position(), "The contracts " + String.join(" -> ", cycle) + " import each other in"
          + " a cycle through types and errors, which are used by value (ES-D31); only a cycle through"
          + " 'instance(...)' results is allowed");
      }
      walk(imp.contractId(), stack, edges, done, all);
    }
    stack.remove(stack.size() - 1);
    done.add(id);
  }

  /** An import is used by value when it lists names or when a type, an error name or an extends writes its qualifier. */
  private static boolean usedByValue(Schema schema, ImportDecl imp) {
    if (imp.listsNames()) {
      return true;
    }
    for (String text : typeTexts(schema)) {
      TypeExpr expr;
      try {
        expr = TypeParser.parse(text, imp.position());
      }
      catch (SchemaException e) {
        // A type that does not parse is reported by the type check, not by the loader.
        continue;
      }
      if (qualifies(expr, imp)) {
        return true;
      }
    }
    return false;
  }

  /** Whether a parsed type writes a name qualified with the import; an <code>instance(...)</code> holds no name. */
  private static boolean qualifies(TypeExpr expr, ImportDecl imp) {
    return switch (expr) {
      case TypeExpr.Primitive p -> false;
      case TypeExpr.Instance i -> false;
      case TypeExpr.ListOf l -> qualifies(l.element(), imp);
      case TypeExpr.Optional o -> qualifies(o.inner(), imp);
      case TypeExpr.MapOf m -> qualifies(m.key(), imp) || qualifies(m.value(), imp);
      case TypeExpr.Reference r -> r.qualifier() != null && imp.isQualifier(r.qualifier());
    };
  }

  private static List<String> typeTexts(Schema schema) {
    List<String> texts = new ArrayList<>();
    for (TypeDecl type : schema.types()) {
      if (type instanceof RecordDecl record) {
        record.fields().forEach(f -> texts.add(f.type()));
      }
    }
    for (ErrorDecl error : schema.errors()) {
      error.fields().forEach((FieldDecl f) -> texts.add(f.type()));
      if (error.extendsName() != null) {
        texts.add(error.extendsName());
      }
    }
    for (CapabilityDecl capability : schema.capabilities()) {
      texts.add(capability.type());
    }
    for (MethodDecl method : schema.methods()) {
      for (ParameterDecl parameter : method.parameters()) {
        texts.add(parameter.type());
      }
      if (method.output() instanceof MethodOutput.SingleOutput single) {
        texts.add(single.type());
      }
      texts.addAll(method.errors());
    }
    return texts;
  }
}
