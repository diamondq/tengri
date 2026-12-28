# Embedded Shim: implementation

*Subsystem `JE` (Embedded Shim). Design: `design.md`. Implementation item IDs are `JE-I<n>`.*

*Status:* todo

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

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JE-D1` | `JE-I2` | `je_d1_*` |
| `JE-D2` | `JE-I1`, `JE-I2` | `je_d2_*` |
| `JE-D3` | `JE-I1`, `JE-I2` | `je_d3_*` |
