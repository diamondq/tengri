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

### JT-I3 The Tengri JAR shim asks an instance for its capabilities

Summary: JT-I3 Status: done Blocked By: Desc: After `start`, `restart` and `reconfigure`, and after the start of a child, the Tengri JAR shim calls `capabilities(described)` on the plugin object and stores the answer in the values of the instance.

- *Covers:* `EO-D23`, `JT-D8`
- *Deliverables:*
  - Code: the call of `capabilities(described)` on the plugin object of an interface with `instanceCapabilities`, with the described values of the manifest `Capabilities` header (as the shim adjusts them), before `start` returns and after `restart` and `reconfigure`; the answer converted with `toValues()` and replacing the whole set; no answer when the method returns null or an empty `Optional`
  - Unit tests: an answer that replaces the values, a plugin that does not override the method, `restart` and `reconfigure` giving new answers, and `find` seeing the answer (`eo_d23_*`, `jt_d8_*`)
  - Manual: `manual/jar-plugins.md` gets the method and when it is called
- *Done when:*
  - a plugin of a JAR that answers shows its own values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I41`, `JH-I43`
- *Evidence:* `JarPluginShim.askCapabilities` in `java/shims/tengri-java-shim-jar` (finds the method `capabilities` whose parameter is the typed record with `fromValues` and `toValues`, calls it with the described values of the manifest `Capabilities` header on the new object before `start` returns and before a `restart` or `reconfigure` swaps the object, and stores the answer in the values of the instance, which `running()` and `find` give; a null or empty `Optional` answer, or an object that does not override the method, leaves the described values; a failing call is a `PluginFailedException` that makes no instance and keeps the old object after a failed `restart` or `reconfigure`; the variant that takes the values to pass is the one for the `capabilities` function of `PluginChildren`, which `JT-I4` wires for the start of a child); `JarPluginShimCapabilitiesTest` (`eo_d23_*`, `jt_d8_*`) and the section "Capabilities of an instance" of `manual/jar-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-plugins.md`

### JT-I4 The Tengri JAR shim wraps a plugin that returns plugins

Summary: JT-I4 Status: done Blocked By: Desc: For an interface that carries `@TengriReturnsPlugin`, the Tengri JAR shim puts the proxy of the core API around the plugin object and registers the plugins that its methods return as children.

- *Covers:* `EO-D25`, `EO-D26`, `JT-D8`
- *Deliverables:*
  - Code: the proxy around the plugin object of a marked interface only, `Tengri.instanceOf` for an object that the host knows (no child), the registration of any other as a child with `parentInstanceId`, and the close of an `AutoCloseable` child object when the child stops; the class loader of the JAR stays open while a child of its plugin runs
  - Unit tests: a plugin that returns a new object, one that returns itself, an unmarked interface that gets the real object, the stop of a child and of its parent, the close of the child object, and the last instance of a JAR stopping with a child still running (`eo_d25_*`, `eo_d26_*`, `jt_d8_*`)
  - Manual: `manual/jar-plugins.md` gets the plugins that return plugins
- *Done when:*
  - a `withModel` of a JAR plugin returns a child that `stop` closes and that `find` does not list
- *Implementation Item Dependencies:* `JH-I44`, `JT-I3`
- *Evidence:* `JarPluginShim` in `java/shims/tengri-java-shim-jar` (it implements `TengriAware` and keeps a `PluginChildren`; it finds the marked interface from the interface id of the plugin and the interfaces of the plugin object, and `PluginChildren.wrap` gives the proxy of a marked interface and the real object otherwise; `running()` adds the children, `resolve` gives a child's object, `stop` stops the children of an instance first and a child alone, `restart` and `reconfigure` of a child raise `NotRestartableException`, `close()` stops the children before the instances, so the class loader of a JAR closes only after its children have; a child's capabilities come from `askCapabilities` with the values of its parent, and the child's object is closed when that call fails); `JarPluginShimChildrenTest` (`eo_d25_*`, `eo_d26_*`, `jt_d8_*`) and the section "A plugin that returns plugins" of `manual/jar-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-plugins.md`

### JT-I5 A restart or reconfigure of the Tengri JAR shim stops the children

Summary: JT-I5 Status: done Blocked By: Desc: A successful `restart` or `reconfigure` of an instance stops its children first, and a failed one leaves them running.

- *Covers:* `EO-D28`
- *Deliverables:*
  - Code: in `JarPluginShim`, `restart` and `reconfigure` stop the children of the instance (deepest first) once the new object is made and its capabilities are asked, before it serves a call; a failure keeps the old object, its config and its children
  - Unit tests: the children of a restarted and of a reconfigured parent are stopped and a call on one raises the error of a gone instance, a failed reconfigure leaves the children running, and the parent can make a new child afterwards (`eo_d28_*`)
  - Manual: `manual/jar-plugins.md`, the section on plugins that return plugins
- *Done when:*
  - a restart of a JAR parent stops the child that its `withModel` returned
- *Implementation Item Dependencies:* `JT-I4`
- *Evidence:* `replace` of `JarPluginShim` (used by `restart` and `reconfigure`) calls `PluginChildren.stopChildrenOf` once the new object is made and has answered its capabilities, before the new object is set, so a failure keeps the old object, its config and its children; `JarPluginShimChildrenTest` (`eo_d28_*`: restart stops the children deepest first, reconfigure stops them, a failed reconfigure leaves them running, and the parent makes a new child afterwards) and the section "A plugin that returns plugins" of `manual/jar-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-plugins.md`

### JT-I6 The Tengri JAR shim checks the tag of an any in a call

Summary: JT-I6 Status: done Blocked By: Desc: A call on a JAR plugin checks the tag of its `any` parameters and result, so that a JAR plugin behaves as a remote one.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in `JarPluginShim`, the proxy of the object runs the check of the core API on the arguments and the result of a method that has an `any`, also for an interface that is not marked `@TengriReturnsPlugin`
  - Unit tests: a JAR plugin refuses a bad `any` argument and a bad `any` result with the invalid-call error, and a plugin with no `any` is not proxied (`jh_d35_*`)
  - Manual: `manual/jar-plugins.md`
- *Done when:*
  - a JAR plugin called with an `Object` that is not an allowed type raises the invalid-call error
- *Implementation Item Dependencies:* `JH-I46`
- *Evidence:* `JarPluginShim.wrap` in `java/shims/tengri-java-shim-jar` passes `checkAny` to `PluginChildren.wrap`, so that the host gets the proxy of the core API (which runs `AnyCallCheck` on the arguments and the result) for an interface with an `any`, marked or not, and the real object for one with none; `JarPluginShimAnyTest` (`jh_d35_*`, with `AnyApi`) and the section "A plugin with an any" of `manual/jar-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-plugins.md`

### JT-I7 The Tengri JAR shim uses the capabilities helper

Summary: JT-I7 Status: done Blocked By: Desc: `JarPluginShim` asks capabilities through the helper of the core API, and its own routine is removed.

- *Covers:* `JH-D36`
- *Deliverables:*
  - Code: `askCapabilities` and `hasValues` of `JarPluginShim` replaced by the helper of the core API
  - Unit tests: the tests of `JT-I3` and `JT-I4` pass unchanged (`jh_d36_*` for any new one)
  - Manual: none: no change of behaviour
- *Done when:*
  - the shim has no reflection routine of its own for capabilities
- *Implementation Item Dependencies:* `JH-I48`
- *Evidence:* `JarPluginShim` in `java/shims/tengri-java-shim-jar` calls `PluginCapabilities.ask` of the core API for the described values and for a child; `askCapabilities` and `hasValues` are removed; the tests of `JT-I3` and `JT-I4` pass unchanged with `./mvnw.cmd -q install`
- *Manual:* none: no change of behaviour

### JT-I8 The Tengri JAR shim keeps one proxy and reconfigures in place

Summary: JT-I8 Status: done Blocked By: Desc: `JarPluginShim` hands out one stable proxy per instance, swaps the object behind it on `restart` and `reconfigure`, and calls `TengriReconfigurable` in place.

- *Covers:* `JH-D41`, `JH-D42`
- *Deliverables:*
  - Code: in `JarPluginShim`, the proxy for every interface from `start` on; `restart` closes first (swapping state, drain, close, construct, capabilities, children, install) and leaves an instance with no object when it fails; `reconfigure` calls `TengriReconfigurable` when the object has it, and otherwise makes the new object, swaps and closes the old one
  - Unit tests: `jt_d7_*` changes from `assertNotSame` to `assertSame`; `jh_d41_*` and `jh_d42_*` in the shim (a failed restart, an in-place reconfigure that throws keeps the config, the identity assertions of the jar shim tests)
  - Manual: `manual/jar-plugins.md`
- *Done when:*
  - a restart of a JAR plugin that holds a port makes no error, and the object that the host holds is the same after `restart` and `reconfigure`
- *Implementation Item Dependencies:* `JH-I56`, `JT-I5`
- *Evidence:* `JarPluginShim` in `java/shims/tengri-java-shim-jar`: `present` and `wrap` give the stable proxy for every interface (the guard that kept the real object for an unmarked interface with no `any` is removed), `Instance` keeps the `TengriProxy.Handle`, `restartInstance` (begin swap, drain, close the old object, make the new one, ask `capabilities`, stop the children, install; a failure installs no object), `reconfigureInPlace` (`TengriReconfigurable`), `replace` (swap and close the old one after the drain) and `retire` (stops the proxy, closes the object, releases the class loader); `JarPluginShimTest` (`jh_d41_*`, `jh_d42_*` and the identity assertions of `jt_d3_*`, `jt_d7_*`), `JarPluginShimChildrenTest` (`jt_d8_*`, `eo_d28_*`) and `JarPluginShimAnyTest`; `manual/jar-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-plugins.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JT-D1` | `JT-I1` | `jt_d1_*` |
| `JT-D3` | `JT-I1` | `jt_d3_*` |
| `JT-D4` | `JT-I2` | `jt_d4_*` |
| `JT-D5` | `JT-I2` | `jt_d5_*` |
| `JT-D6` | `JT-I2` | `jt_d6_*` |
| `JT-D7` | `JT-I2` | `jt_d7_*` |
| `JT-D8` | `JT-I3`, `JT-I4` | `jt_d8_*` |
| `EO-D28` | `JT-I5` | `eo_d28_*` |
| `JH-D35` | `JT-I6` | `jh_d35_*` |
| `JH-D36` | `JT-I7` | `jh_d36_*` |
| `JH-D41` | `JT-I8` | `jh_d41_*` |
| `JH-D42` | `JT-I8` | `jh_d42_*` |
