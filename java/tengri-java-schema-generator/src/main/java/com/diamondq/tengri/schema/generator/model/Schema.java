package com.diamondq.tengri.schema.generator.model;

import java.util.List;
import java.util.Locale;

/**
 * A contract schema as read from YAML (ES-D1).
 *
 * @param namespace the namespace as written: dotted, lower-case ASCII letters and digits (ES-D30 point 1)
 * @param name the interface name as written
 * @param imports the entries of <code>imports:</code> (ES-D29)
 * @param types the declared enums and records
 * @param errors the declared errors
 * @param capabilities the declared capabilities
 * @param methods the methods
 * @param capabilityRules the rules on the capabilities, read from <code>capabilityRules:</code> (ES-D25)
 * @param position where it was read
 */
public record Schema(String namespace, String name, List<ImportDecl> imports, List<TypeDecl> types,
  List<ErrorDecl> errors, List<CapabilityDecl> capabilities, List<MethodDecl> methods, List<RuleDecl> capabilityRules,
  Position position) {

  public Schema {
    imports = List.copyOf(imports);
    types = List.copyOf(types);
    errors = List.copyOf(errors);
    capabilities = List.copyOf(capabilities);
    methods = List.copyOf(methods);
    capabilityRules = List.copyOf(capabilityRules);
  }

  /** A schema with no imports. */
  public Schema(String namespace, String name, List<TypeDecl> types, List<ErrorDecl> errors,
    List<CapabilityDecl> capabilities, List<MethodDecl> methods, List<RuleDecl> capabilityRules, Position position) {
    this(namespace, name, List.of(), types, errors, capabilities, methods, capabilityRules, position);
  }

  /** A schema with no imports and no rules on its capabilities. */
  public Schema(String namespace, String name, List<TypeDecl> types, List<ErrorDecl> errors,
    List<CapabilityDecl> capabilities, List<MethodDecl> methods, Position position) {
    this(namespace, name, List.of(), types, errors, capabilities, methods, List.of(), position);
  }

  /**
   * The full id of the contract: the namespace, a period, the contract name in lower case, a period and the name
   * (ES-D30 point 2), such as <code>com.diamondq.tengri.shim.Shim</code>.
   *
   * @return the id of the contract
   */
  public String id() {
    return idOf(name);
  }

  /**
   * The full id of a declaration of this contract (ES-D30 point 2), the contract itself, a type or an error.
   *
   * @param declared the name of the declaration as written
   * @return the id, <code>namespace.&lt;contract in lower case&gt;.name</code>
   */
  public String idOf(String declared) {
    return namespace + "." + name.toLowerCase(Locale.ROOT) + "." + declared;
  }

  /**
   * The path that the file of this schema has in a folder or in a zip: the id of the contract with its periods as
   * folders and <code>.yaml</code> (ES-D30 point 4).
   *
   * @return the path, with <code>/</code> as the separator
   */
  public String path() {
    return id().replace('.', '/') + ".yaml";
  }
}
