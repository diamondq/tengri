package com.diamondq.tengri.schema.generator.reader;

import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.ErrorDecl;
import com.diamondq.tengri.schema.generator.model.FieldDecl;
import com.diamondq.tengri.schema.generator.model.ImportDecl;
import com.diamondq.tengri.schema.generator.model.MethodDecl;
import com.diamondq.tengri.schema.generator.model.MethodOutput;
import com.diamondq.tengri.schema.generator.model.ParameterDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.RecordDecl;
import com.diamondq.tengri.schema.generator.model.RuleDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.model.TypeDecl;
import com.diamondq.tengri.schema.generator.errors.Errors;
import com.diamondq.tengri.schema.generator.names.Names;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/**
 * Reads a contract schema written in YAML into the model (ES-D1).
 *
 * <p>
 * The shape is:
 * </p>
 *
 * <pre>
 * namespace: com.acme
 * contract: Name
 * types:
 *   Color: {enum: [red, green]}
 *   Point: {record: {x: int, y: int}}
 * errors:
 *   NotFound: {checked: true, message: "text", fields: {id: text}}
 * capabilities:
 *   maxItems: int
 * methods:
 *   find:
 *     params: [{name: id, type: text, optional: false}]
 *     returns: Point
 *     errors: [NotFound]
 * </pre>
 *
 * <p>
 * The reader checks the shape only. The names, the value types and the references between elements are checked by the
 * stages that own them.
 * </p>
 */
public final class SchemaReader {

  /** A namespace (ES-D30 point 1): dotted, lower-case ASCII letters and digits, a period between segments. */
  private static final java.util.regex.Pattern NAMESPACE = java.util.regex.Pattern.compile("[a-z0-9]+(\\.[a-z0-9]+)*");

  private SchemaReader() {
  }

  /**
   * Reads a schema file.
   *
   * @param file the file, in UTF-8
   * @return the schema
   * @throws SchemaException the file is not YAML or breaks the shape
   * @throws IOException the file cannot be read
   */
  public static Schema read(Path file) throws IOException {
    Schema schema = read(Files.readString(file, StandardCharsets.UTF_8));
    // ES-D30 point 4: the path ends with the id as folders. The folder that holds it is not known here.
    String path = file.toAbsolutePath().normalize().toString().replace('\\', '/');
    if (!path.endsWith("/" + schema.path())) {
      throw new SchemaException(schema.position(), "The path '" + file + "' of the schema file does not agree with its"
        + " namespace and contract: for the id '" + schema.id() + "' it ends with '" + schema.path() + "' (ES-D30)");
    }
    return schema;
  }

  /**
   * Reads a schema from text and checks the path of its file (ES-D30 point 4).
   *
   * @param yaml the YAML text
   * @param path the path of the file in its folder or zip, with <code>/</code> as the separator
   * @return the schema
   * @throws SchemaException the text is not YAML, breaks the shape, or the path does not agree with the id
   */
  public static Schema read(String yaml, String path) {
    Schema schema = read(yaml);
    checkPath(schema, path);
    return schema;
  }

  /**
   * Reads a schema from text.
   *
   * @param yaml the YAML text
   * @return the schema
   * @throws SchemaException the text is not YAML or breaks the shape
   */
  public static Schema read(String yaml) {
    return read(new StringReader(yaml));
  }

  /**
   * Reads a schema from a reader.
   *
   * @param reader the YAML text
   * @return the schema
   * @throws SchemaException the text is not YAML or breaks the shape
   */
  public static Schema read(Reader reader) {
    Node root;
    try {
      LoaderOptions options = new LoaderOptions();
      options.setAllowDuplicateKeys(false);
      options.setProcessComments(false);
      root = new Yaml(options).compose(reader);
    }
    catch (MarkedYAMLException e) {
      Mark mark = e.getProblemMark() != null ? e.getProblemMark() : e.getContextMark();
      String problem = e.getProblem() != null ? e.getProblem() : e.getMessage();
      throw new SchemaException(mark != null ? position(mark) : new Position(1, 1), "not valid YAML: " + problem);
    }
    catch (YAMLException e) {
      throw new SchemaException(new Position(1, 1), "not valid YAML: " + e.getMessage());
    }
    if (root == null) {
      throw new SchemaException(new Position(1, 1), "the schema is empty");
    }
    return readSchema(root);
  }

  private static Position position(Mark mark) {
    return new Position(mark.getLine() + 1, mark.getColumn() + 1);
  }

  private static Position position(Node node) {
    return position(node.getStartMark());
  }

  private static SchemaException fault(Node node, String problem) {
    return new SchemaException(position(node), problem);
  }

  private static Schema readSchema(Node root) {
    Map<String, Node> keys = mapping(root, "the schema",
      Set.of("namespace", "contract", "imports", "types", "errors", "capabilities", "capabilityRules", "methods"));
    // ES-D30 point 1: the namespace is required, with no default, and comes before the contract.
    Node namespaceNode = keys.get("namespace");
    if (namespaceNode == null) {
      throw fault(root, "the schema has no 'namespace' (ES-D30): write 'namespace:' with a dotted name of lower-case"
        + " letters and digits, before 'contract:'; there is no default");
    }
    Node nameNode = keys.get("contract");
    if (nameNode == null) {
      throw fault(root, "the schema has no 'contract' (the name of the contract)");
    }
    String namespace = scalar(namespaceNode, "'namespace'");
    if (!NAMESPACE.matcher(namespace).matches()) {
      throw fault(namespaceNode, "the namespace '" + namespace + "' is invalid (ES-D30): it is dotted, in lower-case"
        + " ASCII letters and digits, with a period between segments");
    }
    if (position(namespaceNode).line() > position(nameNode).line()
      || (position(namespaceNode).line() == position(nameNode).line()
        && position(namespaceNode).column() > position(nameNode).column())) {
      throw fault(namespaceNode, "'namespace' comes after 'contract', but it comes first (ES-D30)");
    }
    String name = scalar(nameNode, "'contract'");
    List<ImportDecl> imports = keys.containsKey("imports") ? readImports(keys.get("imports")) : List.of();
    List<TypeDecl> types = new ArrayList<>();
    List<RawError> rawErrors = new ArrayList<>();
    List<CapabilityDecl> capabilities = new ArrayList<>();
    List<MethodDecl> methods = new ArrayList<>();
    if (keys.containsKey("types")) {
      for (Map.Entry<String, Node> entry : entries(keys.get("types"), "'types'").entrySet()) {
        types.add(readType(entry.getKey(), entry.getValue()));
      }
    }
    if (keys.containsKey("errors")) {
      for (Map.Entry<String, Node> entry : entries(keys.get("errors"), "'errors'").entrySet()) {
        rawErrors.add(readError(entry.getKey(), entry.getValue()));
      }
    }
    List<ErrorDecl> errors = resolveErrors(rawErrors, imports);
    if (keys.containsKey("capabilities")) {
      for (Map.Entry<String, Node> entry : entries(keys.get("capabilities"), "'capabilities'").entrySet()) {
        capabilities.add(new CapabilityDecl(entry.getKey(), scalar(entry.getValue(), "the type of a capability"),
          position(entry.getValue())));
      }
    }
    if (keys.containsKey("methods")) {
      for (Map.Entry<String, Node> entry : entries(keys.get("methods"), "'methods'").entrySet()) {
        methods.add(readMethod(entry.getKey(), entry.getValue()));
      }
    }
    // ES-D25 points 1 and 2: the rules on the capabilities, which need capabilities.
    List<RuleDecl> capabilityRules = List.of();
    if (keys.containsKey("capabilityRules")) {
      Node rules = keys.get("capabilityRules");
      if (capabilities.isEmpty()) {
        throw fault(rules, "'capabilityRules' is given, but the contract declares no capabilities (ES-D25)");
      }
      capabilityRules = rules("'capabilityRules'", "a rule of 'capabilityRules'", "the name of a rule of 'capabilityRules'",
        "in 'capabilityRules', and a rule name is used once in the list (ES-D25)", rules);
    }
    checkOverloads(methods);
    return new Schema(namespace, name, imports, types, errors, capabilities, methods, capabilityRules, position(root));
  }

  /** An id of a contract (ES-D30): periods between segments of letters, digits and underscores. */
  private static final java.util.regex.Pattern CONTRACT_ID = java.util.regex.Pattern
    .compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");

  /**
   * The <code>imports:</code> map (ES-D29 point 1): a contract id to nothing, to a list of names or to
   * <code>{as: Alias, names: [...]}</code>. A repeated key is refused by the mapping reader.
   */
  private static List<ImportDecl> readImports(Node node) {
    List<ImportDecl> imports = new ArrayList<>();
    for (Map.Entry<String, Node> entry : entries(node, "'imports'").entrySet()) {
      String id = entry.getKey();
      Node value = entry.getValue();
      Node keyNode = mappingKey(node, id);
      if (!CONTRACT_ID.matcher(id).matches()) {
        throw fault(keyNode, "the key '" + id + "' of 'imports' is not the id of a contract: it is the namespace, a period,"
          + " the contract name in lower case, a period and the contract name, such as 'com.acme.common.Common'"
          + " (ES-D29, ES-D30)");
      }
      String alias = null;
      Node namesNode = value;
      if (value instanceof MappingNode) {
        Map<String, Node> keys = mapping(value, "the import '" + id + "'", Set.of("as", "names"));
        if (keys.containsKey("as")) {
          alias = scalar(keys.get("as"), "'as' of the import '" + id + "'");
          if (alias.isEmpty()) {
            throw fault(keys.get("as"), "'as' of the import '" + id + "' is empty");
          }
        }
        namesNode = keys.get("names");
      }
      List<String> names = new ArrayList<>();
      if (namesNode instanceof SequenceNode sequence) {
        for (Node item : sequence.getValue()) {
          String name = scalar(item, "a name of the import '" + id + "'");
          if (name.isEmpty() || names.contains(name)) {
            throw fault(item, "the name '" + name + "' of the import '" + id + "' is empty or listed twice");
          }
          names.add(name);
        }
      }
      else if (namesNode != null && !(namesNode instanceof ScalarNode s && s.getValue().isEmpty()
        && Tag.NULL.equals(s.getTag()))) {
        throw fault(namesNode, "the import '" + id + "' must be a list of names, '{as: Alias, names: [...]}' or nothing"
          + " (ES-D29)");
      }
      imports.add(new ImportDecl(id, alias, names, position(keyNode)));
    }
    return imports;
  }

  /**
   * Checks the path of a schema file against its id (ES-D30 point 4).
   *
   * @param schema the schema as read
   * @param path the path that the file has in its folder or zip, with <code>/</code> as the separator
   * @throws SchemaException the path is not the id of the contract with its periods as folders and <code>.yaml</code>
   */
  public static void checkPath(Schema schema, String path) {
    if (!schema.path().equals(path)) {
      throw new SchemaException(schema.position(), "The path '" + path + "' of the schema file does not agree with its"
        + " namespace and contract: for the id '" + schema.id() + "' it is '" + schema.path() + "' (ES-D30)");
    }
  }

  /**
   * Checks that no two contracts of one namespace have names that differ only in case (ES-D30 point 5).
   *
   * @param schemas the contracts
   * @throws SchemaException two contracts of one namespace differ only in the case of their names
   */
  public static void checkContracts(java.util.Collection<Schema> schemas) {
    Map<String, Schema> seen = new LinkedHashMap<>();
    for (Schema schema : schemas) {
      String key = schema.namespace() + "." + schema.name().toLowerCase(java.util.Locale.ROOT);
      Schema first = seen.putIfAbsent(key, schema);
      if (first != null && !first.name().equals(schema.name())) {
        throw new SchemaException(schema.position(), "The contracts '" + first.name() + "' and '" + schema.name()
          + "' of the namespace '" + schema.namespace() + "' differ only in case, so they have one id form (ES-D30)");
      }
    }
  }

  private static TypeDecl readType(String name, Node node) {
    Map<String, Node> keys = mapping(node, "the type '" + name + "'", Set.of("enum", "record", "rules"));
    if (keys.containsKey("enum") == keys.containsKey("record")) {
      throw fault(node, "the type '" + name + "' must have exactly one of 'enum' and 'record'");
    }
    // ES-D15 point 4: only a record has rules.
    if (keys.containsKey("rules") && keys.containsKey("enum")) {
      throw new SchemaException(position(mappingKey(node, "rules")),
        "the enum '" + name + "' has 'rules', but only a record has rules (ES-D15)");
    }
    if (keys.containsKey("enum")) {
      Node values = keys.get("enum");
      if (!(values instanceof SequenceNode sequence)) {
        throw fault(values, "'enum' of the type '" + name + "' must be a list of constants");
      }
      List<String> constants = new ArrayList<>();
      for (Node value : sequence.getValue()) {
        constants.add(scalar(value, "a constant of the enum '" + name + "'"));
      }
      return new EnumDecl(name, constants, position(node));
    }
    List<RuleDecl> rules = keys.containsKey("rules") ? rules(name, keys.get("rules")) : List.of();
    return new RecordDecl(name, fields(keys.get("record"), "'record' of the type '" + name + "'"), rules,
      position(node));
  }

  /** The {@code rules:} list of a record (ES-D15): a list of one-entry mappings from a rule name to an expression. */
  private static List<RuleDecl> rules(String record, Node node) {
    return rules("'rules' of the record '" + record + "'", "a rule of the record '" + record + "'",
      "the name of a rule of the record '" + record + "'", "in the record '" + record
        + "', and a rule name is used once in a record (ES-D15)", node);
  }

  /**
   * The list of rules of <code>rules:</code> or <code>capabilityRules:</code>.
   *
   * @param list names the key and its owner, for the message about a list that is not a list
   * @param rule names a rule and its owner
   * @param name names the name of a rule and its owner
   * @param repeated the end of the message about a repeated rule name
   * @param node the list
   */
  private static List<RuleDecl> rules(String list, String rule, String name, String repeated, Node node) {
    if (!(node instanceof SequenceNode sequence)) {
      throw fault(node, list + " must be a list of rules, each one 'name: \"expression\"'");
    }
    List<RuleDecl> rules = new ArrayList<>();
    Set<String> seen = new java.util.HashSet<>();
    for (Node item : sequence.getValue()) {
      if (!(item instanceof MappingNode mapping) || mapping.getValue().size() != 1) {
        throw fault(item, rule + " must be one entry, 'name: \"expression\"'");
      }
      NodeTuple tuple = mapping.getValue().get(0);
      if (!(tuple.getKeyNode() instanceof ScalarNode key) || key.getValue().isEmpty()) {
        throw fault(tuple.getKeyNode(), name + " must be a name");
      }
      if (!seen.add(key.getValue())) {
        throw fault(key, "the rule '" + key.getValue() + "' is repeated " + repeated);
      }
      String expression = scalar(tuple.getValueNode(), "the expression of the rule '" + key.getValue() + "'");
      rules.add(new RuleDecl(key.getValue(), expression, position(tuple.getValueNode())));
    }
    return rules;
  }

  /** An error as written: {@code checked} is null when it is not stated, which only an error with a base may do. */
  private record RawError(ErrorDecl decl, Boolean checked, Node checkedNode, Node extendsNode) {
  }

  private static RawError readError(String name, Node node) {
    Map<String, Node> keys = mapping(node, "the error '" + name + "'", Set.of("checked", "message", "fields", "extends"));
    Node checked = keys.get("checked");
    Node extendsNode = keys.get("extends");
    // ES-D16 point 2: an error with a base may leave out 'checked'.
    if (checked == null && extendsNode == null) {
      throw fault(node, "the error '" + name + "' must say whether it is 'checked' (true or false)");
    }
    Node message = keys.get("message");
    if (message == null) {
      throw fault(node, "the error '" + name + "' has no 'message'");
    }
    List<FieldDecl> fields = keys.containsKey("fields") ? fields(keys.get("fields"), "'fields' of the error '" + name + "'")
      : List.of();
    Boolean stated = checked == null ? null : bool(checked, "'checked' of the error '" + name + "'");
    String base = extendsNode == null ? null : scalar(extendsNode, "'extends' of the error '" + name + "'");
    ErrorDecl decl = new ErrorDecl(name, stated != null && stated,
      scalar(message, "'message' of the error '" + name + "'"), fields, position(node), base);
    return new RawError(decl, stated, checked, extendsNode);
  }

  /**
   * Resolves the families of the errors (ES-D16): a base is a declared error of the same schema, there is no cycle, an
   * error has the {@code checked} of its base and may state it only if it matches, and no field repeats a field of a
   * base. The names {@code message} and {@code cause}, and the names of methods of {@code Throwable} and
   * {@code Object}, are refused for a field (ES-D17 point 3, JH-D28 point 5).
   */
  private static List<ErrorDecl> resolveErrors(List<RawError> raws, List<ImportDecl> imports) {
    Map<String, RawError> byName = new LinkedHashMap<>();
    for (RawError raw : raws) {
      // A repeated name is reported by the generator's check of the errors; the first one is the base.
      byName.putIfAbsent(raw.decl().name(), raw);
    }
    List<ErrorDecl> result = new ArrayList<>();
    for (RawError raw : raws) {
      ErrorDecl decl = raw.decl();
      for (FieldDecl field : decl.fields()) {
        if (Errors.isForbiddenField(field.name())) {
          throw new SchemaException(field.position(), "The field name '" + field.name() + "' of the error '"
            + decl.name() + "' is not allowed: it is 'message' or 'cause' or a method of Throwable or Object, so it"
            + " cannot be a field of the exception (ES-D17, JH-D28)");
        }
      }
      if (decl.extendsName() == null) {
        result.add(decl);
        continue;
      }
      // Walk up the chain: it ends at an error with no base, or it comes back to this error (a cycle).
      List<String> chain = new ArrayList<>();
      chain.add(decl.name());
      RawError current = raw;
      Set<String> baseFields = new java.util.HashSet<>();
      boolean external = false;
      while (current.decl().extendsName() != null) {
        String baseName = current.decl().extendsName();
        RawError base = byName.get(baseName);
        if (base == null && isImportedName(baseName, imports)) {
          // ES-D29: the base is an error of an imported contract; its family is resolved when the imports are linked.
          external = true;
          break;
        }
        if (base == null) {
          throw fault(current.extendsNode(), "The error '" + current.decl().name() + "' extends '" + baseName
            + "', which the schema does not declare as an error (ES-D16)");
        }
        if (chain.contains(baseName)) {
          chain.add(baseName);
          throw fault(raw.extendsNode(), "The errors " + String.join(" -> ", chain)
            + " extend each other in a cycle (ES-D16)");
        }
        chain.add(baseName);
        base.decl().fields().forEach(f -> baseFields.add(f.name()));
        current = base;
      }
      for (FieldDecl field : decl.fields()) {
        if (baseFields.contains(field.name())) {
          throw new SchemaException(field.position(), "The field '" + field.name() + "' of the error '" + decl.name()
            + "' repeats a field of a base error; a derived error does not repeat the fields of its base (ES-D16)");
        }
      }
      if (external) {
        // The root is in an imported contract: keep what this error states, and let the link check it (ES-D16, ES-D29).
        result.add(new ErrorDecl(decl.name(), raw.checked() != null && raw.checked(), decl.message(), decl.fields(),
          decl.position(), decl.extendsName(), raw.checked()));
        continue;
      }
      // current is the root of the family: its 'checked' is stated (the check above).
      boolean rootChecked = current.checked();
      // Every error in the chain must match the root where it states 'checked'.
      RawError link = raw;
      while (link != current) {
        if (link.checked() != null && link.checked() != rootChecked) {
          throw fault(link.checkedNode(), "The error '" + link.decl().name() + "' says checked: " + link.checked()
            + ", but its base '" + link.decl().extendsName() + "' has checked: " + rootChecked + " (ES-D16)");
        }
        link = byName.get(link.decl().extendsName());
      }
      result.add(new ErrorDecl(decl.name(), rootChecked, decl.message(), decl.fields(), decl.position(),
        decl.extendsName()));
    }
    return result;
  }

  /** A base error that the schema does not declare may name an error that an import lists, or <code>Contract.Name</code>. */
  private static boolean isImportedName(String name, List<ImportDecl> imports) {
    if (name.indexOf('.') >= 0) {
      return true;
    }
    for (ImportDecl imp : imports) {
      if (imp.names().contains(name)) {
        return true;
      }
    }
    return false;
  }

  private static MethodDecl readMethod(String name, Node node) {
    Map<String, Node> keys = mapping(node, "the method '" + name + "'", Set.of("params", "returns", "errors", "stream", "as"));
    // ES-D9: a method does not stream in this version, so a declared stream is refused.
    if (keys.containsKey("stream")) {
      throw new SchemaException(position(mappingKey(node, "stream")), "the method '" + name
        + "' declares a stream, but streaming is not in this version");
    }
    List<ParameterDecl> parameters = new ArrayList<>();
    if (keys.containsKey("params")) {
      Node params = keys.get("params");
      if (!(params instanceof SequenceNode sequence)) {
        throw fault(params, "'params' of the method '" + name + "' must be a list");
      }
      for (Node param : sequence.getValue()) {
        parameters.add(readParameter(name, param));
      }
    }
    MethodOutput output = keys.containsKey("returns")
      ? new MethodOutput.SingleOutput(scalar(keys.get("returns"), "'returns' of the method '" + name + "'"))
      : new MethodOutput.NoOutput();
    List<String> errors = new ArrayList<>();
    if (keys.containsKey("errors")) {
      Node list = keys.get("errors");
      if (!(list instanceof SequenceNode sequence)) {
        throw fault(list, "'errors' of the method '" + name + "' must be a list of error names");
      }
      for (Node error : sequence.getValue()) {
        errors.add(scalar(error, "an error name of the method '" + name + "'"));
      }
    }
    // ES-D19 point 2: as follows the naming rule of ES-D3.
    String as = null;
    if (keys.containsKey("as")) {
      Node asNode = keys.get("as");
      as = scalar(asNode, "'as' of the method '" + name + "'");
      Names.check(Names.Kind.MEMBER, "'as' of the method '" + name + "' (ES-D19)", as, position(asNode));
    }
    return new MethodDecl(name, as, parameters, output, errors, position(node));
  }

  /**
   * The rules of ES-D19 that span methods: a method name that is also the {@code as:} of another method is refused
   * (point 2), and methods that share an {@code as:} must differ in the types of their parameters (point 3).
   */
  private static void checkOverloads(List<MethodDecl> methods) {
    for (MethodDecl method : methods) {
      for (MethodDecl other : methods) {
        if (other != method && other.as() != null && other.as().equals(method.name()))
          throw new SchemaException(other.position(), "The 'as' '" + other.as() + "' of the method '" + other.name()
            + "' is the name of another method (ES-D19)");
      }
    }
    Map<String, Map<List<String>, String>> seen = new LinkedHashMap<>();
    for (MethodDecl method : methods) {
      if (method.as() == null)
        continue;
      List<String> types = method.parameters().stream().map(ParameterDecl::type).toList();
      String first = seen.computeIfAbsent(method.as(), k -> new LinkedHashMap<>()).putIfAbsent(types, method.name());
      if (first != null)
        throw new SchemaException(method.position(), "The methods '" + first + "' and '" + method.name()
          + "' share the 'as' '" + method.as() + "' but do not differ in the types of their parameters (ES-D19)");
    }
  }

  /** The key node of a key in a mapping that is known to have it. */
  private static Node mappingKey(Node node, String key) {
    for (NodeTuple tuple : ((MappingNode) node).getValue()) {
      if (((ScalarNode) tuple.getKeyNode()).getValue().equals(key)) {
        return tuple.getKeyNode();
      }
    }
    return node;
  }

  private static ParameterDecl readParameter(String method, Node node) {
    // ES-D7: the schema has no default values, so a parameter that gives one is refused (before the generic unknown key).
    Map<String, Node> keys = mapping(node, "a parameter of the method '" + method + "'",
      Set.of("name", "type", "optional", "default"));
    if (keys.containsKey("default")) {
      throw new SchemaException(position(mappingKey(node, "default")), "a parameter of the method '" + method
        + "' gives a default value, but the schema has no default values (ES-D7); declare it optional, and it is null when absent");
    }
    Node name = keys.get("name");
    if (name == null) {
      throw fault(node, "a parameter of the method '" + method + "' has no 'name'");
    }
    Node type = keys.get("type");
    if (type == null) {
      throw fault(node, "a parameter of the method '" + method + "' has no 'type'");
    }
    boolean optional = keys.containsKey("optional") && bool(keys.get("optional"), "'optional' of a parameter");
    return new ParameterDecl(scalar(name, "'name' of a parameter"), scalar(type, "'type' of a parameter"), optional,
      position(node));
  }

  private static List<FieldDecl> fields(Node node, String what) {
    List<FieldDecl> fields = new ArrayList<>();
    for (Map.Entry<String, Node> entry : entries(node, what).entrySet()) {
      fields.add(new FieldDecl(entry.getKey(), scalar(entry.getValue(), "the type of the field '" + entry.getKey() + "'"),
        position(entry.getValue())));
    }
    return fields;
  }

  /** A mapping whose keys are all in the allowed set. */
  private static Map<String, Node> mapping(Node node, String what, Set<String> allowed) {
    Map<String, Node> entries = entries(node, what);
    for (NodeTuple tuple : ((MappingNode) node).getValue()) {
      String key = ((ScalarNode) tuple.getKeyNode()).getValue();
      if (!allowed.contains(key)) {
        throw fault(tuple.getKeyNode(), "unknown key '" + key + "' in " + what + " (allowed: " + String.join(", ", allowed.stream().sorted().toList()) + ")");
      }
    }
    return entries;
  }

  /** The entries of a mapping with scalar keys, in the order written. */
  private static Map<String, Node> entries(Node node, String what) {
    if (!(node instanceof MappingNode mapping)) {
      throw fault(node, what + " must be a mapping");
    }
    Map<String, Node> entries = new LinkedHashMap<>();
    for (NodeTuple tuple : mapping.getValue()) {
      if (!(tuple.getKeyNode() instanceof ScalarNode key)) {
        throw fault(tuple.getKeyNode(), "a key in " + what + " must be a name");
      }
      if (entries.put(key.getValue(), tuple.getValueNode()) != null) {
        throw fault(key, "duplicate key '" + key.getValue() + "' in " + what);
      }
    }
    return entries;
  }

  private static String scalar(Node node, String what) {
    if (!(node instanceof ScalarNode scalar)) {
      throw fault(node, what + " must be a single text value");
    }
    return scalar.getValue();
  }

  private static boolean bool(Node node, String what) {
    if (node instanceof ScalarNode scalar && Tag.BOOL.equals(scalar.getTag())
      && (scalar.getValue().equals("true") || scalar.getValue().equals("false"))) {
      return Boolean.parseBoolean(scalar.getValue());
    }
    throw fault(node, what + " must be true or false");
  }
}
