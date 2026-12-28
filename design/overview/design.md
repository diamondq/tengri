# Overview

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **EO-D1** *(approved)* **Language-neutral public functionality.**
  All public functionality of tengri is language-neutral, not centred on any one language. Each public function works
  in every major programming language, as a host and as a plugin.

- **EO-D2** *(approved; settles P-C4 question 8)* **medialy adapts to tengri.**
  The model and the Java API of tengri are designed on their own terms, and are not shaped to match the APIs that
  medialy built. medialy is moved to tengri later, in a change of its own.

- **EO-D3** *(approved; settles P-C2 question 7)* **The shim decides the placement.**
  Where a plugin runs (embedded, a local process, another computer) is what its shim does, so the host code does not
  define it. The user chooses a placement by installing or configuring the shim. There is no separate placement
  policy.

- **EO-D9** *(approved; settles P-C2 question 9; modified by ES-D12, EO-D16)* **A provider selects instances of an interface.**
  A provider is for one plugin interface. Its `select` takes the criteria (`ES-D11`) and returns the language's list of
  the available instances of that interface, not a tengri type. The list is a snapshot of what is available when `select` is called.
  The provider does not report instances that come and go, and a host calls `select` again to see changes. A listener
  may be added later without changing `select`.

- **EO-D10** *(approved; settles P-C2 question 6; modified by EO-D14, EO-D15)* **The first shims and the shim interface.**
  The first shims are the Tengri JAR shim and the embedded shim (`P-C4`). The plugin shim interface has these
  operations:
  1. start a plugin;
  2. stop a plugin;
  3. report whether a plugin is ready;
  4. restart a plugin;
  5. delegate to another shim.

  Leasing of heavy resources (`P-C2` requirement 10) is not in the first version.

- **EO-D11** *(approved; settles P-C2 question 10)* **Versioning is not in the first version.**
  The first version of tengri does not version the API of an interface. A plugin may list a version as a capability,
  which the filter of `ES-D11` can compare. The model must not prevent adding versioning later.

- **EO-D12** *(approved; settles P-C2 question 11)* **Security belongs to the shim.**
  Tengri defines no authentication, encryption or trust model. Each shim for a plugin that is not embedded owns the
  security of its transport. Tengri only requires that a shim can report a failure to authenticate as an error. The
  question is reopened when the first shim for a plugin on another computer is made.

- **EO-D13** *(approved; settles P-C2 question 13)* **What this change leaves to later changes.**
  Tengri decides the requirements of `P-C2` that its questions raise. The others (leasing, readiness limits,
  restarting of a plugin that does not answer, concurrency, cancellation and progress, repeatable calls, plugins that
  use other plugins, fake plugins and conformance tests, and guides for plugin authors) are left to the shims and to
  later changes, which record their decisions when they are taken on.

- **EO-D14** *(approved; modifies EO-D10, ES-D12)* **A plugin is separate from its running instances.**
  The plugin shim interface (`EO-D10`) works on plugins and on their instances (`P-C5`):
  1. A `PluginRef` is a `pluginId` and an `interfaceId`, the interface that the plugin implements (`ES-D6`). A plugin
     implements one interface; a shim that finds an object with several presents separate plugins.
  2. A `PluginInstance` is an `instanceId` and its `PluginRef`; the `instanceId` alone identifies it.
  3. `start(plugin, config)` returns a new instance, and starting a plugin twice gives two instances. The config is
     required, because no shim is assumed to keep long-term storage.
  4. `stop(instance)`, `restart(instance)` and `reconfigure(instance, config)` take an instance. `stop` of an instance
     that is gone raises no error. `restart` keeps the instance id and the config. A failed `reconfigure` keeps the
     old config.
  5. `running()` returns the instances that run now, including any that the shim started itself.
  6. A shim does its own shim-level start on its first instance and its shim-level stop on its last.
  7. `start` and `restart` return when the plugin is usable, or fail. The operation that reports whether a plugin is
     ready is dropped, and waiting and asynchronous start are left to a later change.
  8. The operation that delegates to another shim (`handOver`, `ES-D12`) is dropped: a shim asks the
     `TengriProvider` for the other shim and calls it in the normal way.

- **EO-D15** *(approved; modifies EO-D10; modified by JH-D18)* **Discovery and configuration of the shim and of a plugin.**
  The plugin shim interface (`EO-D10`) also has these operations (`P-C5`):
  1. `describeShim()` returns the config entries that the shim needs, and `configShim(config)` sets them. Every other
     operation raises `ShimNotConfigured` until `configShim` has been called. A later `configShim` replaces the shim
     config for later starts, and the shim decides what happens to running instances.
  2. `discover(seed?)` returns a `seed`, the `plugins` found, the `removed` plugins and `full`. A call with the seed of
     an earlier result returns only the changes since then; an unknown or stale seed gives a full result, with `full`
     true. A shim that does not scan returns the same plugins every time.
  3. `describe(plugin)` returns the config entries that the plugin needs and its capability values (`ES-D13`).
  4. A config entry has a name, a description, a type (one of the types of `ES-D5`), whether it is required, whether it
     is secret and a default. The values are passed as text in the `settings` of a `PluginShimConfig` or a
     `PluginConfig`. A bad value raises `ConfigInvalid`, which names the entry.
  5. An instance that is not found raises `PluginInstanceNotFound`. The shim interface has no capabilities.

- **EO-D16** *(approved; modifies EO-D9, ES-D10, ES-D12, JH-D15)* **The TengriProvider is a host API, not a schema interface.**
  The `TengriProvider` is how a host finds the instances of one plugin interface (`EO-D9`). It is not a contract that
  crosses a plugin boundary, so it is not written in the interface schema and `tengri-interfaces` does not hold it:
  1. Each language implements it in its own way. What every implementation has: it is for one plugin interface, and its
     one method, `find(criteria)`, takes the capability filter (`ES-D11`) and returns the language's list of the
     available instances, as a snapshot (`EO-D9`).
  2. The Java `TengriProvider<T>` (`JH-D14`) is the reference. An implementation in another language follows it and
     fits it to the language, without a schema file.
  3. The proof of the schema (`ES-D10`) is the plugin shim interface alone. The name `find` of `ES-D12` stays, in the
     host API of every language.

## Questions
