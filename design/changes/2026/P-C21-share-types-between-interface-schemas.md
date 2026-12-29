# P-C21 Share types between interface schemas with an import

Summary: P-C21 Status: open Scope: project Desc: Let an interface schema import a type that another schema declares, so that a shared type such as ConfigEntryKind and ConfigEntryDescription is written once in the schema and is one type in every generated language.

- *Created:* 2026-12-28
- *Spawned:*
- *Outcome:*

Source: the discussion of `P-C18` question 1 (a decimal kind for config entries), in which the user asked why `shim.ConfigEntryKind` and `configuration.ConfigEntryKind` are two definitions and whether there can be one.

## Why

1. **A type is written twice.** `PluginShim.yaml` and `Configuration.yaml` each declare `ConfigEntryKind` and `ConfigEntryDescription` with the same shape, because a schema file is read alone and has no way to name a type of another schema (`Configuration.yaml`, the comment before `ConfigEntryKind`). The Java generator writes one class for each, in the package of its interface: `com.diamondq.tengri.shim.ConfigEntryKind` and `com.diamondq.tengri.configuration.ConfigEntryKind`.
2. **The two copies can drift.** Adding a kind (the decimal kind of `P-C18`) means editing both YAML files by hand. Nothing fails if one is missed, until a value of the new kind reaches the conversion in `Tengri.fillSettings`, which maps one enum to the other with `valueOf(name)` and throws for a name the other lacks.
3. **The host converts between identical types.** The host has code only to copy `shim.ConfigEntryDescription` into `configuration.ConfigEntryDescription`. With one type it has none.
4. **It will happen again.** Any type that two interfaces share (an error, a record of a capability, a common result) has the same problem, so the fix is general and not only for the config entry.

## What to look at

1. **The syntax.** How a schema says that it uses a type of another one: an `imports:` list that names a schema file or an interface, a qualified type name (`PluginShim.ConfigEntryKind`), or a separate schema file of shared types that is not an interface.
2. **Where a shared type lives.** Whether the types of `ConfigEntryKind` and `ConfigEntryDescription` stay in `PluginShim.yaml` and `Configuration.yaml` imports them, or both import a third file. The first makes `Configuration` depend on `PluginShim`. The second makes a file that is not an interface.
3. **The rule of reading a schema alone.** The schema design says each schema is read alone, and that rule is why the types are copied. The decision must say what replaces it: a schema is read with the files it imports, and the generator, the bindings and the `tengri-interfaces` module must find them.
4. **The generated code.** One Java type, in one package, used by both interfaces. Look at the package of an imported type, and at how a language with no shared package notion (Go, C#, Python) names it. The OpenAPI and Protobuf mappings must write it once and refer to it from each document, or write it into each document (which still gives one Java type).
5. **Versions.** A shared type changes in step with every interface that imports it. Look at how `ES-D6` and the schema versions say that a change to a shared type is a change to each importing interface, and at the compatibility of a new enum value for an old receiver.
6. **The existing copies.** Move `ConfigEntryKind` and `ConfigEntryDescription` of `PluginShim.yaml` and `Configuration.yaml` to the shared form, remove the conversion in `Tengri.fillSettings`, and keep the wire format as it is.

## Not in this change

- A new kind or an encoding for config values. That is `P-C18` question 1, which this change comes before if the decimal kind is to be written once.
- A union, or any change to the types of `ES-D2`.
- A change to the behaviour of any shim or of the host, other than the removal of the conversion.

## Questions to settle when accepted

1. Is the syntax an `imports:` list, a qualified name, or a file of shared types?
2. Do the shared types stay in one interface's file, or move to a file of their own?
3. What is the package of a shared type in the generated Java, and does the generator option for the package change?
4. Does `P-C18` question 1 wait for this change, or does `P-C18` add the decimal kind to both copies and this change removes the copy later?
