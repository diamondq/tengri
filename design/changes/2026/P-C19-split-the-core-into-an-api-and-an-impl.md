# P-C19 Split the Java core into tengri-java-api and tengri-java-impl

Summary: P-C19 Status: done Scope: JH Desc: Split `tengri-java-core` into `tengri-java-api` (the contracts, the annotations, the errors, the shim types, `RecordRules` and `CapabilityFilter`) and `tengri-java-impl` (the `Tengri` implementation and its tests), make `Tengri` a contract found by a `ServiceLoader`, and make every shim and the test support depend on the API only.

- *Created:* 2026-12-28
- *Spawned:* `JH-D37`, `JH-D38`, `JH-D39`, `JH-I52`, `JH-I53`, `JH-I54`
- *Outcome:* `tengri-java-core` is now `tengri-java-api` and `tengri-java-impl`; `Tengri` is a contract found by a `ServiceLoader` through the `TengriFactory` (`JH-D37`, `JH-D39`); the shims, the schema generator and the test support depend on the API, and the shim tests have the impl in test scope (`JH-D38`); `JH-I52`, `JH-I53` and `JH-I54` are done.

Source: the discussion of `P-C18` point 1 (test support). `tengri-java-test-support` must build fakes and conformance tests on the public API, and `tengri-java-core` holds the implementation of the `Tengri` object, so test support cannot depend on it without a cycle with the core tests.

## Why

1. **Test support needs an API-only module.** A fake component helper and conformance tests (`P-C18` point 1) are used by hosts, by component authors and by the core tests. If they depend on the module that holds the implementation, the core tests cannot use them.
2. **The shims should not see the implementation.** A shim is a component of the host. It should depend on what a component may use, and so on the API only.
3. **A host should compile against the API.** The host chooses the implementation at run time, as with any API and implementation pair.

## The design in brief

- **`tengri-java-api`** (`com.diamondq.tengri.java:tengri-java-api`, folder `java/tengri-java-api`): the contracts and records that a host, a component and a shim use, the annotations, the errors, the `shim` package, and the two classes that generated code and the filter need on every side, `RecordRules` and `CapabilityFilter` (with the CEL dependency of `JH-D25`). It holds no tests that need the implementation. The tests of `RecordRules` and `CapabilityFilter` are in `tengri-java-impl`, which is not a perfect separation, and which the user accepts.
- **`tengri-java-impl`** (`com.diamondq.tengri.java:tengri-java-impl`, folder `java/tengri-java-impl`): the implementation of `Tengri` and everything it needs, and all the tests that exist now in `tengri-java-core`.
- **`Tengri` is a contract** with a static `builder()` that finds the implementation with a `ServiceLoader`. The implementation module registers it in `META-INF/services`. The `Tengri` object still holds no global state (`JH-D6`): the loader finds a factory, and each `build()` makes a new object. A missing implementation is a `TengriException` that names the module.
- **The shims, the schema generator and `tengri-java-test-support` depend on the API only.** A shim that needs a class that is not in the API is a decision that we make together (the questions below), and not a dependency on the implementation.
- **`CoreApiDependencyTest`** (`jh_d2_*`) checks the API module: it must declare no dependency on a shim or on the implementation and have none on its class path.
- **The artifact `tengri-java-core` ends.** `JH-D2`, `JH-D9` and `JH-D10` name it, and the words "the core API" in the other records (`JH-D19`, `JH-D20`, `JH-D24`, `JH-D31`, `JH-D34`, `JH-D36`, `JE-D1`, `JE-D2` and others) mean the API from now on. `dq-design search "core API"` lists them. The supersession and the citation corrections are made when the change is taken on.

## What the shims use now, and where it goes

The shims import these from `tengri-java-core`. Whatever is not in the API after the split needs a decision.

- **In the API, with no question:** `Tengri` (as a contract), `ComponentFinder`, `InstanceEntry`, `StartPolicy`, `TengriAware`, `Contract`, `ContractMethod`, `ReturnsInstance`, `TengriException`, `TengriInvalidCallException`, `JavaShim`, `EmbeddedComponent`, `EmbeddedComponentRegistry`, the `shim` package, the `configuration` package, `RecordRules` and `CapabilityFilter`.
- **Used by the shims, and not yet placed:** `TengriProxy` (2 imports), `TengriAny` (2), `AnyCallCheck` (2), `ComponentCapabilities` (3) and `InstanceChildren` (4). `JH-D31`, `JH-D34`, `JH-D35` and `JH-D36` say that the core API gives them to the shims, so that every shim behaves the same (`EO-D3`). The questions below place them.
- **Used by the implementation only:** the body of `Tengri`, which makes the JAR shim and the embedded shim by class name (`JAR_SHIM_CLASS` and `EMBEDDED_SHIM_CLASS`).

## Not in this change

- The fake shim, the fake component, `TestTengri` and the conformance tests. They are `P-C18` point 1, which waits for this change.
- A change of behaviour. This is a move and a new seam, and every present test passes in `tengri-java-impl` as before.
- A module system (`JH-D4`).

## Questions to settle when accepted

1. *(done; by JH-D37)* Where do `TengriProxy`, `TengriAny`, `AnyCallCheck`, `ComponentCapabilities` and `InstanceChildren` go? All of them are used by more than one shim. Moving them to the API makes it hold real logic (the proxy and the child bookkeeping), and leaving them in the implementation would make each shim depend on it. A middle way is to put each behind a contract of the API, which the implementation provides by the `ServiceLoader` as well.
2. *(done; by JH-D37)* Is the `ServiceLoader` seam one factory contract of the API (`TengriFactory`, with `Tengri.Builder newBuilder()`), or does the API name the `Builder` and the implementation provide the `Tengri` it builds? How does the host choose when two implementations are on the class path?
3. *(done; by JH-D37)* Is this a new decision that supersedes `JH-D2`, `JH-D9` and `JH-D10` and modifies the others that say "the core API", or one new decision with a short list of citation corrections? Either way, the user approves.
4. *(done; by JH-I52)* Does the order matter with `P-C18`? Point 1 of `P-C18` waits for this change, and points 2 to 4 (decimal and list config entries, the list of available components, the restart) change the API and the implementation, so they are easier to do after the split.
