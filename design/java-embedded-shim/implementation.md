# Embedded Shim: implementation

*Subsystem `JE` (Embedded Shim). Design: `design.md`. Implementation item IDs are `JE-I<n>`.*

*Status:* todo

## Items

### JE-I1 The embedded shim

Summary: JE-I1 Status: done Blocked By: Desc: `EmbeddedShim` in the shim module: the registry, `discover` with its seed, `describe`, the instances, the auto start, and the tests through the builder of the Tengri object.

- *Covers:* `JE-D2`, `JE-D3`
- *Deliverables:*
  - Code: in `tengri-java-shim-embedded`, in the package `com.diamondq.tengri.shim.embedded`, `EmbeddedShim` with a public constructor without parameters, which implements `JavaShim` and `EmbeddedComponentRegistry`: `register` and `remove`, `describeShim` with no entries, `configShim`, `discover` with a seed that changes with each change, `describe`, `start`, `stop`, `restart`, `reconfigure`, `running` and `resolve`, the close of an owned `AutoCloseable` object, and the auto start
  - Unit tests: directly, and through `Tengri.builder()`: the empty `configShim`, `discover` with no seed, a current seed, an older seed after a registration and a removal, and an unknown seed; two instances of one component that get two objects; the config given to the factory by `start`, `restart` and `reconfigure`, and a failed `reconfigure` that keeps the old object and config; `stop` that closes an owned object and not another; the capability values of an instance; an auto start at `configShim` and at a later registration, and a failing one that is a logged warning (`je_d2_*`, `je_d3_*`)
- *Done when:*
  - a host registers an instance factory through the builder, finds the component through a finder, and gets and stops its instance
- *Implementation Item Dependencies:* `JH-I26`
- *Builds On:* `P-C11`
- *Evidence:* `EmbeddedShim` in `java/shims/tengri-java-shim-embedded` (package `com.diamondq.tengri.shim.embedded`; it implements `JavaShim` and `EmbeddedComponentRegistry`; the seed is the shim object's epoch and a change counter, a change log gives the components added and removed since an older seed, and an unknown seed gives a full result; a call other than `register` and `remove` before `configShim` raises `ShimNotConfiguredException`; `remove` also stops the instances that are left); `EmbeddedShimTest` (`je_d2_*`, `je_d3_*`, 28 tests, directly and through `Tengri.builder()`, which needs `tengri-java-shim-jar` as a test dependency of the module because the Tengri object loads the Tengri JAR shim by name) passed with `./mvnw.cmd -q install`
- *Manual:* none: the page is written by `JE-I2`

### JE-I2 The embedded components manual page

Summary: JE-I2 Status: done Blocked By: Desc: The manual page `manual/embedded-components.md` on how a host registers an embedded component and how an author writes one.

- *Covers:* `JE-D1`, `JE-D2`, `JE-D3`
- *Deliverables:*
  - Code: none
  - Unit tests: none
  - Manual: `manual/embedded-components.md`, with `<!-- covers: JE-D1, JE-D2, JE-D3 -->`: the `EmbeddedComponent` record, the builder and the later registration and removal, the factory and the config, the auto start, the close of an owned object, and the order of the shims
- *Done when:*
  - the page has a worked example of a host and a component that runs in a test
- *Implementation Item Dependencies:* `JE-I1`
- *Builds On:* `P-C11`
- *Evidence:* `manual/embedded-components.md` (the record, registering and removing, the factory and the config, auto start, closing the object, the order of the shims, a worked example, and the notes on `Tengri.builder()` needing the JAR shim and an existing `folder`, and on `find` and `acquire` rejecting a blank filter); `EmbeddedComponentManualExampleTest` (`je_d1_*`) runs the worked example; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-components.md`

### JE-I3 The embedded shim asks an instance for its capabilities

Summary: JE-I3 Status: done Blocked By: Desc: After `start`, `restart` and `reconfigure`, and after the start of a child, the embedded shim calls `capabilities(described)` on the instance and stores the answer in the values of the instance.

- *Covers:* `EO-D23`, `JE-D4`
- *Deliverables:*
  - Code: the call of `capabilities(described)` on the instance of a contract with `instanceCapabilities`, with the described values of the `EmbeddedComponent` (as the shim adjusts them), before `start` returns and after `restart` and `reconfigure`; the answer converted with `toValues()` and replacing the whole set; no answer when the method returns null or an empty `Optional`
  - Unit tests: an answer that replaces the values, a component that does not override the method, `restart` and `reconfigure` giving new answers, and `find` seeing the answer (`eo_d23_*`, `je_d4_*`)
  - Manual: `manual/embedded-components.md` gets the method and when it is called
- *Done when:*
  - an embedded component that answers shows its own values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I41`, `JH-I43`
- *Evidence:* `EmbeddedShim.askCapabilities` in `java/shims/tengri-java-shim-embedded` (finds the method `capabilities` whose parameter is the typed record with `fromValues` and `toValues`, calls it with the described values of the `EmbeddedComponent` on the new object before `start` returns and before a `restart` or `reconfigure` swaps the object, and stores the answer in the values of the instance, which `running()` and `find` give; a null or empty `Optional` answer, or an object that does not override the method, leaves the described values; a failing call is a `ComponentFailedException` that makes no instance and keeps the old object after a failed `restart` or `reconfigure`); the call after the start of a child is for `JE-I4`, which has the child wiring; `EmbeddedShimCapabilitiesTest` (`eo_d23_*`, `je_d4_*`) and the section "Capabilities of an instance" of `manual/embedded-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-components.md`

### JE-I4 The embedded shim wraps a component that returns instances

Summary: JE-I4 Status: done Blocked By: Desc: For a contract that carries `@ReturnsInstance`, the embedded shim puts the proxy of the core API around the instance and registers the components that its methods return as children.

- *Covers:* `EO-D35`, `EO-D26`, `JE-D4`
- *Deliverables:*
  - Code: the proxy around the instance of a marked contract only, `Tengri.instanceOf` for an object that the host knows (no child), the registration of any other as a child with `parentInstanceId`, and the close of an `AutoCloseable` child object when the child stops
  - Unit tests: a component that returns a new object, one that returns itself, one that returns an instance from the finder, an unmarked contract that gets the real object, the stop of a child and of its parent, and the close of the child object (`eo_d35_*`, `eo_d26_*`, `je_d4_*`)
  - Manual: `manual/embedded-components.md` gets the components that return instances
- *Done when:*
  - an embedded `withModel` returns a child that `stop` closes and that `find` does not list
- *Implementation Item Dependencies:* `JH-I44`, `JE-I3`
- *Evidence:* `EmbeddedShim` in `java/shims/tengri-java-shim-embedded` (it implements `TengriAware` and keeps an `InstanceChildren`; it finds the marked contract from the contract id of the component and the contracts of the factory's object, and `InstanceChildren.wrap` gives the proxy of a marked contract and the real object otherwise; `running()` adds the children, `resolve` gives a child's object, `stop` stops the children of an instance first and a child alone, `restart` and `reconfigure` of a child raise `NotRestartableException`, `remove` of a component and `close()` stop the children; a child's capabilities come from `askCapabilities` with the values of its parent, and the child's object is closed when that call fails); `EmbeddedShimChildrenTest` (`eo_d35_*`, `eo_d26_*`, `je_d4_*`) and the section "A component that returns instances" of `manual/embedded-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-components.md`

### JE-I5 A restart or reconfigure of the embedded shim stops the children

Summary: JE-I5 Status: done Blocked By: Desc: A successful `restart` or `reconfigure` of an instance stops its children first, and a failed one leaves them running.

- *Covers:* `EO-D35`
- *Deliverables:*
  - Code: in `EmbeddedShim`, `restart` and `reconfigure` stop the children of the instance (deepest first) once the new object is made and its capabilities are asked, before it serves a call; a failure keeps the old object, its config and its children
  - Unit tests: the children of a restarted and of a reconfigured parent are stopped and a call on one raises the error of a gone instance, a failed reconfigure leaves the children running, and the parent can make a new child afterwards (`eo_d35_*`)
  - Manual: `manual/embedded-components.md`, the section "A component that returns instances"
- *Done when:*
  - a restart of an embedded parent stops the child that its `withModel` returned
- *Implementation Item Dependencies:* `JE-I4`
- *Evidence:* `EmbeddedShim.replace` in `java/shims/tengri-java-shim-embedded` (once the new object is made and has answered `capabilities`, it calls `InstanceChildren.stopChildrenOf` for the instance, deepest first, before it swaps the object; a failed factory, config or `capabilities` call throws before that, so the old object, config and children stay); `EmbeddedShimChildrenTest` (`eo_d35_*`) and the section "A component that returns instances" of `manual/embedded-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-components.md`

### JE-I6 The embedded shim checks the tag of an any in a call

Summary: JE-I6 Status: done Blocked By: Desc: A call on an embedded component checks the tag of its `any` parameters and result, so that an embedded component behaves as a remote one.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in `EmbeddedShim`, the proxy of the object runs the check of the core API on the arguments and the result of a method that has an `any`, also for a contract that is not marked `@ReturnsInstance`
  - Unit tests: an embedded component refuses a bad `any` argument and a bad `any` result with the invalid-call error, and a component with no `any` is not proxied (`jh_d35_*`)
  - Manual: `manual/embedded-components.md`
- *Done when:*
  - an embedded component called with an `Object` that is not an allowed type raises the invalid-call error
- *Implementation Item Dependencies:* `JH-I46`
- *Evidence:* `AnyCallCheck.hasAny` and the any check in `TengriProxy` in `java/tengri-java-api` (the proxy runs `AnyCallCheck.arguments` and `AnyCallCheck.result` on a method of a contract that has an `any`, marked or not), `InstanceChildren.wrap` (gives the proxy to a marked contract or one with an `any`, and the real object otherwise), which `EmbeddedShim.present` calls; `EmbeddedShimAnyTest` (`jh_d35_*`) and the section "A component with an any" of `manual/embedded-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-components.md`

### JE-I7 The embedded shim uses the capabilities helper

Summary: JE-I7 Status: done Blocked By: Desc: `EmbeddedShim` asks capabilities through the helper of the core API, and its own routine is removed.

- *Covers:* `JH-D36`
- *Deliverables:*
  - Code: `askCapabilities` and `hasValues` of `EmbeddedShim` replaced by the helper of the core API
  - Unit tests: the tests of `JE-I3` and `JE-I4` pass unchanged (`jh_d43_*` for any new one)
  - Manual: none: no change of behaviour
- *Done when:*
  - the shim has no reflection routine of its own for capabilities
- *Implementation Item Dependencies:* `JH-I48`
- *Evidence:* `EmbeddedShim` in `java/shims/tengri-java-shim-embedded` calls `ComponentCapabilities.ask` of the core API at its three places (start, restart or reconfigure, and the child of a parent), and its own `askCapabilities` and `hasValues` are removed; the tests of `JE-I3` and `JE-I4` pass unchanged, with `./mvnw.cmd -q install`
- *Manual:* none: no change of behaviour

### JE-I8 The embedded shim keeps one proxy and reconfigures in place

Summary: JE-I8 Status: done Blocked By: Desc: `EmbeddedShim` hands out one stable proxy per instance, swaps the object behind it on `restart` and `reconfigure`, and calls `TengriReconfigurable` in place.

- *Covers:* `JH-D41`, `JH-D42`
- *Deliverables:*
  - Code: in `EmbeddedShim`, the proxy for every contract from `start` on; `restart` closes first and leaves an instance with no object when it fails (a factory that returns one object gives the same object again and it is not closed under the new instance); `reconfigure` calls `TengriReconfigurable` when the object has it, and otherwise makes the new object, swaps and closes the old one
  - Unit tests: `je_d3_*` and the identity assertions of the embedded shim tests change to the stable object; `jh_d41_*` and `jh_d42_*` in the shim
  - Manual: `manual/embedded-components.md`
- *Done when:*
  - the object that the host holds is the same after `restart` and `reconfigure`, and an object with `TengriReconfigurable` is reconfigured with no swap
- *Implementation Item Dependencies:* `JH-I56`, `JE-I5`
- *Evidence:* `EmbeddedShim` in `java/shims/tengri-java-shim-embedded`: `present` and `wrap` give the stable proxy for every contract (the guard that kept the real object for an unmarked contract with no `any` is removed), `Instance` keeps the `TengriProxy.Handle`, `restartInstance` (begin swap, drain, close the old object, make the new one, ask `capabilities`, stop the children, install; a failure installs no object), `reconfigureInPlace` (`TengriReconfigurable`), `replace` (swap and close the old one after the drain) and `retire` (stops the proxy); `EmbeddedShimSwapTest` (`jh_d41_*`, `jh_d42_*`) and the changed identity assertions of `EmbeddedShimTest` (`je_d3_*`), `EmbeddedShimChildrenTest` (`je_d4_*`, `eo_d35_*`) and `EmbeddedShimAnyTest`; `manual/embedded-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/embedded-components.md`

### JE-I9 The embedded shim asks through TengriCapabilityReporter

Summary: JE-I9 Status: done Blocked By: Desc: The embedded shim asks an instance that implements `TengriCapabilityReporter` for its reported values, and its tests and manual page no longer use a `capabilities` method of the contract.

- *Covers:* `EO-D33`, `JH-D43`
- *Deliverables:*
  - Code: the shim keeps its three calls of the helper (after `start`, after `restart` and `reconfigure`, and after the start of a child); a test contract no longer declares `instanceCapabilities`
  - Unit tests: the tests of `JE-I3` and `JE-I4` implement `TengriCapabilityReporter` in place of the method (`eo_d33_*`, `je_d4_*`)
  - Manual: `manual/embedded-components.md`, section "Capabilities of an instance": the interface in place of the method, and when it is called
- *Done when:*
  - an embedded component that implements the interface shows its reported values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I61`
- *Evidence:* The fixtures `CapApi`, `HandleApi` and `RuleApi` no longer declare a `capabilities` method; the test objects implement `TengriCapabilityReporter<...>` (`reported`). Tests: `eo_d33_a_method_named_capabilities_is_not_called`, `jh_d43_null_from_the_reporter_keeps_the_described_values` and the reworked `eo_d23_*`, `je_d4_*`, `eo_d35_*`, `es_d25_*` tests. The embedded shim tests all pass (72 tests, 0 failures). The suite `./mvnw.cmd -q install -fae -Dmaven.test.failure.ignore=true` leaves 11 failing tests, all in `tengri-java-shim-jar` (expected, fixed by `JT-I9`): `JarShimCapabilitiesTest` (6: `jt_d8_find_sees_the_answer_of_the_instance`, `jt_d8_a_failing_capabilities_call_fails_start_and_keeps_no_instance`, `eo_d23_a_reconfigure_with_no_answer_goes_back_to_the_described_values`, `eo_d23_an_answer_replaces_the_values_before_start_returns`, `eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again`, `jt_d8_a_failing_reconfigure_keeps_the_old_object_config_and_values`), `JarShimChildrenTest` (1: `eo_d35_a_child_starts_with_the_values_of_its_parent_and_its_own_answer_replaces_them`), `JarShimRulesTest` (4: `es_d25_an_answer_that_breaks_a_rule_fails_reconfigure_and_keeps_the_old_values`, `es_d26_an_absent_optional_value_in_an_answer_is_left_out`, `es_d25_an_answer_that_breaks_a_rule_fails_restart`, `es_d25_an_answer_that_breaks_a_rule_fails_start`). No other test fails.
- *Manual:* `manual/embedded-components.md`

### JE-I10 The embedded shim asks through TengriCapabilityReporter, as JE-D5 says

Summary: JE-I10 Status: done Blocked By: Desc: Nothing was left to code: `JE-I9` already makes the embedded shim ask through `TengriCapabilityReporter`, and `JE-D5` says so in the design.

- *Covers:* `JE-D5`
- *Deliverables:*
  - Code: none: `JE-I9` did it
  - Unit tests: the tests of `JE-I9` (`eo_d33_*`, `jh_d43_*`), including that a method named `capabilities` is never called
  - Manual: `manual/embedded-components.md`, already changed by `JE-I9`
- *Done when:*
  - `JE-D5` is approved, and the tests above pass
- *Implementation Item Dependencies:* `JE-I9`
- *Evidence:* `JE-D5` approved by the user on 2026-12-29. No code: `JE-I9` did it. The tests `eo_d33_a_method_named_capabilities_is_not_called` and `jh_d43_null_from_the_reporter_keeps_the_described_values` of `JE-I9` pass in the embedded shim build.
- *Manual:* `manual/embedded-components.md`

### JE-I11 The embedded shim has no child instance

Summary: JE-I11 Status: done Blocked By: Desc: The embedded shim stops registering what a method returns as a child, hands out the proxy of a known instance, raises `ComponentFailed` for an unknown component result, and stops no instance for another one.

- *Covers:* `EO-D35`, `EO-D36`, `JH-D49`
- *Deliverables:*
  - Code: the shim no longer makes a child of a returned object or links it to a parent, `restart` and `reconfigure` stop no other instance, and a created instance is listed by `running()` and found by `find` and `acquire` like any other
  - Unit tests: the tests of children, of the stop of children and of their release are rewritten to the rules of `EO-D35` and `EO-D36` (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`)
  - Manual: `manual/embedded-components.md` says that a result is data or a component, that a creator owns what it made, and no longer says "child"
- *Done when:*
  - `./mvnw.cmd -q install` passes for the embedded shim
  - nothing in the shim or its page names a child or `parentInstanceId`
- *Implementation Item Dependencies:* `JH-I73`
- *Evidence:* `EmbeddedShim` no longer uses `InstanceChildren` (gone), makes no child and sets no `parentInstanceId`; `wrap` calls `TengriProxy.wrap(..., TengriProxy.known(...))`, so a known instance is handed out as its proxy and another object raises `ComponentFailed`. `EmbeddedShimChildrenTest` is replaced by `EmbeddedShimResultTest` (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`). With the `JarShim` still on the old API, `./mvnw.cmd -q install -pl java/shims/tengri-java-shim-embedded` runs 66 tests: 57 pass, and 9 that build a `Tengri` through the builder fail with `NoClassDefFoundError: InstanceChildren` in `JarShim`; they pass once the jar shim item is done.
- *Manual:* `manual/embedded-components.md`

### JE-I12 An object is exported in one call

Summary: JE-I12 Status: done Blocked By: Desc: `export` on the builder and the Tengri object, in both forms, as an embedded component with the defaults of `JE-D6`.

- *Covers:* `JE-D6`
- *Deliverables:*
  - Code: `export(Class, Object)` with the optional name and capability map, and `export(Class, Function, List)`, on the builder and on the Tengri object in the core API, made on `EmbeddedComponent.of`
  - Unit tests: in `tengri-java-integration-test`, rows of the matrix of `P-C23`, with an exported host object as the provider, for an embedded and a JAR consumer, each by a declared entry and by `acquire`: find and call; two exports of one contract (the first by the order of the shim, `EO-D39`); an `ALWAYS` acquire that shares one object; the factory form; a shared contract `Class` between the host and a JAR consumer (`je_d6_*`)
  - Manual: `manual/embedded-components.md` has a section on exporting an object
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor, with the rows above
- *Implementation Item Dependencies:* `JH-I74`, `JH-I77`, `JH-I80`
- *Builds On:* `P-C24`, `JE-I2`
- *Evidence:* `EmbeddedComponent.ofObject` and `ofFactory` (made on `of`) and the default methods `export` on `Tengri` and on `Tengri.Builder` in `tengri-java-api` (the 2-argument and 4-argument forms with the optional name and capability map, and the factory form), so the implementation needed no change for them. `TengriImpl.knownInstance` now returns the instance whose proxy the caller holds before one that only shares its real object, because instances over one exported object share it (without it, `instanceOf` of the proxy that a maker made named the autostarted instance and the maker could not stop it). Tests in `tengri-java-integration-test`: `ExportTest` (`je_d6_*`: a JAR and an embedded consumer by a declared entry, a jar and an embedded maker by `acquire`, two exports of one contract, an `ALWAYS` acquire that shares one object, the factory form, the builder form, a taken id and a plain interface). `./mvnw.cmd -q install` passes for the whole reactor.
- *Manual:* `manual/embedded-components.md`

### JE-I13 An export checks its object and can be withdrawn

Summary: JE-I13 Status: done Blocked By: Desc: The checks of `export` at the call, the `TengriExport` that it returns, and the manual note on the close order.

- *Covers:* `JE-D7`
- *Deliverables:*
  - Code: the checks of `JE-D7` point 1, and `TengriExport` with `componentId()` and `close()` over `removeEmbeddedComponent`
  - Unit tests: a missing `@Contract`, an object that is not an instance, and a duplicate id each raise `TengriInvalidCallException`; a withdrawal while a consumer holds the proxy gives the "gone" error and does not close the object; a consumer cannot stop an export; a consumer's `close()` calls an export when the host closes the Tengri object first (`je_d7_*`)
  - Manual: `manual/embedded-components.md` says to close the Tengri object before the resources that were exported
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JE-I12`, `JH-I78`
- *Builds On:* `P-C24`
- *Evidence:* `TengriExport` (new, core API: `componentId()`, `close()` with no checked error, a second call does nothing) is what the three `Tengri.export` methods now return; `close()` is `removeEmbeddedComponent`. A taken id now raises `TengriInvalidCallException` (a `TengriException`, so `JE-D1` point 3 still holds) in `TengriImpl.embeddedComponent` and `EmbeddedShim.register`; the other checks of point 1 were already in `EmbeddedComponent.ofObject`. Tests in `ExportTest` (`je_d7_*`): the checks and the duplicate of both forms, a withdrawal that gives `IllegalStateException` to a holder of the proxy and does not close the object, a stale second `close()` that leaves a new export alone, the factory form closing what it made, a consumer that cannot stop an export (JAR and embedded), and a consumer's `close()` that still calls an export when the Tengri object is closed first. `./mvnw.cmd -q install` passes for the whole reactor.
- *Manual:* `manual/embedded-components.md`

### JE-I14 The restart of the embedded shim does not wait

Summary: JE-I14 Status: done Blocked By: Desc: `restart` of an embedded instance closes the old object at once, with no wait for the running calls.

- *Covers:* `EO-D44`
- *Deliverables:*
  - Code: the embedded `restart` drops `awaitDrained`
  - Unit tests: a restart with a call stuck in the old object succeeds (`eo_d44_*`)
  - Manual: `manual/embedded-components.md` says that `close()` may run with a call running
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JE-I8`
- *Evidence:* `EmbeddedShim.restartInstance` in `java/shims/tengri-java-shim-embedded` sets the proxy swapping and closes the old object with no `awaitDrained`; `EmbeddedShimSwapTest.eo_d44_a_restart_with_a_call_stuck_in_the_old_object_succeeds` (replaces `jh_d69_running_calls_that_do_not_finish_keep_the_old_object_and_the_instance`); `manual/embedded-components.md`, section "Restarting an instance"; passed with `./mvnw.cmd -q install`
- *Known gaps:*
- *Manual:* `manual/embedded-components.md`

Coverage rows:
| `EO-D44` | `JE-I14` | `eo_d44_*` |

### JE-I15 The embedded shim raises the fault of a component

Summary: JE-I15 Status: done Blocked By: Desc: An embedded component with `autoStart` that does not start with an empty config is a failing candidate, and registering a component whose capabilities break the contract raises, in place of a logged warning.

- *Covers:* `JE-D8`
- *Deliverables:*
  - Code: a failed auto start for a reason that is not an I/O failure keeps the component registered and listed, `configShim` and `build()` succeed, and `describe` and `start` of it raise `ComponentFailed` with the cause; an I/O failure warns and the next start tries again; `register` of a component whose capabilities break the contract raises the invalid call error
  - Unit tests: a constructor that throws at the auto start, an invalid config at the auto start, an I/O failure that is retried, and a registration that breaks the contract (`je_d8_*`); the existing tests that expect the logged warning change (to list in the Evidence)
  - Manual: `manual/embedded-components.md` says what a failed auto start does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the embedded shim
- *Implementation Item Dependencies:* `JE-I13`
- *Evidence:* `EmbeddedShim`: a failed auto start that is not an I/O failure (no `IOException` or `UncheckedIOException` in the causes) is kept in `mAutoFaults`, and `describe` and `start` raise `ComponentFailed` with its reason and cause until `remove`; an I/O failure warns and leaves the component as it is, so the next `start` tries again; `register` raises `TengriInvalidCallException` for capabilities that break the contract. Tests in `EmbeddedShimTest` (`je_d8_*`): a constructor that throws (at `configShim` and at a later registration), an invalid config, an I/O failure that is retried, and a broken registration. Changed tests: `EmbeddedShimTest.je_d3_a_failing_auto_start_is_a_warning_and_the_registration_stands` (now `je_d8_a_constructor_that_throws_at_the_auto_start_is_a_failing_candidate`) and `EmbeddedShimRulesTest.es_d25_a_descriptor_that_breaks_a_rule_is_not_offered` (now `es_d25_a_descriptor_that_breaks_a_rule_raises_at_the_registration`). `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/embedded-components.md`

### JE-I16 One object is behind one instance

Summary: JE-I16 Status: done Blocked By: Desc: The embedded shim refuses to register an object that another registration holds, and refuses a `start`, `restart` or `reconfigure` that would put one object behind two running instances.

- *Covers:* `JE-D9`
- *Deliverables:*
  - Code: `export(Class, Object)` of an object that another registration holds raises the invalid call error at the registration; a `start`, `restart` or `reconfigure` whose factory returns an object that is already behind another running instance raises `ComponentFailed` naming that instance and makes no new instance; a second `start` of an exported object raises `ComponentFailed`
  - Unit tests: `je_d9_*`: the object registered twice, a factory that returns a shared object at `start`, at `restart` and at `reconfigure`, and the second `start` of an exported object; the existing tests of `JE-D6` that start an exported object twice change (to list in the Evidence)
  - Manual: `manual/embedded-components.md` says that an object has one instance
- *Done when:*
  - `./mvnw.cmd -q install` passes for the embedded shim
- *Implementation Item Dependencies:* `JE-I15`
- *Evidence:* `EmbeddedComponent` has a new last part `heldObject` (the object of `ofObject`, else null; the 8-part constructor stays and gives null). `EmbeddedShim.register` and the builder's `exportComponent` (`TengriImpl`) raise `TengriInvalidCallException` for an object that another registration holds. `EmbeddedShim.startInternal`, `replace` (reconfigure) and `restartInstance` call `checkNotHeld` right after the factory, and `startInternal` again under the lock before it adds the instance: an object that is the target of another running instance raises `ComponentFailed` that names that instance, and the shared object is never closed or kept. Tests `je_d9_*` in `EmbeddedShimTest` (the object registered twice, a shared object at `start`, at `restart` and at `reconfigure`, the second `start` of an exported object) and in `ExportTest` (acquire ALWAYS of an exported object, the object exported twice on the builder and on the Tengri object). Changed tests: `EmbeddedShimTest.je_d3_a_factory_that_returns_one_object_shares_it` (now `je_d3_a_factory_that_returns_one_object_gives_it_to_one_instance_at_a_time`), `ExportTest.je_d6_acquire_always_makes_instances_that_share_one_object_which_the_host_keeps` (now `je_d9_acquire_always_of_an_exported_object_is_refused_while_it_runs_and_the_host_keeps_the_object`) and the maker step of `ExportTest.je_d6_row_1_a_consumer_that_acquires_finds_an_exported_object`. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/embedded-components.md`

### JE-I17 Stopping the instance of an exported object ends the export

Summary: JE-I17 Status: done Blocked By: Desc: `stop` of the instance of an exported object removes the component, so it cannot be started again and the object can be exported afresh, and the refusals of `JE-D9` carry a message that names the object and the instance that holds it.

- *Covers:* `JE-D10`
- *Deliverables:*
  - Code: `stop` of the instance of a component made by `export(Class, Object)` also removes the component, as `removeEmbeddedComponent` does, so a later `start` raises `ComponentNotFoundException` and a later `export` of the same object makes a fresh component under a free id; the `ComponentFailedException` of a refused shared object (`JE-D9` points 2 and 3) is made with a message of its own, in place of the declared one, that names the component, the object and the running instance that holds it
  - Unit tests: `je_d10_*`: `start` after the `stop` raises `ComponentNotFoundException`; the same object exported again after the `stop` works and runs; `stop` of the instance of a factory component keeps the component; the message of a refusal names the holding instance; the existing `je_d9_*` tests that expect a second `start` after a `stop` to work change (to list in the Evidence)
  - Manual: `manual/embedded-components.md` says that the end of the instance of an exported object ends the export
- *Done when:*
  - `./mvnw.cmd -q install` passes for the embedded shim
- *Implementation Item Dependencies:* `JE-I16`
- *Evidence:* `EmbeddedShim.stop` of an instance whose component has a `heldObject` (made by `export(Class, Object)`) also takes the component out of the registry through the new `unregister` (shared with `remove`), so a later `start` raises `ComponentNotFoundException` and the id is free again; the stop of an instance of a factory component keeps the component. `heldBy` makes the `ComponentFailedException` of a refused shared object with its own message naming the component, the object (class and identity) and the holding instance (the `reason` is unchanged). `TengriImpl` no longer keeps its own list of embedded ids (it would have gone stale after such a stop and refused the fresh export as already registered): the shim is the only record, it refuses a taken id itself, and `removeEmbeddedComponent` of an unknown id is ignored by the shim. Tests `je_d10_*` in `EmbeddedShimTest` (`start` after the stop, the same object exported again runs, a factory component is kept, the message of a refusal). Changed tests: `ExportTest.je_d9_acquire_always_of_an_exported_object_is_refused_while_it_runs_and_the_host_keeps_the_object` (now `je_d10_acquire_always_of_an_exported_object_is_refused_while_it_runs_and_a_stop_ends_the_export`: after the stop nothing is left to acquire, and exporting the object again runs); `EmbeddedComponentHostTest`: its fake registry now refuses a taken id like the real shim, and `je_d1_removal_stops_the_running_instances_of_that_component_first` expects `remove none` to reach the registry for an unknown id. The `je_d9_*` tests of `EmbeddedShimTest` needed no change. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/embedded-components.md`

### JE-I18 A failed restart removes the instance

Summary: JE-I18 Status: done Blocked By: Desc: A `restart` of the embedded shim that fails after the old object is closed removes the instance as `stop` does, in place of leaving it in `running()` with no object.

- *Covers:* `JH-D69`
- *Deliverables:*
  - Code: in `EmbeddedShim`, a `restart` that fails after the old object is closed (the factory throws or returns no object, the object is held by another instance, `capabilities` fails, the handle fails) raises `ComponentFailed` and removes the instance as `stop` does: it leaves `running()`, its proxy is stopped, and its handle and children are closed; `restart` and `reconfigure` of its `InstanceRef` raise `InstanceNotFound` and `stop` raises no error; a `restart` that fails before the old object is closed keeps the old object and the instance; the comments of `restartInstance` and of the proxy state cite `JH-D69`
  - Unit tests: `jh_d69_*` in `EmbeddedShimTest`: each failure above leaves no instance, a call through the old proxy raises the error of an instance that is gone, `stop` raises nothing, and a fresh `start` works; the running calls that do not finish keep the instance; the existing `jh_d42_*` tests that expect an instance with no object after a failed `restart` change (to list in the Evidence)
  - Manual: `manual/embedded-components.md` says what a failed `restart` does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the embedded shim
- *Implementation Item Dependencies:* `JE-I8`
- *Builds On:* `JE-I17`
- *Evidence:* `EmbeddedShim.restartInstance` removes the instance when it fails after the old object is closed: the new `removeAfterFailedRestart` detaches it as `stop` does (through the new `detachWithExport`, shared with `stop`, so it leaves `running()`, its proxy is stopped, an exported object ends its export, and the handle control is closed), closes the stray new object, and raises the original `ComponentFailed`; an instance that a `stop` removed during the call is left to that stop. A failure before the old object is closed (the running calls do not finish) keeps the old object and the instance, as before. The comments of `restartInstance` and of `Instance.target` cite `JH-D69`; the comment of `TengriProxy.Handle.install` no longer cites `JH-D42` point 4. Tests `jh_d69_*` in `EmbeddedShimSwapTest` (the factory throws, returns no object, the object is held by another instance, the handle fails, the running calls do not finish) and `EmbeddedShimRulesTest` (`capabilities` breaks a rule); each failure leaves no instance, a call raises `IllegalStateException`, `resolve`, `restart` and `reconfigure` raise `InstanceNotFound`, `stop` raises nothing and a fresh `start` works. Changed tests: `EmbeddedShimSwapTest.jh_d42_a_failed_restart_leaves_an_instance_with_no_object_and_stop_removes_it` (now `jh_d69_a_failed_restart_removes_the_instance`), `EmbeddedShimRulesTest.es_d25_an_answer_that_breaks_a_rule_fails_a_restart_and_keeps_the_old_values` (now `jh_d69_an_answer_that_breaks_a_rule_fails_a_restart_and_removes_the_instance`), and `EmbeddedShimTest.je_d9_a_factory_that_returns_a_shared_object_at_restart_and_at_reconfigure_is_refused` (the failed `restart` leaves one instance). `manual/embedded-components.md` says what a failed `restart` does. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/embedded-components.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JE-D8` | `JE-I15` | `je_d8_*` |
| `EO-D35` | `JE-I4`, `JE-I5`, `JE-I11` | `eo_d35_*` |
| `EO-D36` | `JE-I11` | `eo_d36_*` |
| `JH-D49` | `JE-I11` | `jh_d49_*` |
| `EO-D33` | `JE-I9` | `eo_d33_*` |
| `JH-D43` | `JE-I9` | `jh_d43_*` |
| `JE-D5` | `JE-I10` | `eo_d33_*` |
| `JE-D6` | `JE-I12` | `je_d6_*` |
| `JE-D7` | `JE-I13` | `je_d7_*` |
| `JE-D1` | `JE-I2` | `je_d1_*` |
| `JE-D2` | `JE-I1`, `JE-I2` | `je_d2_*` |
| `JE-D3` | `JE-I1`, `JE-I2` | `je_d3_*` |
| `JE-D4` | `JE-I3`, `JE-I4` | `je_d4_*` |
| `JH-D35` | `JE-I6` | `jh_d35_*` |
| `JH-D36` | `JE-I7` | `jh_d43_*` |
| `JH-D41` | `JE-I8` | `jh_d41_*` |
| `JH-D42` | `JE-I8` | `jh_d42_*` |
| `EO-D44` | `JE-I14` | `eo_d44_*` |

| `JE-D9` | `JE-I16` | `je_d9_*` |
| `JE-D10` | `JE-I17` | `je_d10_*` |
| `JH-D69` | `JE-I18`, `JT-I20` | `jh_d69_*` |
