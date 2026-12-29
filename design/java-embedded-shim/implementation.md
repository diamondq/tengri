# Embedded Shim: implementation

*Subsystem `JE` (Embedded Shim). Design: `design.md`. Implementation item IDs are `JE-I<n>`.*

*Status:* done

## Items

### JE-I1 The embedded shim

Summary: JE-I1 Status: done Blocked By: Desc: `EmbeddedPluginShim` in the shim module: the registry, `discover` with its seed, `describe`, the instances, the auto start, and the tests through the builder of the Tengri object.

- *Covers:* `JE-D2`, `JE-D3`
- *Deliverables:*
  - Code: in `tengri-java-shim-embedded`, in the package `com.diamondq.tengri.shim.embedded`, `EmbeddedPluginShim` with a public constructor without parameters, which implements `JavaPluginShim` and `EmbeddedPluginRegistry`: `register` and `remove`, `describeShim` with no entries, `configShim`, `discover` with a seed that changes with each change, `describe`, `start`, `stop`, `restart`, `reconfigure`, `running` and `resolve`, the close of an owned `AutoCloseable` object, and the auto start
  - Unit tests: directly, and through `Tengri.builder()`: the empty `configShim`, `discover` with no seed, a current seed, an older seed after a registration and a removal, and an unknown seed; two instances of one plugin that get two objects; the config given to the factory by `start`, `restart` and `reconfigure`, and a failed `reconfigure` that keeps the old object and config; `stop` that closes an owned object and not another; the capability values of an instance; an auto start at `configShim` and at a later registration, and a failing one that is a logged warning (`je_d2_*`, `je_d3_*`)
- *Done when:*
  - a host registers a plugin object factory through the builder, finds the plugin through a provider, and gets and stops its instance
- *Implementation Item Dependencies:* `JH-I26`
- *Builds On:* `P-C11`
- *Evidence:* `EmbeddedPluginShim` in `java/shims/tengri-java-shim-embedded` (package `com.diamondq.tengri.shim.embedded`; it implements `JavaPluginShim` and `EmbeddedPluginRegistry`; the seed is the shim object's epoch and a change counter, a change log gives the plugins added and removed since an older seed, and an unknown seed gives a full result; a call other than `register` and `remove` before `configShim` raises `ShimNotConfiguredException`; `remove` also stops the instances that are left); `EmbeddedPluginShimTest` (`je_d2_*`, `je_d3_*`, 28 tests, directly and through `Tengri.builder()`, which needs `tengri-java-shim-jar` as a test dependency of the module because the Tengri object loads the Tengri JAR shim by name) passed with `./mvnw.cmd -q install`
- *Manual:* none: the page is written by `JE-I2`

### JE-I2 The embedded plugins manual page

Summary: JE-I2 Status: done Blocked By: Desc: The manual page `manual/embedded-plugins.md` on how a host registers an embedded plugin and how an author writes one.

- *Covers:* `JE-D1`, `JE-D2`, `JE-D3`
- *Deliverables:*
  - Code: none
  - Unit tests: none
  - Manual: `manual/embedded-plugins.md`, with `<!-- covers: JE-D1, JE-D2, JE-D3 -->`: the `EmbeddedPlugin` record, the builder and the later registration and removal, the factory and the config, the auto start, the close of an owned object, and the order of the shims
- *Done when:*
  - the page has a worked example of a host and a plugin that runs in a test
- *Implementation Item Dependencies:* `JE-I1`
- *Builds On:* `P-C11`
- *Evidence:* `manual/embedded-plugins.md` (the record, registering and removing, the factory and the config, auto start, closing the object, the order of the shims, a worked example, and the notes on `Tengri.builder()` needing the JAR shim and an existing `folder`, and on `find` and `get` rejecting a blank filter); `EmbeddedPluginManualExampleTest` (`je_d1_*`) runs the worked example; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-plugins.md`

### JE-I3 The embedded shim asks an instance for its capabilities

Summary: JE-I3 Status: done Blocked By: Desc: After `start`, `restart` and `reconfigure`, and after the start of a child, the embedded shim calls `capabilities(described)` on the plugin object and stores the answer in the values of the instance.

- *Covers:* `EO-D23`, `JE-D4`
- *Deliverables:*
  - Code: the call of `capabilities(described)` on the plugin object of an interface with `instanceCapabilities`, with the described values of the `EmbeddedPlugin` (as the shim adjusts them), before `start` returns and after `restart` and `reconfigure`; the answer converted with `toValues()` and replacing the whole set; no answer when the method returns null or an empty `Optional`
  - Unit tests: an answer that replaces the values, a plugin that does not override the method, `restart` and `reconfigure` giving new answers, and `find` seeing the answer (`eo_d23_*`, `je_d4_*`)
  - Manual: `manual/embedded-plugins.md` gets the method and when it is called
- *Done when:*
  - an embedded plugin that answers shows its own values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I41`, `JH-I43`
- *Evidence:* `EmbeddedPluginShim.askCapabilities` in `java/shims/tengri-java-shim-embedded` (finds the method `capabilities` whose parameter is the typed record with `fromValues` and `toValues`, calls it with the described values of the `EmbeddedPlugin` on the new object before `start` returns and before a `restart` or `reconfigure` swaps the object, and stores the answer in the values of the instance, which `running()` and `find` give; a null or empty `Optional` answer, or an object that does not override the method, leaves the described values; a failing call is a `PluginFailedException` that makes no instance and keeps the old object after a failed `restart` or `reconfigure`); the call after the start of a child is for `JE-I4`, which has the child wiring; `EmbeddedPluginShimCapabilitiesTest` (`eo_d23_*`, `je_d4_*`) and the section "Capabilities of an instance" of `manual/embedded-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-plugins.md`

### JE-I4 The embedded shim wraps a plugin that returns plugins

Summary: JE-I4 Status: done Blocked By: Desc: For an interface that carries `@TengriReturnsPlugin`, the embedded shim puts the proxy of the core API around the plugin object and registers the plugins that its methods return as children.

- *Covers:* `EO-D25`, `EO-D26`, `JE-D4`
- *Deliverables:*
  - Code: the proxy around the plugin object of a marked interface only, `Tengri.instanceOf` for an object that the host knows (no child), the registration of any other as a child with `parentInstanceId`, and the close of an `AutoCloseable` child object when the child stops
  - Unit tests: a plugin that returns a new object, one that returns itself, one that returns an instance from the provider, an unmarked interface that gets the real object, the stop of a child and of its parent, and the close of the child object (`eo_d25_*`, `eo_d26_*`, `je_d4_*`)
  - Manual: `manual/embedded-plugins.md` gets the plugins that return plugins
- *Done when:*
  - an embedded `withModel` returns a child that `stop` closes and that `find` does not list
- *Implementation Item Dependencies:* `JH-I44`, `JE-I3`
- *Evidence:* `EmbeddedPluginShim` in `java/shims/tengri-java-shim-embedded` (it implements `TengriAware` and keeps a `PluginChildren`; it finds the marked interface from the interface id of the plugin and the interfaces of the factory's object, and `PluginChildren.wrap` gives the proxy of a marked interface and the real object otherwise; `running()` adds the children, `resolve` gives a child's object, `stop` stops the children of an instance first and a child alone, `restart` and `reconfigure` of a child raise `NotRestartableException`, `remove` of a plugin and `close()` stop the children; a child's capabilities come from `askCapabilities` with the values of its parent, and the child's object is closed when that call fails); `EmbeddedPluginShimChildrenTest` (`eo_d25_*`, `eo_d26_*`, `je_d4_*`) and the section "A plugin that returns plugins" of `manual/embedded-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-plugins.md`

### JE-I5 A restart or reconfigure of the embedded shim stops the children

Summary: JE-I5 Status: done Blocked By: Desc: A successful `restart` or `reconfigure` of an instance stops its children first, and a failed one leaves them running.

- *Covers:* `EO-D28`
- *Deliverables:*
  - Code: in `EmbeddedPluginShim`, `restart` and `reconfigure` stop the children of the instance (deepest first) once the new object is made and its capabilities are asked, before it serves a call; a failure keeps the old object, its config and its children
  - Unit tests: the children of a restarted and of a reconfigured parent are stopped and a call on one raises the error of a gone instance, a failed reconfigure leaves the children running, and the parent can make a new child afterwards (`eo_d28_*`)
  - Manual: `manual/embedded-plugins.md`, the section "A plugin that returns plugins"
- *Done when:*
  - a restart of an embedded parent stops the child that its `withModel` returned
- *Implementation Item Dependencies:* `JE-I4`
- *Evidence:* `EmbeddedPluginShim.replace` in `java/shims/tengri-java-shim-embedded` (once the new object is made and has answered `capabilities`, it calls `PluginChildren.stopChildrenOf` for the instance, deepest first, before it swaps the object; a failed factory, config or `capabilities` call throws before that, so the old object, config and children stay); `EmbeddedPluginShimChildrenTest` (`eo_d28_*`) and the section "A plugin that returns plugins" of `manual/embedded-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-plugins.md`

### JE-I6 The embedded shim checks the tag of an any in a call

Summary: JE-I6 Status: done Blocked By: Desc: A call on an embedded plugin checks the tag of its `any` parameters and result, so that an embedded plugin behaves as a remote one.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in `EmbeddedPluginShim`, the proxy of the object runs the check of the core API on the arguments and the result of a method that has an `any`, also for an interface that is not marked `@TengriReturnsPlugin`
  - Unit tests: an embedded plugin refuses a bad `any` argument and a bad `any` result with the invalid-call error, and a plugin with no `any` is not proxied (`jh_d35_*`)
  - Manual: `manual/embedded-plugins.md`
- *Done when:*
  - an embedded plugin called with an `Object` that is not an allowed type raises the invalid-call error
- *Implementation Item Dependencies:* `JH-I46`
- *Evidence:* `AnyCallCheck.hasAny` and the any check in `TengriProxy` in `java/tengri-java-api` (the proxy runs `AnyCallCheck.arguments` and `AnyCallCheck.result` on a method of an interface that has an `any`, marked or not), `PluginChildren.wrap` (gives the proxy to a marked interface or one with an `any`, and the real object otherwise), which `EmbeddedPluginShim.present` calls; `EmbeddedPluginShimAnyTest` (`jh_d35_*`) and the section "A plugin with an any" of `manual/embedded-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-plugins.md`

### JE-I7 The embedded shim uses the capabilities helper

Summary: JE-I7 Status: done Blocked By: Desc: `EmbeddedPluginShim` asks capabilities through the helper of the core API, and its own routine is removed.

- *Covers:* `JH-D36`
- *Deliverables:*
  - Code: `askCapabilities` and `hasValues` of `EmbeddedPluginShim` replaced by the helper of the core API
  - Unit tests: the tests of `JE-I3` and `JE-I4` pass unchanged (`jh_d36_*` for any new one)
  - Manual: none: no change of behaviour
- *Done when:*
  - the shim has no reflection routine of its own for capabilities
- *Implementation Item Dependencies:* `JH-I48`
- *Evidence:* `EmbeddedPluginShim` in `java/shims/tengri-java-shim-embedded` calls `PluginCapabilities.ask` of the core API at its three places (start, restart or reconfigure, and the child of a parent), and its own `askCapabilities` and `hasValues` are removed; the tests of `JE-I3` and `JE-I4` pass unchanged, with `./mvnw.cmd -q install`
- *Manual:* none: no change of behaviour

### JE-I8 The embedded shim keeps one proxy and reconfigures in place

Summary: JE-I8 Status: done Blocked By: Desc: `EmbeddedPluginShim` hands out one stable proxy per instance, swaps the object behind it on `restart` and `reconfigure`, and calls `TengriReconfigurable` in place.

- *Covers:* `JH-D41`, `JH-D42`
- *Deliverables:*
  - Code: in `EmbeddedPluginShim`, the proxy for every interface from `start` on; `restart` closes first and leaves an instance with no object when it fails (a factory that returns one object gives the same object again and it is not closed under the new instance); `reconfigure` calls `TengriReconfigurable` when the object has it, and otherwise makes the new object, swaps and closes the old one
  - Unit tests: `je_d3_*` and the identity assertions of the embedded shim tests change to the stable object; `jh_d41_*` and `jh_d42_*` in the shim
  - Manual: `manual/embedded-plugins.md`
- *Done when:*
  - the object that the host holds is the same after `restart` and `reconfigure`, and an object with `TengriReconfigurable` is reconfigured with no swap
- *Implementation Item Dependencies:* `JH-I56`, `JE-I5`
- *Evidence:* `EmbeddedPluginShim` in `java/shims/tengri-java-shim-embedded`: `present` and `wrap` give the stable proxy for every interface (the guard that kept the real object for an unmarked interface with no `any` is removed), `Instance` keeps the `TengriProxy.Handle`, `restartInstance` (begin swap, drain, close the old object, make the new one, ask `capabilities`, stop the children, install; a failure installs no object), `reconfigureInPlace` (`TengriReconfigurable`), `replace` (swap and close the old one after the drain) and `retire` (stops the proxy); `EmbeddedPluginShimSwapTest` (`jh_d41_*`, `jh_d42_*`) and the changed identity assertions of `EmbeddedPluginShimTest` (`je_d3_*`), `EmbeddedPluginShimChildrenTest` (`je_d4_*`, `eo_d28_*`) and `EmbeddedPluginShimAnyTest`; `manual/embedded-plugins.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-plugins.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JE-D1` | `JE-I2` | `je_d1_*` |
| `JE-D2` | `JE-I1`, `JE-I2` | `je_d2_*` |
| `JE-D3` | `JE-I1`, `JE-I2` | `je_d3_*` |
| `JE-D4` | `JE-I3`, `JE-I4` | `je_d4_*` |
| `EO-D28` | `JE-I5` | `eo_d28_*` |
| `JH-D35` | `JE-I6` | `jh_d35_*` |
| `JH-D36` | `JE-I7` | `jh_d36_*` |
| `JH-D41` | `JE-I8` | `jh_d41_*` |
| `JH-D42` | `JE-I8` | `jh_d42_*` |
