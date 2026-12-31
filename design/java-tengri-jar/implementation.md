# Tengri JAR Shim: implementation

*Subsystem `JT` (Tengri JAR Shim). Design: `design.md`. Implementation item IDs are `JT-I<n>`.*

*Status:* todo

## Items

### JT-I1 The Tengri JAR shim

Summary: JT-I1 Status: done Blocked By: Desc: The always-available shim that loads the component JARs of a folder, reading what it needs from their `MANIFEST.MF`, so that components and further shims can be installed dynamically.

- *Covers:* `JT-D1`, `JT-D3`
- *Deliverables:*
  - Code: in the Tengri JAR shim module, the loading of the JAR files of a configured folder, the reading of the `MANIFEST.MF` headers (the contracts, the implementations of each, their entry classes and capabilities, with several implementations in one JAR), and the registration of the components with the host
  - Unit tests: a JAR with one implementation, a JAR with several implementations of one contract, a JAR with implementations of different contracts, and a JAR with a missing or malformed header (`jt_d1_*`)
  - Manual: `manual/jar-components.md`, on how to write a component as a JAR with its headers
- *Done when:*
  - a host with a folder holding such JARs gets the components from its finder, selected by their capabilities
- *Implementation Item Dependencies:* `JH-I1`, `JH-I2`
- *Builds On:* `P-C4`, `JH-D4`, `JH-D5`
- *Evidence:* `JarComponentSource` (a `TengriComponentSource`, `AutoCloseable`) in `java/shims/tengri-java-shim-jar/src/main/java/com/diamondq/tengri/shim/jar/`; `JarComponentSourceTest` (`jt_d1_*`, `jt_d3_*`, 9 tests) passed with `./mvnw.cmd -q install`; the page is `manual/jar-components.md`

### JT-I2 The Tengri JAR shim as a shim

Summary: JT-I2 Status: done Blocked By: Desc: The Tengri JAR shim reworked to implement the shim contract, configured with the folder to scan, with the headers `InterfaceId`, `Config` and `AutoStart`, in place of `JarComponentSource`.

- *Covers:* `JT-D4`, `JT-D5`, `JT-D6`, `JT-D7`
- *Deliverables:*
  - Code: in the Tengri JAR shim module, `JarShim`, which implements `JavaShim` (`JH-D17`) with the folder entry, the scan and seed of `discover`, `describe` from the manifest, the instances of `start`, `stop`, `restart`, `reconfigure` and `running`, the class loaders opened and closed with the first and the last instance, and the auto start at `configShim`; `JarComponentSource` is deleted (by `JH-I19`); the class is named `com.diamondq.tengri.shim.jar.JarShim` and has a public constructor without parameters, because the Tengri object loads it by that name (`JH-D19`); the capability values of an instance are those of the descriptor of its component (`EO-D17`)
  - Unit tests: the tests of `JT-I1` moved to the new shim (`jt_d1_*`, `jt_d3_*`), and tests for the id of a component and the first of two JARs with one id, the required `InterfaceId`, the config entries and a malformed one (`jt_d4_*`), an auto start, one that fails and one with another value (`jt_d5_*`), the folder entry and `ConfigInvalid`, a scan with a seed, a stale seed and a removed JAR, two instances of one component and the class loader that closes with the last (`jt_d6_*`), and the constructor that takes the `ComponentConfig` (a class without it skipped, an empty config for an auto start, `restart` and `reconfigure` making a new object, and a failed `reconfigure` keeping the old one) (`jt_d7_*`)
  - Manual: `manual/jar-components.md` updated for the headers `InterfaceId`, `Config` and `AutoStart` and for the `folder` entry
- *Done when:*
  - a host with a folder of such JARs gets the components from its finder, selected by their capabilities, and a component that has `AutoStart` runs after `configShim`
- *Implementation Item Dependencies:* `JT-I1`, `JH-I19`
- *Evidence:* `JarShim` (a `JavaShim`, `AutoCloseable`, public constructor without parameters) in `java/shims/tengri-java-shim-jar/src/main/java/com/diamondq/tengri/shim/jar/`; `JarShimTest` (`jt_d1_*`, `jt_d3_*`, `jt_d4_*`, `jt_d5_*`, `jt_d6_*`, `jt_d7_*`, 29 tests) runs the shim directly and, in `jt_d1_several_jars_through_the_host`, through `Tengri.builder().jarShimConfig(...)`, which loads the shim by its name (both are on the class path of this module); the test contracts `Greeter` and `Namer` carry `@Contract`; passed with `./mvnw.cmd -q install`; the page is `manual/jar-components.md`
- *Builds On:* `P-C6`

### JT-I3 The Tengri JAR shim asks an instance for its capabilities

Summary: JT-I3 Status: done Blocked By: Desc: After `start`, `restart` and `reconfigure`, and after the start of a child, the Tengri JAR shim calls `capabilities(described)` on the instance and stores the answer in the values of the instance.

- *Covers:* `EO-D23`, `JT-D8`
- *Deliverables:*
  - Code: the call of `capabilities(described)` on the instance of a contract with `instanceCapabilities`, with the described values of the manifest `Capabilities` header (as the shim adjusts them), before `start` returns and after `restart` and `reconfigure`; the answer converted with `toValues()` and replacing the whole set; no answer when the method returns null or an empty `Optional`
  - Unit tests: an answer that replaces the values, a component that does not override the method, `restart` and `reconfigure` giving new answers, and `find` seeing the answer (`eo_d23_*`, `jt_d8_*`)
  - Manual: `manual/jar-components.md` gets the method and when it is called
- *Done when:*
  - a component of a JAR that answers shows its own values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I41`, `JH-I43`
- *Evidence:* `JarShim.askCapabilities` in `java/shims/tengri-java-shim-jar` (finds the method `capabilities` whose parameter is the typed record with `fromValues` and `toValues`, calls it with the described values of the manifest `Capabilities` header on the new object before `start` returns and before a `restart` or `reconfigure` swaps the object, and stores the answer in the values of the instance, which `running()` and `find` give; a null or empty `Optional` answer, or an object that does not override the method, leaves the described values; a failing call is a `ComponentFailedException` that makes no instance and keeps the old object after a failed `restart` or `reconfigure`; the variant that takes the values to pass is the one for the `capabilities` function of `InstanceChildren`, which `JT-I4` wires for the start of a child); `JarShimCapabilitiesTest` (`eo_d23_*`, `jt_d8_*`) and the section "Capabilities of an instance" of `manual/jar-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-components.md`

### JT-I4 The Tengri JAR shim wraps a component that returns instances

Summary: JT-I4 Status: done Blocked By: Desc: For a contract that carries `@ReturnsInstance`, the Tengri JAR shim puts the proxy of the core API around the instance and registers the components that its methods return as children.

- *Covers:* `EO-D35`, `EO-D26`, `JT-D8`
- *Deliverables:*
  - Code: the proxy around the instance of a marked contract only, `Tengri.instanceOf` for an object that the host knows (no child), the registration of any other as a child with `parentInstanceId`, and the close of an `AutoCloseable` child object when the child stops; the class loader of the JAR stays open while a child of its component runs
  - Unit tests: a component that returns a new object, one that returns itself, an unmarked contract that gets the real object, the stop of a child and of its parent, the close of the child object, and the last instance of a JAR stopping with a child still running (`eo_d35_*`, `eo_d26_*`, `jt_d8_*`)
  - Manual: `manual/jar-components.md` gets the components that return instances
- *Done when:*
  - a `withModel` of a JAR component returns a child that `stop` closes and that `find` does not list
- *Implementation Item Dependencies:* `JH-I44`, `JT-I3`
- *Evidence:* `JarShim` in `java/shims/tengri-java-shim-jar` (it implements `TengriAware` and keeps an `InstanceChildren`; it finds the marked contract from the contract id of the component and the contracts of the instance, and `InstanceChildren.wrap` gives the proxy of a marked contract and the real object otherwise; `running()` adds the children, `resolve` gives a child's object, `stop` stops the children of an instance first and a child alone, `restart` and `reconfigure` of a child raise `NotRestartableException`, `close()` stops the children before the instances, so the class loader of a JAR closes only after its children have; a child's capabilities come from `askCapabilities` with the values of its parent, and the child's object is closed when that call fails); `JarShimChildrenTest` (`eo_d35_*`, `eo_d26_*`, `jt_d8_*`) and the section "A component that returns instances" of `manual/jar-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-components.md`

### JT-I5 A restart or reconfigure of the Tengri JAR shim stops the children

Summary: JT-I5 Status: done Blocked By: Desc: A successful `restart` or `reconfigure` of an instance stops its children first, and a failed one leaves them running.

- *Covers:* `EO-D35`
- *Deliverables:*
  - Code: in `JarShim`, `restart` and `reconfigure` stop the children of the instance (deepest first) once the new object is made and its capabilities are asked, before it serves a call; a failure keeps the old object, its config and its children
  - Unit tests: the children of a restarted and of a reconfigured parent are stopped and a call on one raises the error of a gone instance, a failed reconfigure leaves the children running, and the parent can make a new child afterwards (`eo_d35_*`)
  - Manual: `manual/jar-components.md`, the section on components that return instances
- *Done when:*
  - a restart of a JAR parent stops the child that its `withModel` returned
- *Implementation Item Dependencies:* `JT-I4`
- *Evidence:* `replace` of `JarShim` (used by `restart` and `reconfigure`) calls `InstanceChildren.stopChildrenOf` once the new object is made and has answered its capabilities, before the new object is set, so a failure keeps the old object, its config and its children; `JarShimChildrenTest` (`eo_d35_*`: restart stops the children deepest first, reconfigure stops them, a failed reconfigure leaves them running, and the parent makes a new child afterwards) and the section "A component that returns instances" of `manual/jar-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-components.md`

### JT-I6 The Tengri JAR shim checks the tag of an any in a call

Summary: JT-I6 Status: done Blocked By: Desc: A call on a JAR component checks the tag of its `any` parameters and result, so that a JAR component behaves as a remote one.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in `JarShim`, the proxy of the object runs the check of the core API on the arguments and the result of a method that has an `any`, also for a contract that is not marked `@ReturnsInstance`
  - Unit tests: a JAR component refuses a bad `any` argument and a bad `any` result with the invalid-call error, and a component with no `any` is not proxied (`jh_d35_*`)
  - Manual: `manual/jar-components.md`
- *Done when:*
  - a JAR component called with an `Object` that is not an allowed type raises the invalid-call error
- *Implementation Item Dependencies:* `JH-I46`
- *Evidence:* `JarShim.wrap` in `java/shims/tengri-java-shim-jar` passes `checkAny` to `InstanceChildren.wrap`, so that the host gets the proxy of the core API (which runs `AnyCallCheck` on the arguments and the result) for a contract with an `any`, marked or not, and the real object for one with none; `JarShimAnyTest` (`jh_d35_*`, with `AnyApi`) and the section "A component with an any" of `manual/jar-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-components.md`

### JT-I7 The Tengri JAR shim uses the capabilities helper

Summary: JT-I7 Status: done Blocked By: Desc: `JarShim` asks capabilities through the helper of the core API, and its own routine is removed.

- *Covers:* `JH-D36`
- *Deliverables:*
  - Code: `askCapabilities` and `hasValues` of `JarShim` replaced by the helper of the core API
  - Unit tests: the tests of `JT-I3` and `JT-I4` pass unchanged (`jh_d43_*` for any new one)
  - Manual: none: no change of behaviour
- *Done when:*
  - the shim has no reflection routine of its own for capabilities
- *Implementation Item Dependencies:* `JH-I48`
- *Evidence:* `JarShim` in `java/shims/tengri-java-shim-jar` calls `ComponentCapabilities.ask` of the core API for the described values and for a child; `askCapabilities` and `hasValues` are removed; the tests of `JT-I3` and `JT-I4` pass unchanged with `./mvnw.cmd -q install`
- *Manual:* none: no change of behaviour

### JT-I8 The Tengri JAR shim keeps one proxy and reconfigures in place

Summary: JT-I8 Status: done Blocked By: Desc: `JarShim` hands out one stable proxy per instance, swaps the object behind it on `restart` and `reconfigure`, and calls `TengriReconfigurable` in place.

- *Covers:* `JH-D41`, `JH-D42`
- *Deliverables:*
  - Code: in `JarShim`, the proxy for every contract from `start` on; `restart` closes first (swapping state, drain, close, construct, capabilities, children, install) and leaves an instance with no object when it fails; `reconfigure` calls `TengriReconfigurable` when the object has it, and otherwise makes the new object, swaps and closes the old one
  - Unit tests: `jt_d7_*` changes from `assertNotSame` to `assertSame`; `jh_d41_*` and `jh_d42_*` in the shim (a failed restart, an in-place reconfigure that throws keeps the config, the identity assertions of the jar shim tests)
  - Manual: `manual/jar-components.md`
- *Done when:*
  - a restart of a JAR component that holds a port makes no error, and the object that the host holds is the same after `restart` and `reconfigure`
- *Implementation Item Dependencies:* `JH-I56`, `JT-I5`
- *Evidence:* `JarShim` in `java/shims/tengri-java-shim-jar`: `present` and `wrap` give the stable proxy for every contract (the guard that kept the real object for an unmarked contract with no `any` is removed), `Instance` keeps the `TengriProxy.Handle`, `restartInstance` (begin swap, drain, close the old object, make the new one, ask `capabilities`, stop the children, install; a failure installs no object), `reconfigureInPlace` (`TengriReconfigurable`), `replace` (swap and close the old one after the drain) and `retire` (stops the proxy, closes the object, releases the class loader); `JarShimTest` (`jh_d41_*`, `jh_d42_*` and the identity assertions of `jt_d3_*`, `jt_d7_*`), `JarShimChildrenTest` (`jt_d8_*`, `eo_d35_*`) and `JarShimAnyTest`; `manual/jar-components.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/jar-components.md`

### JT-I9 The JAR shim asks through TengriCapabilityReporter

Summary: JT-I9 Status: done Blocked By: Desc: The Tengri JAR shim asks an instance that implements `TengriCapabilityReporter` for its reported values, and its tests and manual page no longer use a `capabilities` method of the contract.

- *Covers:* `EO-D33`, `JH-D43`
- *Deliverables:*
  - Code: the shim keeps its three calls of the helper (after `start`, after `restart` and `reconfigure`, and after the start of a child); a test contract no longer declares `instanceCapabilities`
  - Unit tests: the tests of `JT-I3` and `JT-I4` implement `TengriCapabilityReporter` in place of the method (`eo_d33_*`, `jt_d8_*`)
  - Manual: `manual/jar-components.md`, section on the capabilities of an instance: the interface in place of the method, and when it is called
- *Done when:*
  - a JAR component that implements the interface shows its reported values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I61`
- *Evidence:* The fixtures `CapApi`, `HandleApi` and `RuleApi` no longer declare a `capabilities` method; the generated test classes implement `TengriCapabilityReporter<...>` (`reported`). Tests: `eo_d33_a_method_named_capabilities_is_not_called` (a `CapApi` object with a method of that name that answers other values keeps the described values) and the reworked `eo_d23_*`, `jt_d8_*`, `eo_d35_*`, `es_d25_*` and `es_d26_*` tests. The jar shim tests all pass (66 tests, 0 failures: `JarShimCapabilitiesTest` 9, `JarShimChildrenTest` 15, `JarShimRulesTest` 5, `JarShimTest` 33, `JarShimAnyTest` 4). The plain `./mvnw.cmd -q install` passes for the whole reactor, with no failing test and no compile error.
- *Manual:* `manual/jar-components.md`

### JT-I11 The Tengri JAR shim has no child instance

Summary: JT-I11 Status: done Blocked By: Desc: The Tengri JAR shim stops registering what a method returns as a child, hands out the proxy of a known instance, raises `ComponentFailed` for an unknown component result, and stops no instance for another one.

- *Covers:* `EO-D35`, `EO-D36`, `JH-D49`
- *Deliverables:*
  - Code: the shim no longer makes a child of a returned object or links it to a parent, `restart` and `reconfigure` stop no other instance, and a created instance is listed by `running()` and found by `find` and `acquire` like any other
  - Unit tests: the tests of children, of the stop of children and of their release are rewritten to the rules of `EO-D35` and `EO-D36` (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`)
  - Manual: `manual/jar-components.md` says that a result is data or a component, that a creator owns what it made, and no longer says "child"
- *Done when:*
  - `./mvnw.cmd -q install` passes for the Tengri JAR shim
  - nothing in the shim or its page names a child or `parentInstanceId`
- *Implementation Item Dependencies:* `JH-I73`
- *Evidence:* `JarShim` in `java/shims/tengri-java-shim-jar` no longer uses `InstanceChildren`: the stable proxy is made with `TengriProxy.wrap(..., TengriProxy.known(() -> mTengri), true)`, so a known instance that a method returns is handed out as its proxy and any other component result raises `ComponentFailed` with no instance made; `stop`, `restart`, `reconfigure` and `close` stop only their own instances; `InstanceRef` is made with no `parentInstanceId` and `ConfigEntryDescription` with a null `contractId`. `JarShimChildrenTest` is replaced by `JarShimResultTest` (`jt_d8_*`, `eo_d36_*`, `jh_d49_*`, `eo_d35_*`, 8 tests) and `JarShimTest` uses the new records; the section "A component that returns a component" of `manual/jar-components.md`. `./mvnw.cmd -q install -pl java/shims/tengri-java-shim-jar` passes; the whole reactor with `-fae` passes except `tengri-java-shim-process`, which waits for `JX-I21` (the embedded shim 66 tests and the HTTP shim 208 tests pass)
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

### JT-I10 The JAR shim reads a config entry kind by its generated name

Summary: JT-I10 Status: done Blocked By: Desc: `JarShim` reads a `ConfigEntryKind` with the generated `fromName` and raises the unknown-enum error of `JH-D45` for an unknown name, and no other `valueOf` on a generated enum is left.

- *Covers:* `JH-D45`
- *Deliverables:*
  - Code: `JarShim.java` replaces `ConfigEntryKind.valueOf` with `ConfigEntryKind.fromName`, and an unknown name raises the error that `JH-D45` point 5 describes
  - Unit tests: a manifest entry with an unknown kind name is refused with that error, and a known one is read (`jh_d45_*`)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JT-I2`
- *Evidence:* `JarShimTest.jh_d45_an_unknown_config_entry_kind_is_refused_with_the_invalid_call_error`; `./mvnw.cmd -q install` passes for the whole reactor
- *Known gaps:*
- *Manual:* none

### JT-I13 A broken component is a failing candidate

Summary: JT-I13 Status: done Blocked By: Desc: The Tengri JAR shim lists a broken component and fails its `describe` and `start`, raises `DiscoverFailed` when no component can be named, reports and rereads an unreadable JAR, and sorts its components.

- *Covers:* `JT-D10`
- *Deliverables:*
  - Code: `JarShim` keeps a component whose manifest gives its component id and contract id even when it is broken (an unknown class, a class that does not implement the contract, no constructor with the config, a malformed header or capability, a contract class from the loader of the JAR, a duplicate id that loses), and `describe` and `start` of it raise `ComponentFailed` that names the JAR, the component and the fault; a malformed list of ids or a missing `ContractId` makes `discover` raise `DiscoverFailed`; an unreadable JAR goes to the listener and is read again at the next scan; `discover` lists by JAR file name, then component id
  - Unit tests: each fault above; the existing tests that expect a skip now expect a failing candidate or a raise (to list in the Evidence); a JAR that is unreadable and then readable (`jt_d10_*`), rows 4 and 10
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I76`, `JH-I77`, `JH-I79`
- *Evidence:* `JarShim` keeps a `fault` text on a `ComponentDef`: a component whose manifest gives a valid id and a full `ContractId` and that is broken (no `Interface` or `Class`, an unknown class, a class that does not implement the contract or is not public, no `ComponentConfig` constructor, a malformed capability, config entry or kind, capabilities that break a contract rule, a contract class whose loader is the loader of the JAR, `JH-D55`, or the JAR that loses a duplicate id with another contract id) is listed, and `describe` and `start` raise `ComponentFailed` with a reason that names the JAR, the component and the fault. A malformed or repeated id in `Tengri-Components`, and a missing or short `ContractId`, are collected per JAR and make `discover` raise `DiscoverFailed` (the reason names the JAR); `describe` and `start` do not raise it, and the other components of a JAR with a missing `ContractId` still work. A JAR that throws `IOException` on reading is passed to `tengri.listener().unreadable` at `discover` (logged as a warning when no Tengri is attached), is not cached, and is read again at the next scan. The scan sorts by JAR file name (a string compare, the same on every platform) and then component id; the seed and the lookups key a component by its id and contract id. A duplicate that loses with the same id and contract id is the same ref, so it is dropped with a logged warning. Tests in `JarShimTest` (`jt_d10_*`: malformed list, repeated id, missing `ContractId`, each fault, order, a losing duplicate, a contract class of the JAR, an unreadable JAR that becomes readable), and these tests now expect a failing candidate or a raise instead of a skip: `jh_d46_a_component_with_a_short_contract_id_makes_discover_fail`, `jt_d3_*` (now `jt_d10_a_broken_component_is_listed_and_describe_and_start_fail_with_the_fault`), `jt_d4_the_contract_id_is_required_and_is_the_contract_of_the_component_ref`, `jt_d4_a_malformed_config_entry_makes_the_component_a_failing_candidate`, `jt_d9_an_instance_entry_has_a_contract_id`, `jh_d45_an_unknown_config_entry_kind_is_refused_with_the_invalid_call_error`, `jt_d7_a_class_without_the_config_constructor_is_a_failing_candidate`, and `JarShimRulesTest.es_d25_a_descriptor_that_breaks_a_rule_is_a_failing_candidate`; `ContractLoaderTest.jh_d55_a_contract_class_of_another_loader_*` (JH-I79) in `tengri-java-integration-test` keeps its mismatch with a class that implements the contract of the host and a contract of its own with the same id, because a JAR whose `Interface` is its own class is now a fault. `manual/jar-components.md` is updated. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* none

### JT-I14 A manifest declares a dependency

Summary: JT-I14 Status: done Blocked By: Desc: The manifest of a JAR may give a config entry of kind `instance`, with its contract id, its Java contract class, a filter and a shared flag.

- *Covers:* `JT-D11`
- *Deliverables:*
  - Code: `JarShim` reads `-Kind: instance` with `-ContractId`, `-Interface`, `-Filter` and `-Shared`, and treats an `-Interface` that is not found, is not a contract or has another `@Contract` as a fault of the component (`JT-D10`)
  - Unit tests: a declared dependency that is filled and handed over as a proxy; each fault of the `-Interface` (`jt_d11_*`); the declared way of use, from the manifest of a JAR, of the rows 1, 2, 5, 6, 7, 8 and 12 of the matrix and a declared cycle, in `tengri-java-integration-test` (the Known gaps of `JH-I74`, `JH-I75` and `JH-I77` track them here)
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I77`, `JT-I13`
- *Evidence:* `JarShim.parseEntries` reads, for an entry of kind `instance`, `-ContractId` (required, as `JT-D9`), `-Interface`, `-Filter` and `-Shared` (`true` or `false`; anything else is a malformed entry, a fault of the component) into the `filter` and `shared` of the `ConfigEntryDescription` (`shared` is null when absent, which the host reads as true, `ES-D37`), and keeps the `-Interface` of each entry in `ComponentDef.entryClasses`; for any other kind the three headers are ignored, as `-ContractId` is. `JarShim.check` loads each `-Interface` with the loader of the JAR and makes the component a failing candidate (`JT-D10`) when the class is not found, is not an interface with `@Contract`, has a `@Contract` other than the `-ContractId` of the entry, or is defined by the JAR in its own loader (`JH-D55`). Tests in `JarShimDependencyTest` (`jt_d11_*`): the filter and shared flag are read; `shared` true, false and absent; a bad `Shared`; the headers ignored for another kind; each fault of the `-Interface`; a provider that the host starts before its consumer from a manifest filter, whose instance id is the value of the entry and resolves to the proxy of the core API (`Tengri.instanceById`); a value of the caller that wins. The declared way of use, in `tengri-java-integration-test`: `DeclaredWayTest` (27 test runs, `jt_d11_*` with the decision of the row in the name: `eo_d42`, `es_d37`, `eo_d41`, `eo_d40`, `jh_d52`) builds, with `ComponentJars` and `DeclaredRig`, a component JAR whose consumers (`DeclaredConsumer`, contract `Consumer`) have a `-Kind: instance` entry `dep` with `-ContractId`, `-Interface`, `-Filter` and `-Shared`, and providers in the JAR shim and the embedded shim. Row 1: the host fills the entry and the consumer calls the provider (both provider shims), a shared entry takes the running instance, an entry with no `-Shared` is shared and `-Shared: false` makes a new instance. Row 2: a missing provider is a `ConfigInvalid` that names `dep`, and no consumer starts. Row 5: two consumers that start at once share one provider (one constructor ran). Row 12: a slow provider of a declared entry does not block `find`, and the wait of a second consumer ends at the limit of the builder. Row 8: a declared cycle between two consumers of the JAR is a `TengriException` that names `jar:a -> jar:b -> jar:a`, leaves no instance and no reservation. Row 6: a consumer cannot stop, reconfigure or hand over a provider that the host started or that another handle made (`TengriInvalidCallException`), and its own stop does not stop the provider. Row 7: a provider that its creator handed over is stopped and reconfigured by the consumer that the host gave it to, in the four pairs of shims of the creator and the provider, and a hand-over after the fact lets the consumer stop it. No defect of the code showed. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* none

### JT-I12 The JAR shim reads the contract id of an instance config entry

Summary: JT-I12 Status: done Blocked By: Desc: The Tengri JAR shim reads `Tengri-Component-<id>-Config-<n>-ContractId` for a config entry of kind `instance` and sets the `contractId` of the entry description.

- *Covers:* `JT-D9`
- *Deliverables:*
  - Code: the manifest parser reads the header, requires it for the kind `instance`, skips a component whose `instance` entry has none with a logged warning, and passes the value as the `contractId` of the `ConfigEntryDescription`
  - Unit tests: an `instance` entry with and without the header, and a header on another kind (`jt_d9_*`)
  - Manual: `manual/jar-components.md` names the header
- *Done when:*
  - `./mvnw.cmd -q install` passes for the Tengri JAR shim
- *Implementation Item Dependencies:* `JT-I11`
- *Evidence:* `parseEntries` in `JarShim` reads `Config-<n>-ContractId` for the kind `instance` (required, a missing one skips the component with the logged warning) and passes it as the `contractId` of the `ConfigEntryDescription`, ignoring it for another kind; `JarShimTest.jt_d9_an_instance_entry_has_a_contract_id`; the table of `manual/jar-components.md` names the header and the kind `instance`; `./mvnw.cmd -q install` passes
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

### JT-I15 The restart of the JAR shim does not wait

Summary: JT-I15 Status: done Blocked By: Desc: `restart` of an instance of the JAR shim closes the old object at once, with no wait for the running calls.

- *Covers:* `EO-D44`, `JH-D66`
- *Deliverables:*
  - Code: `JarShim.restart` and the proxy swap drop `awaitDrained`; a call that had begun stays on the old object
  - Unit tests: a restart with a call stuck in the old object succeeds, and the stuck call is not interrupted (`eo_d44_*`)
  - Manual: `manual/jar-components.md` says that `close()` may run with a call running
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JT-I8`
- *Evidence:* `JarShim.restartInstance` in `java/shims/tengri-java-shim-jar` sets the proxy swapping and closes the old object with no `awaitDrained` (`reconfigure` keeps its wait); `JarShimTest.eo_d44_a_restart_with_a_call_stuck_in_the_old_object_succeeds` (replaces `jh_d69_running_calls_that_do_not_finish_keep_the_old_object_and_the_instance`); `JarWorkerConformanceTest` no longer overrides `runningCall()`, so `restartWorksWithARunningCall` runs on the JAR shim; `manual/jar-components.md`, sections "The entry class" and "The stable proxy"; passed with `./mvnw.cmd -q install`
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

Coverage rows:
| `EO-D44` | `JT-I15` | `eo_d44_*` |

### JT-I16 The manifest takes the decimal kind

Summary: JT-I16 Status: done Blocked By: Desc: A manifest entry of kind `decimal` is read, and a default of a `texts` entry is in the list encoding.

- *Covers:* `JT-D12`
- *Deliverables:*
  - Code: `JarShim` reads `decimal`; the manifest manual lists it
  - Unit tests: a `decimal` entry is read and a bad kind is still refused (`jt_d12_*`)
  - Manual: `manual/jar-components.md` lists the `decimal` kind and the list encoding of a default
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I83`
- *Evidence:* `JarShim.parseEntries` already reads the kind with the generated `ConfigEntryKind.fromName` (`JH-D45`), which takes `decimal`, and passes `-Default` through as written, so no code change was needed; `JarShimTest.jt_d12_the_decimal_kind_and_the_texts_default` and `jt_d12_a_bad_kind_is_still_refused_next_to_decimal`; `manual/jar-components.md`, section "Config entries" (the `Kind` and `Default` rows)
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

Coverage rows:
| `JT-D12` | `JT-I16` | `jt_d12_*` |

### JT-I17 The JAR shim raises the fault of an auto start and of an instance entry

Summary: JT-I17 Status: done Blocked By: Desc: A JAR component with `AutoStart` that does not start with an empty config is a failing candidate, and the words of the instance-entry rule say what the code already does.

- *Covers:* `JT-D13`
- *Deliverables:*
  - Code: a failed auto start for a reason that is not an I/O failure keeps the component listed, `configShim` succeeds, and `describe` and `start` of it raise `ComponentFailed` with the cause; an I/O failure warns and the next start tries again; the comment of `parseEntries` cites `JT-D13` for the missing `-ContractId`
  - Unit tests: a constructor that throws at the auto start, an invalid config at the auto start, an I/O failure that is retried (`jt_d13_*`); the existing test of `JT-D5` that expects the logged warning changes (to list in the Evidence); `jt_d9_*` stays as it is
  - Manual: `manual/jar-components.md` says what a failed auto start does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the Tengri JAR shim
- *Implementation Item Dependencies:* `JT-I13`
- *Evidence:* `./mvnw.cmd -q install` from the repository root passes. New tests in `JarShimTest`:
  `jt_d13_an_auto_start_whose_constructor_throws_is_a_failing_candidate`,
  `jt_d13_an_auto_start_with_an_invalid_config_is_a_failing_candidate` and
  `jt_d13_an_io_failure_at_the_auto_start_is_retried_by_the_next_start`. Changed test: the `JT-D5` test
  `jt_d5_an_auto_start_that_fails_leaves_the_component_discoverable_and_config_shim_succeeds` (it expected the logged
  warning) became the first of those; `jt_d9_*` is unchanged.
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

### JT-I18 A JAR component whose capabilities break a contract rule is a failing candidate

Summary: JT-I18 Status: done Blocked By: Desc: The Tengri JAR shim lists a component whose capability values break a rule of the contract, which it already keeps as a failing candidate under `JT-D10`, and the words of the decisions say so.

- *Covers:* `ES-D39`
- *Deliverables:*
  - Code: check that a component whose capabilities break a rule of the contract (`ES-D25` point 3) is listed and that `describe` and `start` of it raise `ComponentFailed` that names the JAR, the component and the rule, and change the code and its comments where it still leaves the component out with a logged warning
  - Unit tests: `es_d39_*` in `JarShimRulesTest`, beside the existing `es_d25_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` (to list in the Evidence)
  - Manual: `manual/jar-components.md` says what a descriptor that breaks a capability rule does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the Tengri JAR shim
- *Implementation Item Dependencies:* `JT-I17`
- *Evidence:* `./mvnw.cmd -q install` from the repository root passes. The code already kept such a component as a
  failing candidate (`JarShim.check`, `JT-D10` point 1) and needed no change. The test
  `es_d25_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` in `JarShimRulesTest` became
  `es_d39_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` and now checks that the reasons of `describe` and
  `start` name the JAR, the component and the rule.
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

### JT-I19 A duplicate component id is a failing candidate, and an instance entry needs an Interface

Summary: JT-I19 Status: done Blocked By: Desc: The Tengri JAR shim lists a ref that two or more JARs define once as a failing candidate, and an `instance` entry without `-Interface` makes the component one.

- *Covers:* `EO-D52`, `JT-D14`
- *Deliverables:*
  - Code: a component id and contract id that two or more JARs give is listed once, and `describe` and `start` of it raise `ComponentFailed` whose reason names every JAR that defines it, a broken one too, where the shim now drops the later one with a logged warning; no JAR wins; an `instance` entry with no `-Interface` is a malformed header, a failing candidate under `JT-D10` point 1; the comments cite `JT-D14`
  - Unit tests: `eo_d52_*` for the duplicate (two JARs, three, a broken first one, and the same id with another contract id, which is a separate ref) and `jt_d14_*` for the missing `-Interface` in `JarShimDependencyTest` and `JarShimRulesTest`; the existing test that expects the duplicate to be dropped changes (to list in the Evidence)
  - Manual: `manual/jar-components.md` says that `-Interface` is required and what a duplicate does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the Tengri JAR shim
- *Implementation Item Dependencies:* `JT-I13`, `JT-I14`
- *Evidence:* `JarShim.scan` collects every definition of a ref (component id and contract id) and lists a ref with two or more JARs once, as a failing candidate whose fault names every JAR, a broken one too; `describe` and `start` raise `ComponentFailed`. No JAR wins. The logged warning that dropped the second JAR is gone, and the same id with another contract id is now a plain separate ref (it was a failing loser). The seed key of the listed ref combines the JARs, so a change of any of them lists it again. An `instance` config entry with no `-Interface` is a malformed header (`JT-D14`), so the component is a failing candidate. Tests: `JarShimTest` `eo_d52_two_jars_with_the_same_ref_list_it_once_and_it_fails_naming_both`, `eo_d52_a_third_jar_is_named_too`, `eo_d52_a_broken_first_jar_is_named_and_the_other_does_not_win`, `eo_d52_the_same_id_with_another_contract_id_is_a_separate_ref`, `jt_d14_an_instance_entry_without_an_interface_fails_only_that_component`; `JarShimDependencyTest` `jt_d14_an_instance_entry_without_an_interface_is_a_failing_candidate`, `jt_d14_an_entry_of_another_kind_needs_no_interface`. Changed: `jt_d10_a_duplicate_id_that_loses_is_a_failing_candidate` is replaced by the `eo_d52_*` tests, `jt_d4_the_first_jar_by_file_name_wins_for_one_component_id` became `jt_d4_no_jar_wins_for_one_ref_and_it_fails`, and `jt_d9_an_instance_entry_has_a_contract_id` now gives the `with` entry an `-Interface`. `JarShimRulesTest` has no instance entries, so it has no `jt_d14_*` test. `manual/jar-components.md` is updated. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

### JT-I20 A failed restart removes the instance

Summary: JT-I20 Status: done Blocked By: Desc: A `restart` of the Tengri JAR shim that fails after the old object is closed removes the instance as `stop` does, in place of leaving it in `running()` with no object.

- *Covers:* `JH-D69`
- *Deliverables:*
  - Code: in `JarShim`, a `restart` that fails after the old object is closed (the constructor throws, `capabilities` fails, the handle fails) raises `ComponentFailed` and removes the instance as `stop` does: it leaves `running()`, its proxy is stopped, and its handle and children are closed; `restart` and `reconfigure` of its `InstanceRef` raise `InstanceNotFound` and `stop` raises no error; a `restart` that fails before the old object is closed keeps the old object and the instance; the comments cite `JH-D69`
  - Unit tests: `jh_d69_*` in `JarShimTest`: each failure above leaves no instance, a call through the old proxy raises the error of an instance that is gone, `stop` raises nothing, and a fresh `start` works; the running calls that do not finish keep the instance; the existing `jh_d42_*` tests that expect an instance with no object after a failed `restart` change (to list in the Evidence)
  - Manual: `manual/jar-components.md` says what a failed `restart` does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the Tengri JAR shim
- *Implementation Item Dependencies:* `JT-I8`
- *Evidence:* `JarShim.restartInstance` calls the new `removeAfterFailedRestart` (detach under the lock, then `finishQuietly` outside it, as `stop` does; an instance that a concurrent `stop` removed is left to that stop) when the constructor, the handle or the capabilities call fails after the old object is closed; a failure before the old object is closed keeps the old object and the instance; tests `jh_d69_*` in `JarShimTest` (constructor fails and a fresh `start` works, handle fails and its control is closed once, running calls that do not finish keep the instance) and in `JarShimCapabilitiesTest` (capabilities call fails); changed tests: `JarShimTest.jh_d42_a_failed_restart_leaves_the_instance_with_no_object_until_it_is_stopped` became `jh_d69_a_restart_whose_constructor_fails_removes_the_instance`, and `JarShimRulesTest.es_d25_an_answer_that_breaks_a_rule_fails_restart` (now `..._and_removes_the_instance`) expects no instance after the failed restart; `manual/jar-components.md` says what a failed `restart` does; `./mvnw.cmd -q install` from the root passed
- *Known gaps:*
- *Manual:* `manual/jar-components.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `ES-D39` | `JT-I18` | `es_d39_*` |
| `JT-D13` | `JT-I17` | `jt_d13_*` |
| `JT-D9` | `JT-I12` | `jt_d9_*` |
| `JT-D10` | `JT-I13` | `jt_d10_*` |
| `JT-D11` | `JT-I14` | `jt_d11_*` |
| `EO-D35` | `JT-I4`, `JT-I5`, `JT-I11` | `eo_d35_*` |
| `EO-D36` | `JT-I11` | `eo_d36_*` |
| `JH-D49` | `JT-I11` | `jh_d49_*` |
| `JH-D45` | `JT-I10` | `jh_d45_*` |
| `EO-D33` | `JT-I9` | `eo_d33_*` |
| `JH-D43` | `JT-I9` | `jh_d43_*` |
| `JT-D1` | `JT-I1` | `jt_d1_*` |
| `JT-D3` | `JT-I1` | `jt_d3_*` |
| `JT-D4` | `JT-I2` | `jt_d4_*` |
| `JT-D5` | `JT-I2` | `jt_d5_*` |
| `JT-D6` | `JT-I2` | `jt_d6_*` |
| `JT-D7` | `JT-I2` | `jt_d7_*` |
| `JT-D8` | `JT-I3`, `JT-I4` | `jt_d8_*` |
| `JH-D35` | `JT-I6` | `jh_d35_*` |
| `JH-D36` | `JT-I7` | `jh_d43_*` |
| `JH-D41` | `JT-I8` | `jh_d41_*` |
| `JH-D42` | `JT-I8` | `jh_d42_*` |
| `EO-D44` | `JT-I15` | `eo_d44_*` |
| `JT-D12` | `JT-I16` | `jt_d12_*` |

| `EO-D52` | `JT-I19` | `eo_d52_*` |
| `JT-D14` | `JT-I19` | `jt_d14_*` |
| `JH-D69` | `JT-I20` | `jh_d69_*` |
