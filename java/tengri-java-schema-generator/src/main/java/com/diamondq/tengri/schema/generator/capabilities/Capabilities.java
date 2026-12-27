package com.diamondq.tengri.schema.generator.capabilities;

import com.diamondq.tengri.schema.generator.GeneratedFile;
import com.diamondq.tengri.schema.generator.model.CapabilityDecl;
import com.diamondq.tengri.schema.generator.model.Schema;
import com.diamondq.tengri.schema.generator.names.Names;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The capabilities of an interface (ES-D5). A capability is a name with a single value, which is a boolean, an
 * integer, text or a list of text, and the interface fixes the type of each name. A capability name is lower camel
 * case like a field (ES-D3), so that it is a legal component of the generated typed form. The typed form is a Java
 * record named after the interface with the suffix <code>Capabilities</code>, with one component per capability; a
 * filter compares its components, or the records themselves, which are equal when every value is equal.
 */
public final class Capabilities {

  /** The suffix of the name of the generated typed form. */
  public static final String SUFFIX = "Capabilities";

  /** Object methods that a record component may not be named like. */
  private static final Set<String> FORBIDDEN = Set.of("clone", "finalize", "getClass", "hashCode", "notify",
    "notifyAll", "toString", "wait");

  private Capabilities() {
  }

  /**
   * Checks the capabilities of a schema: each name is lower camel case and is declared once, and each type is one that
   * ES-D5 allows.
   *
   * @param schema the schema
   * @throws SchemaException for the first capability that is not allowed
   */
  public static void check(Schema schema) {
    Set<String> seen = new HashSet<>();
    String formName = schema.name() + SUFFIX;
    if (!schema.capabilities().isEmpty())
      for (var type : schema.types())
        if (type.name().equals(formName))
          throw new SchemaException(type.position(), "The type name '" + formName
            + "' is the name of the typed form of the capabilities of the interface (ES-D5)");
    for (CapabilityDecl capability : schema.capabilities()) {
      Names.check(Names.Kind.MEMBER, "capability", capability.name(), capability.position());
      if (FORBIDDEN.contains(capability.name()))
        throw new SchemaException(capability.position(), "The capability name '" + capability.name()
          + "' cannot be a Java record component, because it is a method of Object");
      if (!seen.add(capability.name()))
        throw new SchemaException(capability.position(),
          "The capability '" + capability.name() + "' is declared more than once");
      typeOf(capability);
    }
  }

  /**
   * @param capability a declared capability
   * @return the type of its value
   * @throws SchemaException if the type is not a boolean, an integer, text or a list of text (ES-D5)
   */
  public static CapabilityType typeOf(CapabilityDecl capability) {
    CapabilityType type = CapabilityType.of(capability.type());
    if (type == null)
      throw new SchemaException(capability.position(), "The type '" + capability.type() + "' of the capability '"
        + capability.name() + "' is not allowed: a capability is a bool, an int, a text or a [text] (ES-D5)");
    return type;
  }

  /**
   * Generates the typed form of the capabilities.
   *
   * @param schema a schema whose capabilities were checked
   * @param javaPackage the Java package of the generated types
   * @return the source file, or null if the interface declares no capability
   */
  public static GeneratedFile generate(Schema schema, String javaPackage) {
    if (schema.capabilities().isEmpty())
      return null;
    String name = schema.name() + SUFFIX;
    List<String> components = new ArrayList<>();
    List<String> copies = new ArrayList<>();
    for (CapabilityDecl capability : schema.capabilities()) {
      CapabilityType type = typeOf(capability);
      components.add(type.javaType() + " " + capability.name());
      if (type == CapabilityType.TEXT_LIST)
        copies.add("    " + capability.name() + " = java.util.List.copyOf(" + capability.name() + ");\n");
    }
    StringBuilder source = new StringBuilder();
    source.append("package ").append(javaPackage).append(";\n\n");
    source.append("/**\n * The capabilities of the interface ").append(schema.name()).append(" (ES-D5).\n */\n");
    source.append("public record ").append(name).append("(").append(String.join(", ", components)).append(") {\n");
    if (!copies.isEmpty()) {
      source.append("\n  /**\n   * Makes a list of text unmodifiable, so that two records with the same values are equal.\n   */\n");
      source.append("  public ").append(name).append(" {\n");
      copies.forEach(source::append);
      source.append("  }\n");
    }
    source.append("}\n");
    return new GeneratedFile(javaPackage.replace('.', '/') + "/" + name + ".java", source.toString());
  }
}
