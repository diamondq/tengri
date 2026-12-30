package com.diamondq.tengri.schema.generator.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.diamondq.tengri.schema.generator.JavaGenerator;
import com.diamondq.tengri.schema.generator.descriptor.Descriptor;
import com.diamondq.tengri.schema.generator.errors.Errors;
import com.diamondq.tengri.schema.generator.imports.ImportLoader;
import com.diamondq.tengri.schema.generator.imports.SearchPath;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeExpr;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import com.diamondq.tengri.schema.generator.reader.SchemaReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ES-D29 (a bare, a qualified and an aliased name), ES-D32 (<code>instance(...)</code> of an imported contract) and
 * ES-D33 (an imported capability enum), as the type check and the error check apply them.
 */
class ImportedNamesTest {

  private static final Position POS = new Position(1, 1);

  private static final String COMMON = """
    namespace: com.acme
    contract: Common
    types:
      Color: {enum: [red, green]}
      Point: {record: {x: int, y: int}}
    errors:
      Gone:
        checked: true
        message: gone
        fields: {what: text}
      Missing:
        extends: Gone
        message: missing
        fields: {where: text}
      Soft:
        checked: false
        message: soft
    """;

  private static final String ENGINE = """
    namespace: com.acme
    contract: Engine
    methods:
      run: {returns: text}
    """;

  private static Schema read(String yaml) {
    return SchemaReader.read(yaml);
  }

  private static Map<String, Schema> loaded(String... yamls) {
    Map<String, Schema> map = new LinkedHashMap<>();
    for (String yaml : yamls) {
      Schema schema = read(yaml);
      map.put(schema.id(), schema);
    }
    return map;
  }

  private static void check(String yaml, String... imported) {
    JavaGenerator.check(read(yaml), loaded(imported));
  }

  private static String refused(String yaml, String... imported) {
    return assertThrows(SchemaException.class, () -> check(yaml, imported)).getMessage();
  }

  private static String store(String imports, String body) {
    return "namespace: com.acme\ncontract: Store\nimports:\n" + imports + body;
  }

  @Test
  void es_d29_the_parser_keeps_the_qualifier_and_allows_one_period() {
    assertEquals(new TypeExpr.Reference("Common", "Color"), TypeParser.parse("Common.Color", POS));
    assertEquals(new TypeExpr.Reference(null, "Color"), TypeParser.parse("Color", POS));
    assertEquals(new TypeExpr.ListOf(new TypeExpr.Optional(new TypeExpr.Reference("C", "Color"))),
      TypeParser.parse("[ C.Color ? ]", POS));
    assertEquals(new TypeExpr.MapOf(new TypeExpr.Reference("C", "Color"), new TypeExpr.Primitive(TypeExpr.Kind.INT)),
      TypeParser.parse("{C.Color: int}", POS));
    for (String bad : List.of("A.B.C", "A.", ".B", "A..B", "A. B", "A .B", "{A.B.C: int}", "text.", "1.B"))
      assertThrows(SchemaException.class, () -> TypeParser.parse(bad, POS), bad);
    assertTrue(assertThrows(SchemaException.class, () -> TypeParser.parse("A.B.C", POS)).getMessage()
      .contains("at most one period"));
  }

  @Test
  void es_d29_a_listed_name_is_bare_and_any_name_is_qualified() {
    String yaml = store("  com.acme.common.Common: [Color]\n", """
      types:
        Pen: {record: {color: Color, other: Common.Color, at: Common.Point, many: "[Common.Point]"}}
      methods:
        get: {params: [{name: c, type: Color}], returns: Common.Point}
      """);
    check(yaml, COMMON);
    Schema schema = read(yaml);
    TypeScope scope = TypeScope.of(schema, loaded(COMMON));
    TypeScope.Resolved bare = scope.resolve(null, "Color", POS);
    TypeScope.Resolved qualified = scope.resolve("Common", "Color", POS);
    assertEquals("com.acme.common.Color", bare.id());
    assertEquals(bare.id(), qualified.id());
    assertTrue(bare.imported());
  }

  @Test
  void es_d29_a_name_that_the_key_alone_does_not_list_cannot_be_bare() {
    String message = refused(store("  com.acme.common.Common:\n", "types:\n  Pen: {record: {c: Color}}\n"), COMMON);
    assertTrue(message.contains("'Color'") && message.contains("lists in an import"), message);
    check(store("  com.acme.common.Common:\n", "types:\n  Pen: {record: {c: Common.Color}}\n"), COMMON);
  }

  @Test
  void es_d29_an_alias_is_the_qualifier_and_the_short_name_is_then_not() {
    String imports = "  com.acme.common.Common: {as: Cm, names: [Point]}\n";
    check(store(imports, "types:\n  Pen: {record: {c: Cm.Color, p: Point}}\n"), COMMON);
    String message = refused(store(imports, "types:\n  Pen: {record: {c: Common.Color}}\n"), COMMON);
    assertTrue(message.contains("imports no contract with that short name or alias"), message);
    assertTrue(message.contains("Common.Color"), message);
  }

  private static final String IMPORTS_OF_TWO =
    "  com.acme.common.Common:\n  com.other.common.Common: {as: OtherCommon}\n";

  private static String overloads(String firstType, String secondType) {
    return store(IMPORTS_OF_TWO, "methods:\n  a:\n    as: put\n    params: [{name: x, type: " + firstType + "}]\n"
      + "  b:\n    as: put\n    params: [{name: y, type: " + secondType + "}]\n");
  }

  @Test
  void jh_d30_overloads_of_two_imported_types_with_one_simple_name_are_accepted() {
    String other = COMMON.replace("namespace: com.acme", "namespace: com.other");
    check(overloads("Common.Point", "OtherCommon.Point"), COMMON, other);
  }

  @Test
  void jh_d30_overloads_of_one_imported_type_are_refused_and_the_message_shows_its_id() {
    String other = COMMON.replace("namespace: com.acme", "namespace: com.other");
    String yaml = store("  com.acme.common.Common: [Point]\n  com.other.common.Common: {as: OtherCommon}\n",
      "methods:\n  a:\n    as: put\n    params: [{name: x, type: Point}]\n"
        + "  b:\n    as: put\n    params: [{name: y, type: Common.Point}]\n");
    String message = refused(yaml, COMMON, other);
    assertTrue(message.contains("JH-D30") && message.contains("erasure") && message.contains("com.acme.common.Point"),
      message);
  }

  @Test
  void es_d29_two_commons_of_two_namespaces_are_two_types(@TempDir Path dir) throws IOException {
    String other = COMMON.replace("namespace: com.acme", "namespace: com.other");
    write(dir, "com.acme.common.Common", COMMON);
    write(dir, "com.other.common.Common", other);
    String yaml = store("  com.acme.common.Common:\n  com.other.common.Common: {as: OtherCommon}\n", """
      types:
        Pen: {record: {mine: Common.Color, theirs: OtherCommon.Color}}
      """);
    Schema schema = read(yaml);
    ImportLoader.Loaded loadedSchemas = ImportLoader.load(List.of(schema), SearchPath.of(List.of(dir)));
    JavaGenerator.check(schema, loadedSchemas.imported());
    TypeScope scope = TypeScope.of(schema, loadedSchemas.imported());
    TypeScope.Resolved mine = scope.resolve("Common", "Color", POS);
    TypeScope.Resolved theirs = scope.resolve("OtherCommon", "Color", POS);
    assertNotEquals(mine.id(), theirs.id());
    assertEquals("com.acme.common.Color", mine.id());
    assertEquals("com.other.common.Color", theirs.id());
  }

  @Test
  void es_d29_two_imports_with_one_short_name_and_no_alias_are_refused() {
    String other = COMMON.replace("namespace: com.acme", "namespace: com.other");
    String message = refused(store("  com.acme.common.Common:\n  com.other.common.Common:\n", ""), COMMON, other);
    assertTrue(message.contains("both written 'Common'") && message.contains("alias"), message);
    check(store("  com.acme.common.Common:\n  com.other.common.Common: {as: Oc}\n", ""), COMMON, other);
    // An alias that is the short name of another import is the same clash.
    refused(store("  com.acme.common.Common:\n  com.other.common.Other: {as: Common}\n", ""), COMMON);
  }

  @Test
  void es_d29_two_bare_names_that_clash_are_refused() {
    String other = COMMON.replace("namespace: com.acme", "namespace: com.other").replace("contract: Common",
      "contract: Other");
    String message = refused(
      store("  com.acme.common.Common: [Color]\n  com.other.other.Other: [Color]\n", ""), COMMON, other);
    assertTrue(message.contains("both list 'Color'"), message);
    String own = refused(store("  com.acme.common.Common: [Color]\n", "types:\n  Color: {enum: [a]}\n"), COMMON);
    assertTrue(own.contains("declares itself"), own);
    String error = refused(store("  com.acme.common.Common: [Gone]\n", "errors:\n  Gone: {checked: true, message: m}\n"), COMMON);
    assertTrue(error.contains("share one namespace"), error);
  }

  @Test
  void es_d29_a_qualified_name_of_a_contract_that_is_not_imported_names_the_missing_import() {
    String message = refused(store("  com.acme.common.Common:\n", "types:\n  Pen: {record: {c: Stuff.Color}}\n"),
      COMMON);
    assertTrue(message.contains("'Stuff.Color'") && message.contains("add the contract to 'imports:'"), message);
  }

  @Test
  void es_d29_a_qualified_name_that_the_contract_does_not_declare_is_refused() {
    String message = refused(store("  com.acme.common.Common:\n", "types:\n  Pen: {record: {c: Common.Nope}}\n"),
      COMMON);
    assertTrue(message.contains("does not declare") && message.contains("Nope"), message);
  }

  @Test
  void es_d29_imports_are_not_transitive() {
    String middle = """
      namespace: com.acme
      contract: Middle
      imports:
        com.acme.common.Common: [Color]
      types:
        Wrap: {record: {c: Color}}
      """;
    String message = refused(store("  com.acme.middle.Middle: [Wrap]\n", "types:\n  Pen: {record: {c: Color}}\n"),
      middle, COMMON);
    assertTrue(message.contains("'Color'"), message);
    check(store("  com.acme.middle.Middle: [Wrap]\n", "types:\n  Pen: {record: {w: Wrap}}\n"), middle, COMMON);
  }

  @Test
  void es_d29_an_error_is_not_a_type_and_a_type_is_not_an_error() {
    String message = refused(store("  com.acme.common.Common: [Gone]\n", "types:\n  Pen: {record: {c: Gone}}\n"),
      COMMON);
    assertTrue(message.contains("is an error and not an enum or a record"), message);
    String reverse = refused(store("  com.acme.common.Common: [Color]\n", "methods:\n  m: {errors: [Color]}\n"),
      COMMON);
    assertTrue(reverse.contains("not an error"), reverse);
  }

  @Test
  void es_d29_a_map_may_be_keyed_by_an_imported_enum_and_not_by_an_imported_record() {
    check(store("  com.acme.common.Common: [Color]\n",
      "types:\n  Pen: {record: {a: \"{Color: int}\", b: \"{Common.Color: [Common.Point]}\"}}\n"), COMMON);
    String message = refused(
      store("  com.acme.common.Common:\n", "types:\n  Pen: {record: {a: \"{Common.Point: int}\"}}\n"), COMMON);
    assertTrue(message.contains("ES-D22") && message.contains("Common.Point"), message);
  }

  @Test
  void es_d29_an_imported_error_may_be_raised_bare_or_qualified() {
    String imports = "  com.acme.common.Common: [Gone]\n";
    check(store(imports, "methods:\n  a: {errors: [Gone]}\n  b: {errors: [Common.Soft, TengriError]}\n"), COMMON);
    String again = refused(store(imports, "methods:\n  a: {errors: [Gone, Common.Gone]}\n"), COMMON);
    assertTrue(again.contains("more than once"), again);
    String unknown = refused(store(imports, "methods:\n  a: {errors: [Common.Nope]}\n"), COMMON);
    assertTrue(unknown.contains("Nope"), unknown);
    String notImported = refused(store(imports, "methods:\n  a: {errors: [Other.Gone]}\n"), COMMON);
    assertTrue(notImported.contains("imports no contract"), notImported);
  }

  @Test
  void es_d29_an_error_may_extend_an_imported_error_and_its_family_is_read() {
    String yaml = store("  com.acme.common.Common: [Gone]\n", """
      errors:
        Lost:
          extends: Common.Missing
          message: lost
          fields: {since: text}
        Late:
          extends: Gone
          checked: true
          message: late
          fields: {days: int}
      methods:
        m: {errors: [Lost, Late]}
      """);
    check(yaml, COMMON);
    Schema schema = read(yaml);
    Map<String, Schema> imported = loaded(COMMON);
    TypeScope scope = TypeScope.of(schema, imported);
    ErrorDecl lost = schema.errors().get(0);
    TypeScope.Resolved base = Errors.baseOf(scope, new TypeScope.Resolved(schema, "Lost", lost, false));
    assertEquals("com.acme.common.Missing", base.id());
    assertEquals(List.of("what", "where"), Errors.allFields(scope, base).stream().map(f -> f.name()).toList());
    assertTrue(Errors.isChecked(scope, new TypeScope.Resolved(schema, "Lost", lost, false)));
    // A stated checked that the imported root contradicts is refused.
    String message = refused(store("  com.acme.common.Common: [Gone]\n",
      "errors:\n  Wrong: {extends: Gone, checked: false, message: m}\n"), COMMON);
    assertTrue(message.contains("says checked: false") && message.contains("ES-D16"), message);
    // A field of the imported family may not be repeated.
    String repeated = refused(store("  com.acme.common.Common: [Gone]\n",
      "errors:\n  Again: {extends: Gone, message: m, fields: {what: text}}\n"), COMMON);
    assertTrue(repeated.contains("repeats a field of a base error"), repeated);
    String missing = refused(store("  com.acme.common.Common:\n", "errors:\n  Bad: {extends: Common.Nope, message: m}\n"),
      COMMON);
    assertTrue(missing.contains("Nope"), missing);
  }

  @Test
  void es_d29_a_base_error_that_is_nowhere_is_still_refused() {
    SchemaException e = assertThrows(SchemaException.class,
      () -> read("namespace: com.acme\ncontract: Store\nerrors:\n  Bad: {extends: Nope, message: m}\n"));
    assertTrue(e.getMessage().contains("does not declare"), e.getMessage());
    String message = refused("namespace: com.acme\ncontract: Store\nerrors:\n  Bad: {extends: Other.Nope, message: m}\n");
    assertTrue(message.contains("imports no contract"), message);
  }

  @Test
  void es_d32_instance_may_name_the_own_contract_or_an_imported_one() {
    String imports = "  com.acme.engine.Engine:\n";
    check(store(imports, "methods:\n  a: {returns: \"instance(Store)\"}\n  b: {returns: \"instance(Engine)?\"}\n"),
      ENGINE);
    check(store("  com.acme.engine.Engine: {as: Motor}\n", "methods:\n  b: {returns: \"instance(Motor)\"}\n"), ENGINE);
  }

  @Test
  void es_d32_an_instance_stays_a_result_only() {
    String imports = "  com.acme.engine.Engine:\n";
    String param = refused(store(imports, "methods:\n  a: {params: [{name: e, type: \"instance(Engine)\"}]}\n"), ENGINE);
    assertTrue(param.contains("only as the result of a method"), param);
    String field = refused(store(imports, "types:\n  Pen: {record: {e: \"[instance(Engine)]\"}}\n"), ENGINE);
    assertTrue(field.contains("only as the result of a method"), field);
  }

  @Test
  void es_d32_a_contract_name_alone_is_not_a_type_and_an_unknown_contract_is_refused() {
    String imports = "  com.acme.engine.Engine:\n";
    String alone = refused(store(imports, "methods:\n  a: {returns: Engine}\n"), ENGINE);
    assertTrue(alone.contains("Engine"), alone);
    String unknown = refused(store(imports, "methods:\n  a: {returns: \"instance(Wheel)\"}\n"), ENGINE);
    assertTrue(unknown.contains("'Wheel'") && unknown.contains("ES-D32"), unknown);
    String long_ = refused(store(imports, "methods:\n  a: {returns: \"instance(Engine)\"}\n"));
    assertTrue(long_.contains("not loaded"), long_);
  }

  @Test
  void es_d32_a_contract_with_no_methods_has_no_component_to_return() {
    String message = refused(store("  com.acme.common.Common:\n", "methods:\n  a: {returns: \"instance(Common)\"}\n"),
      COMMON);
    assertTrue(message.contains("has no methods"), message);
  }

  @Test
  void es_d32_a_name_that_is_the_own_contract_and_an_import_is_ambiguous() {
    String other = ENGINE.replace("namespace: com.acme", "namespace: com.other").replace("contract: Engine",
      "contract: Store");
    String message = refused(store("  com.other.store.Store:\n", "methods:\n  a: {returns: \"instance(Store)\"}\n"),
      other);
    assertTrue(message.contains("give the import an alias"), message);
  }

  private static final String CAPS = """
    capabilities:
      kind: Color
      kinds: "[Common.Color]"
      maybe: "Common.Color?"
    """;

  @Test
  void es_d33_a_capability_may_have_an_imported_enum_or_a_list_of_one() {
    check(store("  com.acme.common.Common: [Color]\n", CAPS.replace("kind: Color", "kind: Color")), COMMON);
    check(store("  com.acme.common.Common:\n", CAPS.replace("kind: Color", "kind: Common.Color")), COMMON);
    check(store("  com.acme.common.Common: {as: Cm}\n", CAPS.replace("Common.", "Cm.").replace("kind: Color",
      "kind: Cm.Color")), COMMON);
  }

  @Test
  void es_d33_a_capability_may_not_be_an_imported_record_or_an_unknown_name() {
    String record = refused(store("  com.acme.common.Common: [Point]\n", "capabilities:\n  p: Point\n"), COMMON);
    assertTrue(record.contains("not an enum") && record.contains("ES-D33"), record);
    String unknown = refused(store("  com.acme.common.Common:\n", "capabilities:\n  p: Other.Color\n"), COMMON);
    assertTrue(unknown.contains("imports no contract"), unknown);
  }

  @Test
  void es_d33_the_filter_checks_a_descriptor_against_the_values_of_the_imported_enum() {
    Schema schema = read(store("  com.acme.common.Common: [Color]\n",
      "capabilities:\n  kind: Color\n  kinds: \"[Common.Color]\"\n"));
    Map<String, Schema> imported = loaded(COMMON);
    new Descriptor("p", "com.acme.store.Store", Map.of("kind", "red", "kinds", List.of("green", "red"))).check(schema, imported);
    SchemaException one = assertThrows(SchemaException.class,
      () -> new Descriptor("p", "com.acme.store.Store", Map.of("kind", "blue", "kinds", List.of("red"))).check(schema, imported));
    assertTrue(one.getMessage().contains("not a value of the enum 'Color'"), one.getMessage());
    SchemaException many = assertThrows(SchemaException.class,
      () -> new Descriptor("p", "com.acme.store.Store", Map.of("kind", "red", "kinds", List.of("pink"))).check(schema, imported));
    assertTrue(many.getMessage().contains("pink"), many.getMessage());
    // Without the loaded contract the enum cannot be resolved.
    assertThrows(SchemaException.class,
      () -> new Descriptor("p", "com.acme.store.Store", Map.of("kind", "red", "kinds", List.of("red"))).check(schema));
  }

  @Test
  void es_d33_a_rule_on_a_record_sees_an_imported_enum_as_its_name() {
    check(store("  com.acme.common.Common: [Color]\n", """
      types:
        Pen:
          record:
            color: Color
          rules:
            - isRed: "color == 'red'"
      """), COMMON);
  }

  private static void write(Path folder, String id, String yaml) throws IOException {
    Path file = folder.resolve(id.replace('.', '/') + ".yaml");
    Files.createDirectories(file.getParent());
    Files.writeString(file, yaml, StandardCharsets.UTF_8);
  }
}
