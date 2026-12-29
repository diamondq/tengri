package com.diamondq.tengri.schema.generator.descriptor;

import com.diamondq.tengri.schema.generator.capabilities.Capabilities;
import com.diamondq.tengri.schema.generator.capabilities.CapabilityType;
import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.EnumDecl;
import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The descriptor of a plugin (ES-D6): the plugin id, the interface id and the capabilities, kept in a file of its own
 * next to the plugin, so that it can be read for a plugin that is not started. A capability value is a
 * {@link Boolean}, a {@link Long}, a {@link String} or a {@link List} of {@link String} (ES-D5).
 *
 * @param pluginId the id of the plugin
 * @param interfaceId the id of the interface, which is the name of the interface in its schema
 * @param capabilities the capability values by name, in file order
 * @param position where the descriptor was read, or line 1, column 1 for one that was built
 */
public record Descriptor(String pluginId, String interfaceId, Map<String, Object> capabilities, Position position) {

  public Descriptor {
    if (pluginId == null || pluginId.isBlank())
      throw new SchemaException(position, "The descriptor has no plugin id (ES-D6)");
    if (interfaceId == null || interfaceId.isBlank())
      throw new SchemaException(position, "The descriptor has no interface id (ES-D6)");
    capabilities = Collections.unmodifiableMap(new LinkedHashMap<>(capabilities));
  }

  /**
   * @param pluginId the id of the plugin
   * @param interfaceId the id of the interface
   * @param capabilities the capability values by name
   */
  public Descriptor(String pluginId, String interfaceId, Map<String, Object> capabilities) {
    this(pluginId, interfaceId, capabilities, new Position(1, 1));
  }

  /**
   * Checks the descriptor against the interface that it names (ES-D6): the interface id is the name of the schema, each
   * capability is declared by the interface and has a value of the declared type (ES-D5), and every declared capability
   * has a value.
   *
   * @param schema the schema of the interface, whose capabilities were checked
   * @throws SchemaException for the first fault
   */
  public void check(Schema schema) {
    if (!interfaceId.equals(schema.name()))
      throw new SchemaException(position, "The descriptor of the plugin '" + pluginId + "' is for the interface '"
        + interfaceId + "', not for '" + schema.name() + "' (ES-D6)");
    Set<String> declared = new java.util.HashSet<>();
    for (CapabilityDecl decl : schema.capabilities()) {
      declared.add(decl.name());
      // ES-D26 point 2: an optional capability may be left out of the descriptor.
      if (!capabilities.containsKey(decl.name()) && CapabilityType.isOptional(decl.type()))
        continue;
      if (!capabilities.containsKey(decl.name()))
        throw new SchemaException(position, "The descriptor of the plugin '" + pluginId + "' has no value for the capability '"
          + decl.name() + "' of the interface '" + schema.name() + "' (ES-D6)");
      CapabilityType type = Capabilities.typeOf(decl);
      Object value = capabilities.get(decl.name());
      if (type.isEnum()) {
        String enumName = CapabilityType.enumName(decl.type());
        EnumDecl enumDecl = Capabilities.enumDecl(schema, enumName);
        if (enumDecl == null)
          throw new SchemaException(position, "The capability '" + decl.name() + "' names '" + enumName
            + "', which is not an enum that the schema declares (ES-D21)");
        checkEnum(decl, type, enumDecl, value);
        continue;
      }
      if (!matches(type, value))
        throw new SchemaException(position, "The capability '" + decl.name() + "' of the plugin '" + pluginId
          + "' must be a " + type.written() + " (ES-D5), not " + describe(value));
    }
    for (String name : capabilities.keySet())
      if (!declared.contains(name))
        throw new SchemaException(position, "The capability '" + name + "' of the plugin '" + pluginId
          + "' is not declared by the interface '" + schema.name() + "' (ES-D6)");
    checkRules(schema);
  }

  /** ES-D25 point 3: the values of a descriptor hold the rules on the capabilities, which name the one that breaks. */
  private void checkRules(Schema schema) {
    if (schema.capabilityRules().isEmpty())
      return;
    List<String> names = new java.util.ArrayList<>();
    List<com.diamondq.tengri.RecordRules.Rule> rules = new java.util.ArrayList<>();
    Map<String, Object> values = new java.util.HashMap<>();
    for (CapabilityDecl decl : schema.capabilities()) {
      names.add(decl.name());
      values.put(decl.name(), capabilities.get(decl.name()));
    }
    for (var rule : schema.capabilityRules())
      rules.add(new com.diamondq.tengri.RecordRules.Rule(rule.name(), rule.expression()));
    try {
      com.diamondq.tengri.RecordRules.of(schema.name() + Capabilities.SUFFIX, names, rules).check(values);
    }
    catch (com.diamondq.tengri.TengriInvalidCallException e) {
      throw new SchemaException(position, "The descriptor of the plugin '" + pluginId + "' breaks a rule on the "
        + "capabilities (ES-D25): " + e.getMessage());
    }
  }

  /** ES-D21 point 1: the value is the name of a value of the enum, or a list of such names. */
  private void checkEnum(CapabilityDecl decl, CapabilityType type, EnumDecl enumDecl, Object value) {
    List<?> names;
    if (type == CapabilityType.ENUM) {
      if (!(value instanceof String))
        throw new SchemaException(position, "The capability '" + decl.name() + "' of the plugin '" + pluginId
          + "' must be the name of a value of the enum '" + enumDecl.name() + "' (ES-D21), not " + describe(value));
      names = List.of(value);
    } else {
      if (!(value instanceof List<?> list) || !list.stream().allMatch(String.class::isInstance))
        throw new SchemaException(position, "The capability '" + decl.name() + "' of the plugin '" + pluginId
          + "' must be a list of names of values of the enum '" + enumDecl.name() + "' (ES-D21), not "
          + describe(value));
      names = list;
    }
    for (Object name : names)
      if (!enumDecl.values().contains(name))
        throw new SchemaException(position, "The capability '" + decl.name() + "' of the plugin '" + pluginId
          + "' has the value '" + name + "', which is not a value of the enum '" + enumDecl.name() + "' ("
          + String.join(", ", enumDecl.values()) + ") (ES-D21)");
  }

  private static boolean matches(CapabilityType type, Object value) {
    return switch (type) {
      case ENUM, ENUM_LIST -> throw new IllegalStateException("an enum is checked against its declaration");
      case BOOL -> value instanceof Boolean;
      case INT -> value instanceof Long;
      case TEXT -> value instanceof String;
      case TEXT_LIST -> value instanceof List<?> list && list.stream().allMatch(String.class::isInstance);
    };
  }

  private static String describe(Object value) {
    if (value instanceof Boolean)
      return "a bool";
    if (value instanceof Long)
      return "an int";
    if (value instanceof String)
      return "a text";
    if (value instanceof List<?>)
      return "a list that does not hold only text";
    return "a value of the type " + (value == null ? "null" : value.getClass().getName());
  }
}
