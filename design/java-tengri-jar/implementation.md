# Tengri JAR Shim: implementation

*Subsystem `JT` (Tengri JAR Shim). Design: `design.md`. Implementation item IDs are `JT-I<n>`.*

*Status:* done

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

### JT-I2 The Tengri JAR shim as a plugin shim

Summary: JT-I2 Status: done Blocked By: Desc: The Tengri JAR shim reworked to implement the plugin shim interface, configured with the folder to scan, with the headers `InterfaceId`, `Config` and `AutoStart`, in place of `JarPluginSource`.

- *Covers:* `JT-D4`, `JT-D5`, `JT-D6`, `JT-D7`
- *Deliverables:*
  - Code: in the Tengri JAR shim module, `JarPluginShim`, which implements `JavaPluginShim` (`JH-D17`) with the folder entry, the scan and seed of `discover`, `describe` from the manifest, the instances of `start`, `stop`, `restart`, `reconfigure` and `running`, the class loaders opened and closed with the first and the last instance, and the auto start at `configShim`; `JarPluginSource` is deleted (by `JH-I19`); the class is named `com.diamondq.tengri.shim.jar.JarPluginShim` and has a public constructor without parameters, because the Tengri object loads it by that name (`JH-D19`); the capability values of an instance are those of the descriptor of its plugin (`EO-D17`)
  - Unit tests: the tests of `JT-I1` moved to the new shim (`jt_d1_*`, `jt_d3_*`), and tests for the id of a plugin and the first of two JARs with one id, the required `InterfaceId`, the config entries and a malformed one (`jt_d4_*`), an auto start, one that fails and one with another value (`jt_d5_*`), the folder entry and `ConfigInvalid`, a scan with a seed, a stale seed and a removed JAR, two instances of one plugin and the class loader that closes with the last (`jt_d6_*`), and the constructor that takes the `PluginConfig` (a class without it skipped, an empty config for an auto start, `restart` and `reconfigure` making a new object, and a failed `reconfigure` keeping the old one) (`jt_d7_*`)
  - Manual: `manual/jar-plugins.md` updated for the headers `InterfaceId`, `Config` and `AutoStart` and for the `folder` entry
- *Done when:*
  - a host with a folder of such JARs gets the plugins from its provider, selected by their capabilities, and a plugin that has `AutoStart` runs after `configShim`
- *Implementation Item Dependencies:* `JT-I1`, `JH-I19`
- *Evidence:* `JarPluginShim` (a `JavaPluginShim`, `AutoCloseable`, public constructor without parameters) in `java/shims/tengri-java-shim-jar/src/main/java/com/diamondq/tengri/shim/jar/`; `JarPluginShimTest` (`jt_d1_*`, `jt_d3_*`, `jt_d4_*`, `jt_d5_*`, `jt_d6_*`, `jt_d7_*`, 29 tests) runs the shim directly and, in `jt_d1_several_jars_through_the_host`, through `Tengri.builder().jarShimConfig(...)`, which loads the shim by its name (both are on the class path of this module); the test interfaces `Greeter` and `Namer` carry `@TengriInterface`; passed with `./mvnw.cmd -q install`; the page is `manual/jar-plugins.md`
- *Builds On:* `P-C6`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JT-D1` | `JT-I1` | `jt_d1_*` |
| `JT-D3` | `JT-I1` | `jt_d3_*` |
| `JT-D4` | `JT-I2` | `jt_d4_*` |
| `JT-D5` | `JT-I2` | `jt_d5_*` |
| `JT-D6` | `JT-I2` | `jt_d6_*` |
| `JT-D7` | `JT-I2` | `jt_d7_*` |
