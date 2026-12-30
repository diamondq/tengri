# Embedded Shim

The shim for components that are embedded in the host, and the details of implementing an embedded component. It is always
available, but it loads only embedded components, so it cannot have new shims added dynamically.

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JE-D1** *(approved; revised 2026-12-28)* **An embedded component is registered in code.**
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

- **JE-D3** *(approved; modified by JH-D42)* **The instances of an embedded component.**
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

## Questions
