# Interface Schema

*Depends on:* Overview.
*Used by:* nothing.

## Decisions

- **ES-D1** *(approved; settles P-C3 question 1)* **YAML syntax.**
  A schema is written in YAML with a shape that tengri defines. It is not a text format of tengri's own.

- **ES-D2** *(approved; settles P-C3 question 2)* **Allowed value types.**
  The value types of the first version are:
  1. the primitives, text and bytes;
  2. lists and maps;
  3. optional values;
  4. enums and records, which an interface declares itself from the other types.

  Unions and generics are not allowed.

- **ES-D3** *(approved; settles P-C3 question 3)* **Names.**
  Methods, parameters and fields are written in lower camelCase, and types in UpperCamelCase. A name is ASCII letters
  and digits and starts with a letter, and is not a reserved word of any major language. A call that breaks these rules
  is the error that tengri raises for an invalid call. Each language's generator converts a name to that language's
  style.

- **ES-D4** *(approved; settles P-C3 question 4)* **Errors.**
  An error has a name, a message and optional fields of the allowed value types. A method lists the errors it may
  raise. Tengri has one built-in error, which every language maps, for an invalid call or an unknown method. A declared
  error says whether it is checked or unchecked, as decided in `P-C4` question 6.

- **ES-D5** *(approved; settles P-C3 question 5)* **Capabilities.**
  A capability is a name with a single value, which is a boolean, an integer, text or a list of text. The interface
  fixes the type of each capability name.

- **ES-D6** *(approved; settles P-C3 question 6)* **Descriptor file.**
  The descriptor of a plugin is a file of its own, kept next to the plugin. It names the plugin id, the interface id and
  the capabilities, so that it can be read for a plugin that is not started. Each shim says how it finds the file.

- **ES-D7** *(approved; settles P-C3 question 7)* **Parameters.**
  A method has named parameters in a fixed order. A parameter may be optional, and is then null when absent. The schema
  has no default values.

- **ES-D8** *(approved; settles P-C3 question 8)* **File reference.**
  A large input that is passed by a shared path has a type of its own, the file reference, alongside bytes.

- **ES-D9** *(approved; settles P-C3 question 9)* **No streaming yet.**
  A method does not stream in the first version. The model must not prevent adding streaming later.

- **ES-D10** *(approved; settles P-C3 question 10; modified by EO-D16)* **Proof of the first version.**
  The plugin shim interface and the `TengriProvider` of `P-C2` are written in the schema. Each is shown, on paper, to
  map to OpenAPI and to Protobuf.

- **ES-D11** *(approved; settles P-C2 question 3; modified by ES-D12)* **The capability filter.**
  The criteria of `select` are a string in the style of an OSGi service filter, such as
  `(&(gpu=true)(version>=2))`, that is parsed in the same way in every language. It compares the capabilities of a
  descriptor (`ES-D5`) with the operators `=`, `>=` and `<=`, and combines them with `&`, `|` and `!`. The filter reads
  only the descriptor, so it does not need the plugin to be started.

- **ES-D12** *(approved; modifies EO-D9, ES-D11, JH-D14; modified by EO-D14, EO-D16)* **The first interfaces avoid reserved words in their names.**
  The rule of `ES-D3` applies to the two interfaces of `ES-D10`, and `select` (Go) and `delegate` (C#) are reserved
  words of a major language. This modifies `EO-D9`, `ES-D11` and `JH-D14`: the method of the `TengriProvider` that
  they call `select` is called `find` everywhere, in the schema and in every language binding including the Java
  `TengriProvider<T>`, whose method is `List<T> find(String criteria)`. The operation of the plugin shim interface
  (`EO-D10`) that delegates to another shim is called `handOver`. The behaviour of the method stays as `EO-D9` and
  `ES-D11` say.

- **ES-D13** *(approved; modified by EO-D17)* **Capability values travel as a record.**
  The interface of a plugin declares its capability names and types (`ES-D5`), and the plugin shim interface declares
  none (`P-C5`). A shim reports the values of a plugin, which are those of its descriptor (`ES-D6`), as
  `{text: CapabilityValue}` in the plugin description of `EO-D15`. A `CapabilityValue` has four optional fields, `flag`,
  `number`, `text` and `texts`, of which exactly one is set, because the schema has no unions (`ES-D2`). The receiver
  checks each value against the interface of the plugin. The placement of a plugin stays hidden from the host
  (`EO-D3`).

- **ES-D14** *(approved)* **The Configuration interface.**
  `tengri-interfaces` holds a second plugin interface, `Configuration` (`Configuration.yaml`, `P-C8`), a store that a
  host queries for the values of config entries (`EO-D15`). It is a plugin interface like any other, found and started
  by the host, and not a host API (`EO-D16`):
  1. It has one method, `lookup(requester, entries)`. The `requester` says whether the question is for a shim or for a
     plugin, and gives the shim id or the plugin id. The `entries` are the config entries of `describeShim` or of
     `describe`. It returns `values`, a `{text: text}` of the values found, by entry name.
  2. The store makes its key from the requester: `<pluginId>.<entry>` for a plugin and `shim.<shimId>.<entry>` for a
     shim. How it finds the value for a key is its own business.
  3. An entry that the store does not know is absent from `values`, which is not an error. A value is text, as the
     `settings` of a config are (`EO-D15`), and a secret entry is answered as any other.
  4. It has one capability, `priority` (a number, `ES-D5`). An implementation with no value has priority 0.

## Questions
