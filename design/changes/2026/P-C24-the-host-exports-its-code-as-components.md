# P-C24 The host exports its code as components

Summary: P-C24 Status: blocked; by JH-I74, JH-I77, JH-I78, JH-I80 Scope: project Desc: Explore how the host environment can quickly and easily export code it already has as components that other components can find and use, with little or no wrapper code.

- *Created:* 2026-12-29
- *Spawned:* `JE-D6`, `JE-D7`, `JE-I12`, `JE-I13`
- *Outcome:*

Source: the user's request of 2026-12-29 to create a change to explore the ability for the host environment to quickly and easily export code it already has as components to other components.

Revised 2026-12-30 against the approved decisions of `P-C23` and `P-C26` (see "What P-C23 and P-C26 settled" and "What the code has today"). The numbers of the points of "What to explore" are kept, because `P-C23` cites point 5; a point that no longer applies is struck through, as `P-C23` does.

## Why

1. **A host has code that components want.** An application that embeds Tengri already has a database pool, a logger, a mailer or a clock. A component that needs one should find it as a component (`P-C23`), and the host should not have to write a full component for each.
2. **The embedded shim registers components in code** (`JE-D1`, `EmbeddedComponentRegistry` in `JE-D2`), and the call is already one line: `EmbeddedComponent.of(id, Mailer.class, null, null, true, false, config -> mailer)`. The ceremony is not the number of lines but what the host must know to write it: seven positional arguments (two `null`, two booleans whose meaning is easy to get wrong: `autoStart` and `ownsObject`), a factory that ignores its config, and a `componentId` that the host must invent. The aim is to remove those, not to shorten a call that is already short.
3. **The contract comes from a schema** (`JH-D15`). The generated interface is the contract between the components, so an exported object must be shown to the others as an implementation of one. `EmbeddedComponent.of` already requires `@Contract` on the interface.

## What P-C23 and P-C26 settled

These are approved and need no exploration here. They fix the shape of an export:

- **An exported object is an embedded component.** `JE-D1` to `JE-D3` already give registration at `build()` or later, removal (which stops the running instances first), `autoStart`, and a factory that is called at each `start`, `restart` and `reconfigure`. `ownsObject` already decides whether the stop closes the object (`JE-D3` point 2); with `false` the component stop does not close an object that the host owns, which answers the first half of point 4.
- **A consumer reaches it by the routes of `P-C23`.** A declared config entry of kind `instance` with a `filter` such as `(componentId=<id>)` (`EO-D42`, `ES-D37`, `JT-D11`), or an imperative `acquire` through the handle of the consumer (`EO-D41`, `JH-D51`). `EO-D17` adds `componentId` to the values of every instance, so an export needs no capability to be found by id.
- **What the consumer holds is a proxy.** One proxy per instance, never replaced, which implements the contract only (`EO-D34`, `JH-D41`). The host's own object is never handed out. A call after the withdrawal gives the "instance gone" error (`EO-D34` point 4).
- **Only the host stops it.** An instance that the host started is stopped by the host only, and a component that tries gets `TengriInvalidCallException` (`EO-D41` point 1). A consumer that acquired an export with `ALWAYS` owns that instance, but the instance is an ordinary one over the host's object, and with `ownsObject` false its stop leaves the object alone.
- **Class loading is solved for an export.** A shared contract is on the host class path (`JH-D55`), and the host's own classes are there too. Point 6 only needs a test, not a design.
- **The close order protects the host's object.** Consumers close before their providers (`JH-D53`), so a consumer's `close()` can still call the exported object, provided the host closes the Tengri object before it closes its own resources (see "What to explore", point 11).
- **The remote shims are out.** The HTTP and process shims bind systems that do not know Tengri and never ask for a component (`P-C23`, "Correction on the remote shims"). A remote Tengri host that could use an export is `P-C35`.

## What the code has today

- `EmbeddedComponent` (a record in the core API, so the core API needs no dependency on the shim, `JH-D37`) with the factory `Function<ComponentConfig, Object>`, and `EmbeddedComponent.of` that takes the contract id from `@Contract`. The builder and the Tengri object have `embeddedComponent(...)` (`JE-D1`); the Tengri object has `removeEmbeddedComponent(componentId)`. A duplicate `componentId` raises at once (`JE-D1` point 3).
- A factory that is called at each `start`, so a shared object is a factory that returns the same object. Two instances (an `ALWAYS` acquire) are then two proxies over one object.
- A component that has `autoStart` runs with an empty config at once, and a failure is a logged warning (`JE-D3` point 4). A component without it is only started by an `acquire` with `IF_NONE` or `ALWAYS`, and `find` does not see it (`EO-D18`). This warning is one of those that `P-C36` reviews against `EO-D38`.

## What to explore

1. **Register an object.** A call such as `export(Mailer.class, mailer)` on the builder and on the Tengri object, made on `EmbeddedComponent.of`, with the defaults that a plain object needs: `autoStart` true (so that `find` sees it), `ownsObject` false (the host owns it), no config entries, and a `componentId` that is derived or given in one line. The exploration is what the defaults should be and what a `componentId` derived from the contract does when the host exports two objects of one contract (two data sources): a name, a capability value that tells them apart (`EO-D17`), or both.
2. **Register a factory.** The same, for an object that is made per user (an instance with its own config, `ShimConfig`) and not one shared object, with the config entries (`EO-D15` point 4) given in the call. A factory that is called at each `start` also decides what `restart` and `reconfigure` do for an exported object (`JE-D3` point 3): for a shared object, nothing changes behind the proxy.
3. **Adapt a class that does not implement the contract.** An annotation, a method reference or a small adapter, against requiring the host's class to implement a generated interface. Two limits come from the approved design: the contract methods return data or a component (`EO-D36` points 1 and 2), so an adapter whose method returns another of the host's plain objects fails with `ComponentFailed` unless that object is itself exported or handed through `@ReturnsInstance`; and the errors of a contract are the declared ones, so the adapter must map the host's own exceptions to them.
4. ~~Life cycle.~~ Half answered (see "What P-C23 and P-C26 settled"): the host owns the object and the component stop does not close it (`ownsObject` false). **Open:** the host withdraws an export with `removeEmbeddedComponent`, which stops the running instances and so ends every consumer's proxy with the "instance gone" error. Does `export` give back a small handle (an `AutoCloseable`, or the `componentId`) so that the host can withdraw it, and does the host want a withdrawal that waits for the calls that run (`JH-D41` point 4 does this for a swap)?
5. **Visibility.** Which components may see an export, and whether the host marks an export private to chosen components. New since `P-C23`: a handle is made for each component instance (`JH-D51`), so the host has a caller identity to check, which it had not when this point was written. `P-C23` gave no grant of authority over instances and dropped a filter-based grant, and nothing today limits `find`. The exploration is whether visibility is needed at all (a host that exports a database pool to a component it does not trust), and if so whether it is a filter on the export that names the consumer `componentId`s, or a check at `find` and `acquire` for every instance and not only an export.
6. ~~Class loading.~~ Settled by `JH-D55`: the host's classes are on the host class path with the shared contract. **To do:** one test (see "The design in brief") that an exported object of the host and a JAR consumer share the contract `Class`.
7. ~~Other languages.~~ *Dropped (2026-12-30):* the HTTP and process shims bind systems that do not know Tengri, so they cannot use an export (`P-C23`, "Correction on the remote shims"). A remote Tengri host that can is `P-C35`.
8. **What a host's object may do.** An exported object may implement `TengriHandleAware` (`JH-D51`), `TengriReconfigurable` or `TengriCapabilityReporter` to get a handle or to report capabilities, as any embedded object. Does `export` accept those unchanged, and is a host object that uses the finder (an exported object that itself acquires another component) a case that needs a test, since its handle must own what it started?
9. **A failed export.** A missing `@Contract`, an object that is not an instance of the contract, and a duplicate `componentId` are faults of the host's code, so they raise at the call (`EO-D38`, `JE-D1` point 3). The exploration is only that `export` checks the object against the contract class, which `EmbeddedComponent.of` does not do today (the factory returns `Object`), so a wrong object fails at the first `start` and not at `export`.
10. **Capability values.** An exported object has the values that the host gives (`EO-D17`) and none are computed from the object. Whether `export` takes them as an optional map, and whether an exported object may report its own after the start (`TengriCapabilityReporter`, `JE-D5`).
11. **The close of the host.** `Tengri.close()` stops the consumers first (`JH-D53`) and an exported object has `ownsObject` false, so it is never closed by Tengri. The host must close the Tengri object before it closes the pool, the logger or the mailer, or a consumer's `close()` calls a closed object. Whether this is only documented (in the embedded components manual page, `JE-I2`) or the host can register the order.

## The design in brief

- **Depends on `P-C23`, and builds on its implementation items** (`JH-I74` to `JH-I80`, `JT-I13`, `JT-I14`), which are being built. The handle, the declared dependency, the finder order, the reservation and the close order that an export relies on do not exist in the code yet, so this change must not invent them.
- **The first tests are rows of the matrix of `P-C23`** (`JH-D56`: the module `java/tengri-java-integration-test`, the four pairs and the two ways of use), with the provider an exported host object: an embedded-export-to-JAR consumer and an embedded-export-to-embedded consumer, each by a declared entry and by `acquire`. The scenarios that matter most: find and call; two exports of one contract (the first match, by the order of the shim, `EO-D39`); the withdrawal while a consumer holds the proxy; a consumer that tries to stop the export; the close order; the shared contract `Class` (point 6).
- **The shortest path wins.** The measure is what the host must know and write to export an existing object, not only the lines (Why, point 2). The exploration starts with the one-line forms (points 1 and 3) and adds more only where they fail.
- **Then the records**, as for `P-C23`: a proposed decision for each gap (or a question when no answer can be recommended), an item for each approved decision, with the tests with each item.

## Not in this change

- How a component finds another component in general (`P-C23`, with its decisions `EO-D39` to `EO-D42`, `ES-D37`, `JH-D51` to `JH-D56`, `JT-D10` and `JT-D11`).
- A change to how an embedded component runs (`JE-D3`): the export is a helper over it, not a second kind of component.
- Remote export: a host exporting to components in another process or machine, or to the HTTP and process shims. That is `P-C35`.
- Scanning the class path for classes to export (`JE-D1`, `JH-D5`: nothing is scanned, the host names each component).

## Questions to settle when accepted

The user agreed to the proposal on 2026-12-30: the one-line `export` over the embedded component, a withdrawal handle, no visibility in the first version, and the adapter and annotation left until a case needs them. The decisions that record it are `JE-D6` and `JE-D7`, approved by the user on 2026-12-30. The questions that are deferred (`JE-Q1`, `JE-Q2`) are left out of `Spawned`, because a deferred record keeps a change from closing (as `JT-Q2` is for `P-C23`).

1. *(done; by JE-D6)* Is the export in the embedded shim only, or in the Tengri object so that it holds for any shim? *Answer: it is in the core API, on the builder and on the Tengri object, and made on `embeddedComponent` (`JE-D1`). No other shim runs host objects in the JVM, and the core API cannot depend on the shim (`JH-D37`), so the question is a name and a shape, not a placement.*
2. *(done; by JE-D6)* Is the contract of an exported object always a generated one (`JH-D15`), or may a host export a plain Java interface with no schema? *Answer: always a generated one with `@Contract`. The finder finds by contract id (`EO-D18`), `EmbeddedComponent` requires a contract id, and a component with no schema has no capability or error model to give the others. The one-line forms stay one line because the generated interface is the contract.*
3. *(done; by JE-D6)* Is an export shared by default (one object, many users), as `StartPolicy.IF_NONE` is? *Answer: yes. The default is `autoStart` true, `ownsObject` false and a factory that returns the same object, so that `find` sees it and an `ALWAYS` acquire gives a second proxy over the same object. A per-user object is the factory form (point 2).*
4. *(done; by JE-D6)* May the host export a class by annotation scan, or only by explicit call? *Answer: only by explicit call (`JE-D1`, `JH-D5`). Whether an annotation on a class, passed to `export` by name, replaces the adapter of point 3 is `JE-Q2`, deferred.*
5. *(done; by JE-D7)* Does `export` return something that withdraws it (point 4)? *Answer: yes, a `TengriExport` whose `close()` is `removeEmbeddedComponent`.*
6. *(done; by JE-Q1)* Is visibility needed in the first version (point 5), or is it left out until a host needs it? *Answer: left out, as the deferred `JE-Q1`.*
7. *(done; by JE-D7)* Does `export` check at the call that the object is an instance of the contract (point 9)? *Answer: yes.*
