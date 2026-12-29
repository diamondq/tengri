# P-C24 The host exports its code as components

Summary: P-C24 Status: open Scope: project Desc: Explore how the host environment can quickly and easily export code it already has as components that other components can find and use, with little or no wrapper code.

- *Created:* 2026-12-29
- *Spawned:*
- *Outcome:*

Source: the user's request of 2026-12-29 to create a change to explore the ability for the host environment to quickly and easily export code it already has as components to other components.

## Why

1. **A host has code that components want.** An application that embeds Tengri already has a database pool, a logger, a mailer or a clock. A component that needs one should find it as a component (`P-C23`), and the host should not have to write a full component for each.
2. **The embedded shim registers components in code** (`JE-D1`, `EmbeddedComponentRegistry` in `JE-D2`), but a component there is a whole `EmbeddedComponent` with its capabilities and config. For an existing object that is a lot of ceremony.
3. **The contract comes from a schema** (`JH-D15`). The generated interface is the contract between the components, so an exported object must be shown to the others as an implementation of one.

## What to explore

1. **Register an object.** A call such as `registry.export(Mailer.class, mailer)` that makes an embedded component from an existing object and a generated interface, with the capabilities and `componentId` derived or given in one line.
2. **Register a factory.** The same, for an object that is made per user (an instance with its own config, `ShimConfig`) and not one shared object.
3. **Adapt a class that does not implement the contract.** An annotation, a method reference or a small adapter, against requiring the host's class to implement a generated interface.
4. **Life cycle.** Who stops an exported object (the host owns it, so the component stop must not close it), and whether the host can withdraw it.
5. **Visibility.** Which components may see an export, and whether the host marks an export private to chosen components.
6. **Class loading.** The host's classes are on the parent class path. The exported contract must be one that the component JARs also see (`P-C23`, point 3 of "What to explore").
7. **Other languages.** Whether the same idea (the host exports an existing service) can be shown to an HTTP or process component through a binding (`EH-`, `EX-`).

## The design in brief

- **Depends on `P-C23`.** The exported object is only useful when a component can find and use another one, so the first test of this change is the consumer component of `P-C23` finding an exported object of the host instead of a component JAR.
- **The shortest path wins.** The measure is the number of lines that a host writes to export an existing object. The exploration starts with the one-line forms (points 1 and 3) and adds more only where they fail.
- **Then the records**, as for `P-C23`: a proposed decision for each gap, an item for each approved decision.

## Not in this change

- How a component finds another component in general (`P-C23`).
- Remote export: a host exporting to components in another process or machine.

## Questions to settle when accepted

1. Is the export in the embedded shim only (`EmbeddedComponentRegistry`), or in the Tengri object so that it holds for any shim?
2. Is the contract of an exported object always a generated one (`JH-D15`), or may a host export a plain Java interface with no schema?
3. Is an export shared by default (one object, many users), as `StartPolicy.IF_NONE` is?
4. May the host export a class by annotation scan, or only by explicit call?
