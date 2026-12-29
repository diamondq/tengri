# P-C24 The host exports its code as plugins

Summary: P-C24 Status: open Scope: project Desc: Explore how the host environment can quickly and easily export code it already has as plugins that other plugins can find and use, with little or no wrapper code.

- *Created:* 2026-12-29
- *Spawned:*
- *Outcome:*

Source: the user's request of 2026-12-29 to create a change to explore the ability for the host environment to quickly and easily export code it already has as plugins to other plugins.

## Why

1. **A host has code that plugins want.** An application that embeds Tengri already has a database pool, a logger, a mailer or a clock. A plugin that needs one should find it as a plugin (`P-C23`), and the host should not have to write a full plugin for each.
2. **The embedded shim registers plugins in code** (`JE-D1`, `EmbeddedPluginRegistry` in `JE-D2`), but a plugin there is a whole `EmbeddedPlugin` with its capabilities and config. For an existing object that is a lot of ceremony.
3. **The interface comes from a schema** (`JH-D15`). The generated interface is the contract between the plugins, so an exported object must be shown to the others as an implementation of one.

## What to explore

1. **Register an object.** A call such as `registry.export(Mailer.class, mailer)` that makes an embedded plugin from an existing object and a generated interface, with the capabilities and `pluginId` derived or given in one line.
2. **Register a factory.** The same, for an object that is made per user (an instance with its own config, `ShimConfig`) and not one shared object.
3. **Adapt a class that does not implement the interface.** An annotation, a method reference or a small adapter, against requiring the host's class to implement a generated interface.
4. **Life cycle.** Who stops an exported object (the host owns it, so the plugin stop must not close it), and whether the host can withdraw it.
5. **Visibility.** Which plugins may see an export, and whether the host marks an export private to chosen plugins.
6. **Class loading.** The host's classes are on the parent class path. The exported interface must be one that the plugin JARs also see (`P-C23`, point 3 of "What to explore").
7. **Other languages.** Whether the same idea (the host exports an existing service) can be shown to an HTTP or process plugin through a binding (`EH-`, `EX-`).

## The design in brief

- **Depends on `P-C23`.** The exported object is only useful when a plugin can find and use another one, so the first test of this change is the consumer plugin of `P-C23` finding an exported object of the host instead of a plugin JAR.
- **The shortest path wins.** The measure is the number of lines that a host writes to export an existing object. The exploration starts with the one-line forms (points 1 and 3) and adds more only where they fail.
- **Then the records**, as for `P-C23`: a proposed decision for each gap, an item for each approved decision.

## Not in this change

- How a plugin finds another plugin in general (`P-C23`).
- Remote export: a host exporting to plugins in another process or machine.

## Questions to settle when accepted

1. Is the export in the embedded shim only (`EmbeddedPluginRegistry`), or in the Tengri object so that it holds for any shim?
2. Is the interface of an exported object always a generated one (`JH-D15`), or may a host export a plain Java interface with no schema?
3. Is an export shared by default (one object, many users), as `StartPolicy.IF_NONE` is?
4. May the host export a class by annotation scan, or only by explicit call?
