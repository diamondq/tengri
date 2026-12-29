# P-C11 The Java embedded shim

Summary: P-C11 Status: done Scope: JE Desc: Design and build the embedded shim (`JE-`): the always-available Java shim for components that are objects in the host's own process, registered by the host in code, so that a host and the tests use a component without a JAR, a server or a program. The Tengri object makes it with the Tengri JAR shim.

- *Created:* 2026-12-28
- *Outcome:* The embedded shim is built and tested: `EmbeddedComponent` and `EmbeddedComponentRegistry` in the core API with the builder and Tengri registration methods and `build()` making the embedded shim before the Tengri JAR shim (JH-I26; JH-D22), `EmbeddedShim` in `tengri-java-shim-embedded` (JE-I1; JE-D1 to JE-D3), and the manual page `manual/embedded-components.md` with a tested worked example (JE-I2).
- *Spawned:* `JE-D1`, `JE-D2`, `JE-D3`, `JH-D22`, `JH-I26`, `JE-I1`, `JE-I2`

Source: the user's request of 2026-12-28 to write a change that implements the embedded shim (`JE`) from the existing
design. `P-C4` named it and left it unbuilt; `JH-D19` point 5 says the Tengri object makes only the Tengri JAR shim
until the embedded shim has a design.

## Why

`EO-D10` names two first shims, the Tengri JAR shim and the embedded shim, and `P-C4` required both to be always
available. The JAR shim is built (`JT-D1` to `JT-D7`), and so are the HTTP shim (`P-C7`) and, in design, the process
shim (`P-C9`). The embedded shim is only a module with a `package-info` and a subsystem with no decisions
(`design/java-embedded-shim/design.md`). Without it:

- a host that has a component class on its own class path (an application that ships its components, or a test) must wrap it
  in a JAR with manifest headers to use it;
- the Java fake component and the conformance tests of `P-C2` requirement 18, which `P-C4` left open, have no shim to run
  in;
- the proof of `P-C4` (one of medialy's contracts through tengri) has no simple placement.

## Direction already set

1. **Embedded means in the host's process** (`EO-D3`): the shim loads no code, opens no class loader and starts no
   process. It "loads only embedded components" and "cannot have new shims added dynamically" (`design/java-embedded-shim/design.md`).
2. **It implements the same contracts as the JAR shim:** `JavaShim` (`JH-D17`), with `describeShim`,
   `configShim`, `discover`, `describe`, `start`, `stop`, `restart`, `reconfigure`, `running` and `resolve`
   (`EO-D14`, `EO-D15`), and an instance has its own capability values (`EO-D17`).
3. **No scanning.** The registry of medialy refuses `ServiceLoader` and class-path scanning (`medialy-VC-D15`, as
   `JH-D5` records for the host), so the host names each embedded component in code, through the builder of the Tengri
   object.
4. **Same module and rules.** The module `tengri-java-shim-embedded` already exists under `java/shims/` (`JH-D2`,
   `JH-D8` to `JH-D10`), in the package `com.diamondq.tengri.shim.embedded`. The core API stays free of a Maven
   dependency on it and loads it by name, as it does the JAR shim (`JH-D19` point 2).
5. **Tests are decision-named** (`je_d<n>_*`), and the shim is tested directly and through `Tengri.builder()`, as
   `JarShimTest` does.

## Scope

- The decisions of `JE-` in `design/java-embedded-shim/design.md`, and its `implementation.md` (the subsystem has none
  yet).
- The shim class, its public API for registering an embedded component, and its tests.
- The change to the builder of the Tengri object and to `build()` (`JH-D19`), so that it makes the embedded shim.
- A manual page, `manual/embedded-components.md`, on how a host registers a component and how an author writes one.

## Not in this change

- The Java fake component and the conformance tests of `P-C2` requirement 18, and the guide for a component author
  (requirement 19): they use this shim but are their own work.
- Moving a medialy contract to tengri.
- Any other language's embedded shim.
- Streaming, asynchronous calls and cancellation (`ES-D9`, `EO-D13`).

## Questions to settle when accepted

1. *(done; by JE-D1)* How does the host register an embedded component? A proposal: the builder of the Tengri object has
   `embeddedComponent(EmbeddedComponent)`, repeatable, where `EmbeddedComponent` is a record in the core API (so the core API
   needs no dependency on the shim, `JH-D2`): the `componentId`, the `contractId`, the capability values, the config
   entries, and a factory `ComponentConfig -> Object`. A component class annotated with `@Contract` gets a helper
   that fills the `contractId` from the annotation of its contract.
2. *(done; by JE-D2)* How does the Tengri object hand the registrations to a shim that it loads by name (`JH-D19` point 2)? A proposal:
   the core API defines a small Java interface, `EmbeddedComponentRegistry`, that the embedded shim implements next to
   `JavaShim`; `build()` loads the shim by name, and calls `register` for each `EmbeddedComponent` before
   `configShim`. Another option is a constructor of the shim that takes the list, called by reflection.
3. *(done; by JE-D3)* Does `start` make a new object each time, as the JAR shim does (`JT-D6` point 3, `EO-D14` point 3), or may a host
   register one existing object (a singleton that every instance shares)? A proposal: the factory form only. A host
   that wants one object returns it from the factory, and then `stop` does not close it. An instance that is
   `AutoCloseable` is closed by `stop` only when the registration says it owns the object.
4. *(done; by JE-D3)* How does an embedded component receive its config? A proposal: the factory takes the `ComponentConfig`, as the entry
   class of the JAR shim does (`JT-D7`); `restart` calls it again with the instance's config and `reconfigure` with the
   new one, and a failed `reconfigure` keeps the old object and config (`EO-D14` point 4).
5. *(done; by JE-D3)* What does `describeShim` return, and may the shim be configured at all? A proposal: no entries, and `configShim` of
   an empty config succeeds (`EO-D15` point 1). The components are registered before it, not through it.
6. *(done; by JE-D2)* Does `discover` use a seed? A proposal: the list of components changes only by a `register` call before `configShim`,
   so `discover` always returns the same components, with a constant seed and `full` true when the seed differs, as
   `EO-D15` point 2 allows for a shim that does not scan.
7. *(done; by JE-D1)* May a component be registered or removed after the Tengri object is built? A proposal: no. The registrations are fixed
   at `build()`; a later change is a new Tengri object. This keeps `discover` simple and matches the "cannot have new
   shims added dynamically" of the subsystem.
8. *(done; by JE-D3)* Is there an auto start, as `JT-D5` has? A proposal: yes, a registration may say `autoStart`, with the same rules as
   `JT-D5` (an empty config, in `running()`, a failure is a logged warning), so that a host can have a service-like
   component running from the start.
9. *(done; by JE-D1)* What happens on a duplicate component id? A proposal: `build()` fails with a `TengriException`, since the host wrote
   both registrations itself, unlike two JAR files in a folder, where the first wins (`JT-D4`).
10. *(done; by JH-D22)* What is the order of the shims, when the same component id could be in the JAR shim and in the embedded shim? A
    proposal: the instance id carries the name of the shim (`JH-D19` point 3), so there is no clash, and `find` lists
    the embedded instances first.
11. *(done; by JH-D22)* Are there changes to `JH-D19`? Yes: point 5 is dropped and `build()` makes the embedded shim as well. A proposal:
    `JH-D19` is modified by a new `JH-` decision that says so, and the JAR shim stays as it is.

## Implementation outline (to become items once accepted)

1. Decisions of `JE-` from the answers, and the modification of `JH-D19`.
2. `EmbeddedComponent` and the registry contract in the core API, and the builder method.
3. `EmbeddedShim` in the shim module, with its unit tests (`je_d*`).
4. The `build()` change, with a test through the builder.
5. The manual page.
