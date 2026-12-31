# Embedded Shim

The shim for components that are embedded in the host, and the details of implementing an embedded component. It is always
available, but it loads only embedded components, so it cannot have new shims added dynamically.

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JE-D1** *(approved; modified by JE-D6; revised 2026-12-28)* **An embedded component is registered in code.**
  The host names each embedded component; nothing is scanned (`JH-D5`):
  1. `EmbeddedComponent` is a record in the core API, so that the core API needs no dependency on the shim (`JH-D37`). It
     has the `componentId`, the `contractId`, the capability values (`EO-D17`), the config entries (`EO-D15` point 4),
     `autoStart`, `ownsObject` and a factory from a `ComponentConfig` to the instance. A helper fills the
     `contractId` from the `@Contract` of the contract.
  2. The builder of the Tengri object has `embeddedComponent(EmbeddedComponent)`, repeatable. The Tengri object also has
     `embeddedComponent(EmbeddedComponent)` and `removeEmbeddedComponent(componentId)`, so that a component is registered or removed
     after `build()`. Removing a component stops its running instances first.
  3. A component id that is already registered raises a `TengriException`: at `build()` for the builder, at the call
     for a later registration. The host wrote both registrations itself, unlike two JARs in a folder (`JT-D4`).

- **JE-D2** *(approved)* **The Tengri object hands the registrations to the shim.**
  1. The core API defines `EmbeddedComponentRegistry`, a small contract with `register(EmbeddedComponent)` and
     `remove(componentId)`. The embedded shim implements it next to `JavaShim` (`JH-D17`).
  2. `build()` loads the shim by name (`JH-D19` point 2), calls `register` for each registered component and then
     `configShim`. A later registration or removal on the Tengri object calls the registry of the shim.
  3. `discover` (`EO-D15` point 2) gives a `seed` that changes with each registration or removal. A call with an older
     seed returns the instances added and removed since then; an unknown seed gives a full result.

- **JE-D3** *(approved; modified by JH-D42, JE-D8, JE-D9)* **The instances of an embedded component.**
  The shim implements the shim contract (`EO-D14`, `EO-D15`) like the Tengri JAR shim (`JT-D6`):
  1. `describeShim` returns no entries and `configShim` of an empty config succeeds. The components are registered
     before it, not through it. `describe` returns the entries and the capability values of the registration.
  2. `start` calls the factory with the `ComponentConfig` and makes a new instance each time. A host that wants one
     object returns it from the factory. `stop` closes the object only when it is `AutoCloseable` and the
     registration has `ownsObject`.
  3. `restart` calls the factory again with the config of the instance, and `reconfigure` with the new config. A
     failed `reconfigure` keeps the old object and config (`EO-D14` point 4). An instance keeps the capability values
     of its registration (`EO-D17`).
  4. A component with `autoStart` is started with an empty config, as `JT-D5` says: when `configShim` succeeds, and when
     it is registered later. The instance is in `running()`, and a failure is a logged warning.

- **JE-D4** *(approved; modified by JH-D43, JH-D49; revised 2026-12-30)* **The embedded shim wraps returning components and asks for capabilities.**
  The embedded shim implements `EO-D23`, `EO-D35` and `EO-D26` for an embedded component (`P-C13` requests 4 and 6):
  1. For a contract that carries `@ReturnsInstance` (`JH-D31`), it puts the proxy of the core API around the instance. Another contract gets the real object, as before (`JE-D3`).
  2. When a marked method returns an object that the host knows (`Tengri.instanceOf`), it returns that instance
     (`EO-D26`). Otherwise it registers the object as a child (`EO-D35`) and gives the caller its wrapped object. When the
     child stops, the shim closes its object if it is `AutoCloseable`.
  3. When the contract has `instanceCapabilities`, the shim calls `capabilities(described)` on the instance after
     `start` (before it returns), `restart` and `reconfigure`, and after the start of a child.

- **JE-D5** *(approved)* **The embedded shim asks through TengriCapabilityReporter.**
  This is what the shim does since `P-C28` (`ES-D28`, `EO-D33`, `JH-D43`), in place of point 3 of `JE-D4`, which is not edited:
  1. After `start` (before it returns), `restart` and `reconfigure`, and after the start of a child, the shim asks the
     instance through the helper of `JH-D36`, which calls `reported(described)` when the instance implements
     `TengriCapabilityReporter`. An instance that does not implement it gives no answer, and the described values stand.
  2. The shim never calls a method named `capabilities`, whatever the contract says (`JH-D44` point 3).

- **JE-D6** *(approved; modifies JE-D1; modified by JE-D9)* **An object is exported in one call.**
  This adds to `JE-D1` (`P-C24`): the host exports an object it already has as an embedded component, with no wrapper:
  1. The builder and the Tengri object have `export(Class contract, Object object)`, in the core API (`JH-D37`), made on
     `EmbeddedComponent.of`. The result is an ordinary embedded component (`JE-D1` to `JE-D3`), found by `find` and
     `acquire`, declared by `EO-D42`, and seen by a consumer as a proxy (`EO-D34`). The contract is a generated one with
     `@Contract` (`JH-D15`); a plain interface is not exported.
  2. The defaults are `autoStart` true (so that `find` sees it), `ownsObject` false (the host owns the object), no
     config entries, and a factory that returns the object, so every instance over it shares it. An optional `name` is
     the `componentId`, else the contract id (the form is to confirm). An optional map gives capability values
     (`EO-D17`) that tell apart two exports of one contract. A taken id raises (`JE-D1` point 3).
  3. `export(Class contract, Function<ComponentConfig, Object> factory, List<ConfigEntryDescription> entries)` is for
     an object made per user: each `start` calls the factory (`JE-D3` point 2), `autoStart` is false and `ownsObject`
     true. A factory that returns an object that others hold uses `embeddedComponent` directly.
  4. Nothing is scanned (`JH-D5`): an export is an explicit call.

- **JE-D7** *(approved)* **An export checks its object and can be withdrawn.**
  This completes `JE-D6` (`P-C24`):
  1. `export` checks at the call, as a fault of the host's code (`EO-D38`): that the contract has `@Contract`, that the
     object of the first form is an instance of the contract, and that the id is free. Each raises
     `TengriInvalidCallException`. The result of a factory is checked at each `start`, which raises `ComponentFailed`.
  2. `export` returns a `TengriExport` (the name is to confirm) with the `componentId` and a `close()` that raises no
     checked error. `close()` is `removeEmbeddedComponent` (`JE-D1` point 2): it stops the running instances first, so a
     consumer that holds a proxy gets the error of an instance that is gone (`EO-D34` point 4). It does not close the
     object of the first form. A second call does nothing.
  3. A consumer cannot stop an export: an instance that the host started is stopped by the host only (`EO-D41`).
  4. The host closes the Tengri object before it closes the resources that it exported, so that a consumer's `close()`
     can still call them (`JH-D53`). The manual page says so; the host registers no order.

- **JE-D8** *(approved; modifies JE-D3)* **A fault of an embedded component is raised, and only an I/O failure warns.**
  This replaces the logged warnings of `JE-D3` point 4 and of the registration of a component (`P-C36`, `EO-D38`):
  1. A component with `autoStart` that does not start with an empty config has a fault: its constructor throws, or its
     config is invalid, which `JT-D5` point 1 forbids. It stays registered and listed, `configShim` and `build()` still
     succeed, and `describe` and `start` of it raise `ComponentFailed` with the cause.
  2. A failure that the shim can tell apart as an I/O failure is transient: it warns and the next start tries again.
     Any other failure cannot be told apart and is a fault (`EO-D38` point 3).
  3. Registering a component whose capabilities break the contract (`ES-D25` point 3) raises the invalid call error
     at the registration. It is no longer left out with a logged warning.

- **JE-D9** *(approved; modifies JE-D3, JE-D6; modified by JE-D10)* **One object is behind one instance.**
  This settles point 7 of `P-C39` under `EO-D38`: the shim tells instances apart by their object, so one object behind
  two instances would look like two identical ones.
  1. Registering an object that another registration already holds (`export(Class, Object)`, `JE-D6`) raises the
     invalid call error at the registration, as a taken component id does (`JE-D1` point 3).
  2. A factory is only called at `start`, so its object cannot be known earlier. A `start`, `restart` or `reconfigure`
     whose factory returns an object that is already behind another running instance raises `ComponentFailed`, which
     names that instance. No new instance is made.
  3. An exported object has one instance. A second `start` of it raises `ComponentFailed`. This replaces "every
     instance over it shares it" in `JE-D6` point 2.

- **JE-D10** *(approved; modifies JE-D9)* **Stopping the instance of an exported object ends the export.**
  This settles what `JE-D9` point 3 leaves open after the `stop` (`P-C39`):
  1. `stop` of the instance of an exported object (`export(Class, Object)`, `JE-D6`) also removes the component, as
     `removeEmbeddedComponent` does (`JE-D1` point 2), so the object cannot be started again: `start` of it raises
     `ComponentNotFoundException`.
  2. A later `export` of the same object is a fresh export. The component id is free again (`JE-D1` point 3), and
     `JE-D9` point 1 finds no registration that holds the object.

## Questions

- **JE-Q1** *(deferred)* **Visibility of an export.**
  Deferred until a host needs it. Nothing limits `find` or `acquire` for any instance, an export included, and `JH-D51`
  gives each component a handle that could be the identity of a check. Whether an export may be private to chosen
  components, by a filter on the export or by a check at `find` and `acquire` for every instance, has no answer to
  recommend without a host that needs it (`P-C24` point 5). Out of the first version so that an export is not
  more limited than any other instance.

- **JE-Q2** *(deferred)* **An adapter or an annotation for a class that does not implement the contract.**
  Deferred until a case shows that `export` of an object that implements the contract is not enough. The limits that
  an adapter meets are known: a contract method returns data or a component (`EO-D36`, so a plain object of the host
  fails with `ComponentFailed`), and the errors are the declared ones, so the host's exceptions must be mapped
  (`P-C24` point 3). Whether an annotation on a class passed to `export` replaces the adapter is part of the question.
