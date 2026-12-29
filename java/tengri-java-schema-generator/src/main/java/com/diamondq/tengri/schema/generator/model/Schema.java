package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * An interface schema as read from YAML (ES-D1).
 *
 * @param name the interface name as written
 * @param types the declared enums and records
 * @param errors the declared errors
 * @param capabilities the declared capabilities
 * @param methods the methods
 * @param instanceCapabilities true if the interface has <code>instanceCapabilities: true</code>, so that an instance
 *          answers for its own capabilities (ES-D18)
 * @param capabilityRules the rules on the capabilities, read from <code>capabilityRules:</code> (ES-D25)
 * @param position where it was read
 */
public record Schema(String name, List<TypeDecl> types, List<ErrorDecl> errors, List<CapabilityDecl> capabilities,
  List<MethodDecl> methods, boolean instanceCapabilities, List<RuleDecl> capabilityRules, Position position) {

  public Schema {
    types = List.copyOf(types);
    errors = List.copyOf(errors);
    capabilities = List.copyOf(capabilities);
    methods = List.copyOf(methods);
    capabilityRules = List.copyOf(capabilityRules);
  }

  /** A schema with no rules on its capabilities. */
  public Schema(String name, List<TypeDecl> types, List<ErrorDecl> errors, List<CapabilityDecl> capabilities,
    List<MethodDecl> methods, boolean instanceCapabilities, Position position) {
    this(name, types, errors, capabilities, methods, instanceCapabilities, List.of(), position);
  }

  /** A schema whose instances do not answer for their own capabilities. */
  public Schema(String name, List<TypeDecl> types, List<ErrorDecl> errors, List<CapabilityDecl> capabilities,
    List<MethodDecl> methods, Position position) {
    this(name, types, errors, capabilities, methods, false, position);
  }
}
