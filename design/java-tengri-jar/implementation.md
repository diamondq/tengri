# Tengri JAR: implementation

*Subsystem `JT` (Tengri JAR). Design: `design.md`. Implementation item IDs are `JT-I<n>`.*

*Status:* complete

## Items

### JT-I1 The Tengri JAR shim

Summary: JT-I1 Status: done Blocked By: Desc: The always-available shim that loads the plugin JARs of a folder, reading what it needs from their `MANIFEST.MF`, so that plugins and further shims can be installed dynamically.

- *Covers:* `JT-D1`, `JT-D3`
- *Deliverables:*
  - Code: in the Tengri JAR shim module, the loading of the JAR files of a configured folder, the reading of the `MANIFEST.MF` headers (the interfaces, the implementations of each, their entry classes and capabilities, with several implementations in one JAR), and the registration of the plugins with the host
  - Unit tests: a JAR with one implementation, a JAR with several implementations of one interface, a JAR with implementations of different interfaces, and a JAR with a missing or malformed header (`jt_d1_*`)
  - Manual: `manual/jar-plugins.md`, on how to write a plugin as a JAR with its headers
- *Done when:*
  - a host with a folder holding such JARs gets the plugins from its provider, selected by their capabilities
- *Implementation Item Dependencies:* `JH-I1`, `JH-I2`
- *Builds On:* `P-C4`, `JH-D4`, `JH-D5`
- *Evidence:* `JarPluginSource` (a `TengriPluginSource`, `AutoCloseable`) in `java/shims/tengri-java-shim-jar/src/main/java/com/diamondq/tengri/shim/jar/`; `JarPluginSourceTest` (`jt_d1_*`, `jt_d3_*`, 9 tests) passed with `./mvnw.cmd -q install`; the page is `manual/jar-plugins.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JT-D1` | `JT-I1` | `jt_d1_*` |
| `JT-D3` | `JT-I1` | `jt_d3_*` |
