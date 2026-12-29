package com.diamondq.tengri.schema.generator.descriptor;

import com.diamondq.tengri.schema.generator.model.Position;
import com.diamondq.tengri.schema.generator.reader.SchemaException;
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
 * Reads and writes the descriptor file of a component (ES-D6). The file is YAML, like the schema (ES-D1), and has the
 * shape:
 *
 * <pre>
 * component: store-eu
 * contract: Store
 * capabilities:
 *   secure: true
 *   maxItems: 100
 *   region: "eu"
 *   formats: ["json", "csv"]
 * </pre>
 *
 * <p>
 * The reader checks the shape and the form of each value; {@link Descriptor#check} checks the values against the
 * contract. How a shim finds the file, and what the file is called, is not decided here (ES-D6).
 * </p>
 */
public final class DescriptorFile {

  private DescriptorFile() {
  }

  /**
   * @param file the file, in UTF-8
   * @return the descriptor
   * @throws SchemaException the file is not YAML or breaks the shape
   * @throws IOException the file cannot be read
   */
  public static Descriptor read(Path file) throws IOException {
    return read(Files.readString(file, StandardCharsets.UTF_8));
  }

  /**
   * @param yaml the YAML text
   * @return the descriptor
   * @throws SchemaException the text is not YAML or breaks the shape
   */
  public static Descriptor read(String yaml) {
    return read(new StringReader(yaml));
  }

  /**
   * @param reader the YAML text
   * @return the descriptor
   * @throws SchemaException the text is not YAML or breaks the shape
   */
  public static Descriptor read(Reader reader) {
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
    if (root == null)
      throw new SchemaException(new Position(1, 1), "the descriptor is empty (ES-D6)");
    if (!(root instanceof MappingNode mapping))
      throw fault(root, "the descriptor must be a mapping with 'component', 'contract' and 'capabilities' (ES-D6)");
    Node component = null;
    Node iface = null;
    Node caps = null;
    for (NodeTuple tuple : mapping.getValue()) {
      String key = scalar(tuple.getKeyNode(), "a key of the descriptor", Tag.STR);
      switch (key) {
        case "component" -> component = tuple.getValueNode();
        case "contract" -> iface = tuple.getValueNode();
        case "capabilities" -> caps = tuple.getValueNode();
        default -> throw fault(tuple.getKeyNode(), "unknown key '" + key + "' in the descriptor (allowed: component, contract, capabilities)");
      }
    }
    if (component == null)
      throw fault(root, "the descriptor has no 'component' (the component id) (ES-D6)");
    if (iface == null)
      throw fault(root, "the descriptor has no 'contract' (the contract id) (ES-D6)");
    Map<String, Object> values = new LinkedHashMap<>();
    if (caps != null) {
      if (!(caps instanceof MappingNode capMapping))
        throw fault(caps, "'capabilities' must be a mapping of names to values");
      for (NodeTuple tuple : capMapping.getValue()) {
        String name = scalar(tuple.getKeyNode(), "a capability name", Tag.STR);
        values.put(name, value(name, tuple.getValueNode()));
      }
    }
    return new Descriptor(scalar(component, "'component'", Tag.STR), scalar(iface, "'contract'", Tag.STR), values, position(root.getStartMark()));
  }

  private static Object value(String name, Node node) {
    if (node instanceof SequenceNode sequence) {
      List<String> list = new ArrayList<>();
      for (Node item : sequence.getValue())
        list.add(scalar(item, "an element of the capability '" + name + "'", Tag.STR));
      return list;
    }
    if (!(node instanceof ScalarNode scalar))
      throw fault(node, "the value of the capability '" + name + "' must be a bool, an int, a text or a list of text (ES-D5)");
    if (Tag.BOOL.equals(scalar.getTag()))
      return Boolean.parseBoolean(scalar.getValue());
    if (Tag.INT.equals(scalar.getTag()))
      try {
        return Long.decode(scalar.getValue().replace("_", ""));
      }
      catch (NumberFormatException e) {
        throw fault(node, "the value '" + scalar.getValue() + "' of the capability '" + name + "' is not a 64-bit integer");
      }
    if (Tag.STR.equals(scalar.getTag()))
      return scalar.getValue();
    throw fault(node, "the value of the capability '" + name + "' must be a bool, an int, a text or a list of text (ES-D5)");
  }

  private static String scalar(Node node, String what, Tag tag) {
    if (!(node instanceof ScalarNode scalar) || !tag.equals(scalar.getTag()))
      throw fault(node, what + " must be text");
    return scalar.getValue();
  }

  private static Position position(Mark mark) {
    return new Position(mark.getLine() + 1, mark.getColumn() + 1);
  }

  private static SchemaException fault(Node node, String problem) {
    return new SchemaException(position(node.getStartMark()), problem);
  }

  /**
   * Writes a descriptor as text that {@link #read(String)} reads back to an equal descriptor.
   *
   * @param descriptor the descriptor
   * @return the YAML text, with LF line ends
   */
  public static String write(Descriptor descriptor) {
    StringBuilder out = new StringBuilder();
    out.append("component: ").append(quote(descriptor.componentId())).append('\n');
    out.append("contract: ").append(quote(descriptor.contractId())).append('\n');
    if (descriptor.capabilities().isEmpty())
      return out.append("capabilities: {}\n").toString();
    out.append("capabilities:\n");
    for (Map.Entry<String, Object> entry : descriptor.capabilities().entrySet()) {
      out.append("  ").append(quote(entry.getKey())).append(": ");
      Object value = entry.getValue();
      if (value instanceof List<?> list) {
        out.append('[');
        for (int i = 0; i < list.size(); i++)
          out.append(i > 0 ? ", " : "").append(quote(String.valueOf(list.get(i))));
        out.append(']');
      }
      else if (value instanceof String text)
        out.append(quote(text));
      else
        out.append(value);
      out.append('\n');
    }
    return out.toString();
  }

  /**
   * Writes a descriptor to a file in UTF-8.
   *
   * @param descriptor the descriptor
   * @param file the file
   * @throws IOException the file cannot be written
   */
  public static void write(Descriptor descriptor, Path file) throws IOException {
    Files.writeString(file, write(descriptor), StandardCharsets.UTF_8);
  }

  private static String quote(String text) {
    StringBuilder out = new StringBuilder("\"");
    for (char c : text.toCharArray()) {
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20 || c == 0x7f || c == 0x85 || c == 0x2028 || c == 0x2029)
            out.append(String.format("\\u%04x", (int) c));
          else
            out.append(c);
        }
      }
    }
    return out.append('"').toString();
  }
}
