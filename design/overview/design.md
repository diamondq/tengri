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

- **EO-D9** *(approved; settles P-C2 question 9; modified by ES-D12, EO-D16, EO-D18)* **A provider selects instances of an interface.**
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

- **EO-D14** *(approved; modifies EO-D10, ES-D12; modified by EO-D17, EO-D20, EO-D25, JH-D42)* **A plugin is separate from its running instances.**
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

- **EO-D15** *(approved; modifies EO-D10; modified by JH-D18, EO-D19)* **Discovery and configuration of the shim and of a plugin.**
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

- **EO-D16** *(approved; modifies EO-D9, ES-D10, ES-D12, JH-D15; modified by EO-D18)* **The TengriProvider is a host API, not a schema interface.**
  The `TengriProvider` is how a host finds the instances of one plugin interface (`EO-D9`). It is not a contract that
  crosses a plugin boundary, so it is not written in the interface schema and `tengri-interfaces` does not hold it:
  1. Each language implements it in its own way. What every implementation has: it is for one plugin interface, and its
     one method, `find(criteria)`, takes the capability filter (`ES-D11`) and returns the language's list of the
     available instances, as a snapshot (`EO-D9`).
  2. The Java `TengriProvider<T>` (`JH-D14`) is the reference. An implementation in another language follows it and
     fits it to the language, without a schema file.
  3. The proof of the schema (`ES-D10`) is the plugin shim interface alone. The name `find` of `ES-D12` stays, in the
     host API of every language.

- **EO-D17** *(approved; modifies EO-D14, ES-D13; modified by EO-D23)* **An instance has its own capability values.**
  The capability values of an instance can vary from instance to instance, as the properties of an OSGi component can
  be adjusted when it starts (`P-C6`):
  1. A `PluginInstance` has `capabilities`, a `{text: CapabilityValue}` (`ES-D13`): the values of that instance. The
     shim sets them when it starts the instance, from the values of the plugin descriptor (`ES-D6`), which it may
     adjust, for example from the config given to `start`.
  2. `start` and `running` give them, and the capability filter (`ES-D11`) is applied to them when running instances
     are selected. The values of a plugin, from `describe`, stay those of its descriptor.
  3. An instance keeps its values across `restart`. After `reconfigure`, `running` gives the current values. An
     operation names an instance by its `instanceId` alone (`EO-D14` point 2), so it ignores the values in a
     `PluginInstance` that a caller passes.

- **EO-D18** *(approved; modifies EO-D9, EO-D16; modified by EO-D21, EO-D24)* **A provider finds running instances, and gets or starts one.**
  This is the generic definition of the `TengriProvider` of every language (`P-C6`). A provider is for one plugin
  interface and has:
  1. `find(criteria)`: the running instances whose capability values (`EO-D17`) match the criteria (`ES-D11`), and no
     start. Each result is a pair of the `PluginInstance` and the plugin object of the language (a tuple). This
     replaces the "not a tengri type" of `EO-D9`.
  2. `get(criteria, startPolicy, config)`: one such pair, or none. The `startPolicy` (`StartPolicy`) is `NEVER`: the
     first running match, or none; `ALWAYS`: a new instance of the first plugin whose values (`describe`) match, even
     if instances run; `IF_NONE`: the first running match, or else as `ALWAYS`. A running instance is returned with
     the config it has. A form without `config` uses an empty config.
  3. Before a start the host checks the config (`JH-D18`). A start that fails raises the unchecked error of the
     language; none means that nothing matched.
  4. `stop(instance)` stops an instance.

- **EO-D19** *(approved; modifies EO-D15, JH-D18)* **The host fills config from the Configuration stores.**
  The host queries the available `Configuration` instances (`ES-D14`) for the entries that a caller left without a
  value (`P-C8`):
  1. It does so on `configShim`, `start` and `reconfigure`, before the check of `JH-D18`. The order of a value is the
     one the caller gave, then a store, then the default of the entry. A required entry still without a value is
     `ConfigInvalid`, as before.
  2. It merges the answers of all the instances: the highest `priority` first, and for equal priority the order in which
     they were found, and the first value for an entry wins. Values are not combined.
  3. It does not cache the answers, and it does not log a secret value.
  4. The config of a `Configuration` plugin itself is given by the host, and is never looked up in a store.
  5. With no `Configuration` instance, the host behaves as it did before this decision. A host option turns the lookup
     off even when an instance exists.

- **EO-D20** *(approved; modifies EO-D14)* **A restart may raise ConfigInvalid.**
  This completes `EO-D14` point 4 and `EO-D15` point 4. `restart(instance)` of the plugin shim interface may raise
  `ConfigInvalid`, which names the entry: the stored config of the instance, which `restart` keeps, may no longer be
  valid when the shim starts the instance again, for example a trust store file that changed. A failed `restart` that
  is not a bad config stays `PluginFailed`.

- **EO-D21** *(approved; modifies EO-D18)* **A blank criteria matches every instance.**
  This modifies points 1 and 2 of `EO-D18`, in the `TengriProvider` of every language:
  1. A null or blank criteria matches every plugin and every running instance of the interface, in the order of the
     shims. No filter is parsed (`ES-D11`).
  2. `find(criteria)` with such a criteria returns every running instance, as a snapshot with no start.
  3. `get(criteria, startPolicy, config)` with such a criteria applies its start policy as `EO-D18` says, to the
     first running instance (`NEVER`, `IF_NONE`) or the first plugin (`ALWAYS`, or `IF_NONE` with none running).

- **EO-D22** *(approved)* **The release process.**
  1. One lockstep version: every module and the schema have the same version. The first release is `1.0.0`. Between
     releases `main` carries the next `-SNAPSHOT`.
  2. A release is made by GitHub Actions, not on a developer machine. It builds and tests, runs
     `dq-design build --strict`, signs, deploys to the DiamondQ Nexus release repository, tags `vX.Y.Z`, and moves
     `main` to the next `-SNAPSHOT`. A merge to `main` deploys the snapshot to the Nexus snapshot repository.
  3. A released version is never overwritten. A failed release is replaced by the next number.
  4. The schema is consumed outside Java as the `zip` artifact of `tengri-interfaces` (the YAML in
     `src/main/resources/schemas`), on Nexus under the same version as every other module. A copy is attached to the
     GitHub release.

- **EO-D23** *(approved; modifies EO-D17; modified by EO-D30)* **A shim asks an instance for its capabilities.**
  When the interface of a plugin has `instanceCapabilities` (`ES-D18`), the shim asks each instance for its values
  (`P-C13` request 4):
  1. The shim calls `capabilities(described)` after `start` (before `start` returns), after `restart` and after
     `reconfigure`, each time with the described values: those of the descriptor (`ES-D6`), as the shim adjusts them
     (`EO-D17` point 1).
  2. An answer replaces the whole set of the capabilities that the interface declares, with no merge. With no answer,
     the described values stand.
  3. The host adds the `pluginId` capability to every instance after that (`JH-D24`), so it is never in an answer.
  4. The shim stores the result in `PluginInstance.capabilities`, and the filter (`ES-D11`) is applied to it. The
     filter sees an answer only from the last start, restart or reconfigure. There is no operation to refresh it.
  5. A host that calls `capabilities` itself gets a live answer, and passes the described values itself.

- **EO-D24** *(approved; modifies EO-D18; modified by EO-D29)* **The provider checks the criteria again after it starts an instance.**
  `ALWAYS` and `IF_NONE` start the first plugin whose descriptor values match (`EO-D18` point 2), and the own answer of
  the instance (`EO-D23`) can differ (`P-C13` request 4):
  1. After a start, the provider applies the criteria to the values of the new instance. If they do not match, it stops
     that instance and goes on to the next candidate.
  2. It takes the candidates once at the start of the call and tries each at most once, so a call starts at most as many
     instances as there are candidates, and then returns none.
  3. The descriptor values are a first filter that says what a plugin may offer, and the answer of the instance is the
     truth. A mismatch is not remembered, because an answer can change with the config.

- **EO-D25** *(approved; modifies EO-D14; modified by EO-D27, EO-D28)* **A plugin that a method returns is a child instance.**
  A method whose result is a plugin (`ES-D20`) makes an instance of its own (`P-C13` request 6):
  1. The instance is ordinary: it has its own `instanceId`, and `stop` works on it. Its `PluginRef` has the plugin id
     `<parentPluginId>/<method>`, with the schema name of the method, and the interface of its parent.
  2. `PluginInstance` has an optional `parentInstanceId`, the instance that made it.
  3. Its capability values start as the current values of its parent, except `pluginId`. With `instanceCapabilities`
     (`ES-D18`), the shim calls `capabilities(described)` on it with those values, and the answer replaces them.
  4. The caller owns it. The caller stops it, or it ends with its parent: the stop of a parent stops its children
     first, and closing the host stops everything. A call on a stopped instance raises the error of the language for an
     instance that is gone.
  5. It is private: `running()` lists it with `parentInstanceId` set, but `find` and `get` skip it.
  6. `restart` and `reconfigure` of it raise `NotRestartable`, a declared error of the plugin shim interface, because
     the shim cannot rebuild it from a config.
  7. A binding that does not map the method makes it unavailable, which is the invalid-call error.

- **EO-D26** *(approved)* **A returned plugin that is already an instance is returned as it is.**
  When the plugin that a method returns is an instance that the host already knows (it returned itself, or an instance
  it got from the provider), no child is made (`P-C13` request 6):
  1. The result is that instance. It has no `parentInstanceId`, it stays public, whoever started it still owns it, and
     the stop of the producer does not stop it.
  2. This applies to a shim that runs in the host process. A remote plugin returns a handle (`EH-D8`, `EX-D11`), and
     the shim makes a child for each call.

- **EO-D27** *(approved; modifies EO-D25)* **NotRestartable is a checked error.**
  The declared error `NotRestartable` of the plugin shim interface (`EO-D25` point 6) is checked, as `ES-D4` lets each
  declared error say. Whether a declared error is checked stays the choice of its schema, with no general rule.

- **EO-D28** *(approved; modifies EO-D25; settles JH-Q1)* **A restart or a reconfigure stops the children of the instance.**
  When `restart` or `reconfigure` of an instance succeeds, the shim stops the children of that instance first, the
  deepest first, as the stop of an instance does (`EO-D25` point 4), before the new object serves a call. A call on a
  stopped child raises the error of the language for an instance that is gone, and the caller makes a new child by
  calling the method again. A `restart` or `reconfigure` that fails leaves the old object, its config and its children
  as they were (`EO-D14` point 4). A child is not restarted or reconfigured itself (`EO-D25` point 6).

- **EO-D29** *(approved; modifies EO-D24; settles JH-Q4)* **The provider describes one candidate at a time.**
  This completes `EO-D24` point 2 (`P-C16`):
  1. At the start of a call the provider takes the plugins of the interface from each shim once, in the order of the
     shims. It does not describe them then.
  2. It goes through them in that order, describes one, and skips it when its descriptor values do not match. A
     plugin that matches is started and checked as `EO-D24` point 1 says. The call ends at the first instance that
     matches, and the plugins after it are not described.
  3. Each plugin is tried at most once, as `EO-D24` point 2 says. A plugin that cannot be described fails the call with
     the unchecked error of the language, as before.

- **EO-D30** *(approved; modifies EO-D23; modified by JH-D42; settles JP-Q1)* **A capabilities call that fails fails the call.**
  This completes `EO-D23` (`P-C16`). When the `capabilities` call of an instance fails (the plugin raises an error, or
  its answer does not fit the typed record of the interface):
  1. `start` fails with `PluginFailed`, and the shim releases the instance it made.
  2. `restart` and `reconfigure` fail with `PluginFailed`, and the instance keeps its old config, its old transport or
     object and its old capability values, as `EO-D14` point 4 says of a failed `reconfigure`.
  3. The described values do not stand in place of a failed answer. They stand only when there is no answer (`EO-D23`
     point 2).

- **EO-D31** *(approved)* **The release of a child goes to the transport that issued its handle.**
  When a successful `restart` or `reconfigure` stops the children of an instance (`EO-D28`), the `release` request of
  each child goes to the transport that issued its handle, which is the old transport of the parent, also when
  `reconfigure` changes its address. The old transport closes after the children are stopped. A failed `restart` or
  `reconfigure` stops no child (`EO-D28`, `EO-D30` point 2). (`P-C16`, the answer to the question on `JP-I11`.)

- **EO-D32** *(approved)* **The core vocabulary: component, contract and instance.**
  This renames words in the design, the schema and the code, and changes no rule (`P-C27`):
  1. A **component** (once a plugin) implements one **contract** (once a plugin interface), and is described by a
     `ComponentRef` and a `ComponentDescription` (`componentId`, `contractId`). A **shim** (`Shim`) manages the life
     cycle of components. An **instance** is the object that a caller invokes, an `InstanceRef` is the complete
     reference to one started component, and an `InstanceEntry` pairs the two. A **binding** is the wire protocol of
     a remote component.
  2. `ComponentFinder<T>` (`finder`, `find`, `acquire`) replaces the provider, `ConfigSource` replaces the
     `Configuration` contract, `filter` replaces the criteria, and a capability value is **described** (by the
     descriptor, as the shim adjusted it) or **reported** (by the instance).
  3. `Tengri*` names only the host entry point and its machinery.
  4. The full list of old and new names is in `P-C27`, which the script of the rename reads. The product is a
     component ecosystem.
  5. The rename is one mechanical replace over the design, the schema and the code, with no alias. Approved decisions
     keep their ids and are not superseded: the user commits that replace with the approval bypass, and an old
     decision reads in the new words with the same rule. A bare "instance" in old prose keeps its meaning of a
     started component.

## Questions
