# Tengri JAR

The shim for plugins that are JAR files in a folder, with specific `MANIFEST.MF` headers that hold what is needed to
load a plugin dynamically, and the details of implementing a plugin as such a JAR. It is always available and can load
further shims, so that more shims can be installed.

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JT-D1** *(approved; settles P-C4 question 5)* **A JAR may define several plugin implementations in its manifest.**
  A plugin JAR may define more than one plugin implementation: several implementations of one plugin interface, several
  implementations of different plugin interfaces, or both. For now all that the shim needs is in the `MANIFEST.MF`,
  including the capabilities, and not in a resource.
- **JT-D3** *(approved)* **The manifest headers of a plugin JAR.**
  A plugin JAR lists its plugin implementations in one main-section header `Tengri-Plugins`, a comma-separated list of
  plugin ids (letters, digits, `.`, `_` and `-`). For each id `<id>`, the main section holds the headers
  `Tengri-Plugin-<id>-Interface` (the fully qualified name of the plugin interface), `Tengri-Plugin-<id>-Class` (the
  entry class, which implements that interface and has a public constructor without parameters, that the shim calls to
  make an instance) and, optionally, `Tengri-Plugin-<id>-Capabilities` (a comma-separated list of `name=value`, where a
  value is `true` or `false`, an integer or text, as in the capabilities of a descriptor `ES-D5`; none when absent).
  Because a manifest line is wrapped at 72 bytes, the standard continuation applies. A JAR with no `Tengri-Plugins`
  header holds no plugin and is skipped. A plugin whose header is missing or malformed (a missing `Interface` or
  `Class`, an unknown class, a class that does not implement the interface, a malformed capability) is skipped with a
  logged warning and does not stop the other plugins of the JAR or of the folder. Each JAR gets its own class loader
  whose parent is the class loader of the shim, so the plugin interface classes are shared with the host.

## Questions
