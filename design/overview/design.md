# Overview

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **EO-D1** *(approved)* **Language-neutral public functionality.**
  All public functionality of tengri is language-neutral, not centred on any one language. Each public function works
  in every major programming language, as a host and as a component.

- **EO-D2** *(approved; settles P-C4 question 8)* **medialy adapts to tengri.**
  The model and the Java API of tengri are designed on their own terms, and are not shaped to match the APIs that
  medialy built. medialy is moved to tengri later, in a change of its own.

- **EO-D3** *(approved; settles P-C2 question 7)* **The shim decides the placement.**
  Where a component runs (embedded, a local process, another computer) is what its shim does, so the host code does not
  define it. The user chooses a placement by installing or configuring the shim. There is no separate placement
  policy.

- **EO-D9** *(approved; settles P-C2 question 9; modified by ES-D12, EO-D16, EO-D18)* **A finder selects instances of a contract.**
  A finder is for one contract. Its `select` takes the filter (`ES-D11`) and returns the language's list of
  the available instances of that contract, not a tengri type. The list is a snapshot of what is available when `select` is called.
  The finder does not report instances that come and go, and a host calls `select` again to see changes. A listener
  may be added later without changing `select`.

- **EO-D10** *(approved; settles P-C2 question 6; modified by EO-D14, EO-D15, ES-D37)* **The first shims and the shim contract.**
  The first shims are the Tengri JAR shim and the embedded shim (`P-C4`). The shim contract has these
  operations:
  1. start a component;
  2. stop a component;
  3. report whether a component is ready;
  4. restart a component;
  5. delegate to another shim.

  Leasing of heavy resources (`P-C2` requirement 10) is not in the first version.

- **EO-D11** *(approved; settles P-C2 question 10)* **Versioning is not in the first version.**
  The first version of tengri does not version the API of a contract. A component may list a version as a capability,
  which the filter of `ES-D11` can compare. The model must not prevent adding versioning later.

- **EO-D12** *(approved; settles P-C2 question 11)* **Security belongs to the shim.**
  Tengri defines no authentication, encryption or trust model. Each shim for a component that is not embedded owns the
  security of its transport. Tengri only requires that a shim can report a failure to authenticate as an error. The
  question is reopened when the first shim for a component on another computer is made.

- **EO-D13** *(approved; settles P-C2 question 13)* **What this change leaves to later changes.**
  Tengri decides the requirements of `P-C2` that its questions raise. The others (leasing, readiness limits,
  restarting of a component that does not answer, concurrency, cancellation and progress, repeatable calls, components that
  use other components, fake components and conformance tests, and guides for component authors) are left to the shims and to
  later changes, which record their decisions when they are taken on.

- **EO-D14** *(approved; modifies EO-D10, ES-D12; modified by EO-D17, EO-D20, EO-D35 and JH-D42; revised 2026-12-30)* **A component is separate from its running instances.**
  The shim contract (`EO-D10`) works on components and on their instances (`P-C5`):
  1. A `ComponentRef` is a `componentId` and a `contractId`, the contract that the component implements (`ES-D6`). A component
     implements one contract; a shim that finds an object with several presents separate components.
  2. An `InstanceRef` is an `instanceId` and its `ComponentRef`; the `instanceId` alone identifies it.
  3. `start(component, config)` returns a new instance, and starting a component twice gives two instances. The config is
     required, because no shim is assumed to keep long-term storage.
  4. `stop(instance)`, `restart(instance)` and `reconfigure(instance, config)` take an instance. `stop` of an instance
     that is gone raises no error. `restart` keeps the instance id and the config. A failed `reconfigure` keeps the
     old config.
  5. `running()` returns the instances that run now, including any that the shim started itself.
  6. A shim does its own shim-level start on its first instance and its shim-level stop on its last.
  7. `start` and `restart` return when the component is usable, or fail. The operation that reports whether a component is
     ready is dropped, and waiting and asynchronous start are left to a later change.
  8. The operation that delegates to another shim (`handOver`, `ES-D12`) is dropped: a shim asks the
     `ComponentFinder` for the other shim and calls it in the normal way.

- **EO-D15** *(approved; modifies EO-D10; modified by JH-D18, EO-D19, ES-D36)* **Discovery and configuration of the shim and of a component.**
  The shim contract (`EO-D10`) also has these operations (`P-C5`):
  1. `describeShim()` returns the config entries that the shim needs, and `configShim(config)` sets them. Every other
     operation raises `ShimNotConfigured` until `configShim` has been called. A later `configShim` replaces the shim
     config for later starts, and the shim decides what happens to running instances.
  2. `discover(seed?)` returns a `seed`, the `components` found, the `removed` components and `full`. A call with the seed of
     an earlier result returns only the changes since then; an unknown or stale seed gives a full result, with `full`
     true. A shim that does not scan returns the same components every time.
  3. `describe(component)` returns the config entries that the component needs and its capability values (`ES-D13`).
  4. A config entry has a name, a description, a type (one of the types of `ES-D5`), whether it is required, whether it
     is secret and a default. The values are passed as text in the `settings` of a `ShimConfig` or a
     `ComponentConfig`. A bad value raises `ConfigInvalid`, which names the entry.
  5. An instance that is not found raises `InstanceNotFound`. The shim contract has no capabilities.

- **EO-D16** *(approved; modifies EO-D9, ES-D10, ES-D12, JH-D15; modified by EO-D18)* **The ComponentFinder is a host API, not a schema contract.**
  The `ComponentFinder` is how a host finds the instances of one contract (`EO-D9`). It is not a contract that
  crosses a component boundary, so it is not written in the contract schema and `tengri-schemas` does not hold it:
  1. Each language implements it in its own way. What every implementation has: it is for one contract, and its
     one method, `find(filter)`, takes the capability filter (`ES-D11`) and returns the language's list of the
     available instances, as a snapshot (`EO-D9`).
  2. The Java `ComponentFinder<T>` (`JH-D14`) is the reference. An implementation in another language follows it and
     fits it to the language, without a schema file.
  3. The proof of the schema (`ES-D10`) is the shim contract alone. The name `find` of `ES-D12` stays, in the
     host API of every language.

- **EO-D17** *(approved; modifies EO-D14, ES-D13; modified by EO-D23)* **An instance has its own capability values.**
  The capability values of an instance can vary from instance to instance, as the properties of an OSGi component can
  be adjusted when it starts (`P-C6`):
  1. An `InstanceRef` has `capabilities`, a `{text: CapabilityValue}` (`ES-D13`): the values of that instance. The
     shim sets them when it starts the instance, from the values of the component descriptor (`ES-D6`), which it may
     adjust, for example from the config given to `start`.
  2. `start` and `running` give them, and the capability filter (`ES-D11`) is applied to them when running instances
     are selected. The values of a component, from `describe`, stay those of its descriptor.
  3. An instance keeps its values across `restart`. After `reconfigure`, `running` gives the current values. An
     operation names an instance by its `instanceId` alone (`EO-D14` point 2), so it ignores the values in a
     `InstanceRef` that a caller passes.

- **EO-D18** *(approved; modifies EO-D9, EO-D16; modified by EO-D21, EO-D24, EO-D39, EO-D40)* **A finder finds running instances, and gets or starts one.**
  This is the generic definition of the `ComponentFinder` of every language (`P-C6`). A finder is for one contract and has:
  1. `find(filter)`: the running instances whose capability values (`EO-D17`) match the filter (`ES-D11`), and no
     start. Each result is a pair of the `InstanceRef` and the instance of the language (a tuple). This
     replaces the "not a tengri type" of `EO-D9`.
  2. `acquire(filter, startPolicy, config)`: one such pair, or none. The `startPolicy` (`StartPolicy`) is `NEVER`: the
     first running match, or none; `ALWAYS`: a new instance of the first component whose values (`describe`) match, even
     if instances run; `IF_NONE`: the first running match, or else as `ALWAYS`. A running instance is returned with
     the config it has. A form without `config` uses an empty config.
  3. Before a start the host checks the config (`JH-D18`). A start that fails raises the unchecked error of the
     language; none means that nothing matched.
  4. `stop(instance)` stops an instance.

- **EO-D19** *(approved; modifies EO-D15, JH-D18; modified by EO-D42)* **The host fills config from the Configuration stores.**
  The host queries the available `ConfigSource` instances (`ES-D14`) for the entries that a caller left without a
  value (`P-C8`):
  1. It does so on `configShim`, `start` and `reconfigure`, before the check of `JH-D18`. The order of a value is the
     one the caller gave, then a store, then the default of the entry. A required entry still without a value is
     `ConfigInvalid`, as before.
  2. It merges the answers of all the instances: the highest `priority` first, and for equal priority the order in which
     they were found, and the first value for an entry wins. Values are not combined.
  3. It does not cache the answers, and it does not log a secret value.
  4. The config of a `ConfigSource` component itself is given by the host, and is never looked up in a store.
  5. With no `ConfigSource` instance, the host behaves as it did before this decision. A host option turns the lookup
     off even when an instance exists.

- **EO-D20** *(approved; modifies EO-D14)* **A restart may raise ConfigInvalid.**
  This completes `EO-D14` point 4 and `EO-D15` point 4. `restart(instance)` of the shim contract may raise
  `ConfigInvalid`, which names the entry: the stored config of the instance, which `restart` keeps, may no longer be
  valid when the shim starts the instance again, for example a trust store file that changed. A failed `restart` that
  is not a bad config stays `ComponentFailed`.

- **EO-D21** *(approved; modifies EO-D18; modified by EO-D39)* **A blank filter matches every instance.**
  This modifies points 1 and 2 of `EO-D18`, in the `ComponentFinder` of every language:
  1. A null or blank filter matches every component and every running instance of the contract, in the order of the
     shims. No filter is parsed (`ES-D11`).
  2. `find(filter)` with such a filter returns every running instance, as a snapshot with no start.
  3. `acquire(filter, startPolicy, config)` with such a filter applies its start policy as `EO-D18` says, to the
     first running instance (`NEVER`, `IF_NONE`) or the first component (`ALWAYS`, or `IF_NONE` with none running).

- **EO-D22** *(approved)* **The release process.**
  1. One lockstep version: every module and the schema have the same version. The first release is `1.0.0`. Between
     releases `main` carries the next `-SNAPSHOT`.
  2. A release is made by GitHub Actions, not on a developer machine. It builds and tests, runs
     `dq-design build --strict`, signs, deploys to the DiamondQ Nexus release repository, tags `vX.Y.Z`, and moves
     `main` to the next `-SNAPSHOT`. A merge to `main` deploys the snapshot to the Nexus snapshot repository.
  3. A released version is never overwritten. A failed release is replaced by the next number.
  4. The schema is consumed outside Java as the `zip` artifact of `tengri-schemas` (the YAML in
     `src/main/resources/schemas`), on Nexus under the same version as every other module. A copy is attached to the
     GitHub release.

- **EO-D23** *(approved; modifies EO-D17; modified by EO-D30, EO-D33; revised 2026-12-29)* **A shim asks an instance for its capabilities.**
  When the contract of a component has `instanceCapabilities` (`ES-D28`), the shim asks each instance for its values
  (`P-C13` request 4):
  1. The shim calls `capabilities(described)` after `start` (before `start` returns), after `restart` and after
     `reconfigure`, each time with the described values: those of the descriptor (`ES-D6`), as the shim adjusts them
     (`EO-D17` point 1).
  2. An answer replaces the whole set of the capabilities that the contract declares, with no merge. With no answer,
     the described values stand.
  3. The host adds the `componentId` capability to every instance after that (`JH-D24`), so it is never in an answer.
  4. The shim stores the result in `InstanceRef.capabilities`, and the filter (`ES-D11`) is applied to it. The
     filter sees an answer only from the last start, restart or reconfigure. There is no operation to refresh it.
  5. A host that calls `capabilities` itself gets a live answer, and passes the described values itself.

- **EO-D24** *(approved; modifies EO-D18; modified by EO-D29)* **The finder checks the filter again after it starts an instance.**
  `ALWAYS` and `IF_NONE` start the first component whose descriptor values match (`EO-D18` point 2), and the own answer of
  the instance (`EO-D23`) can differ (`P-C13` request 4):
  1. After a start, the finder applies the filter to the values of the new instance. If they do not match, it stops
     that instance and goes on to the next candidate.
  2. It takes the candidates once at the start of the call and tries each at most once, so a call starts at most as many
     instances as there are candidates, and then returns none.
  3. The descriptor values are a first filter that says what a component may offer, and the answer of the instance is the
     truth. A mismatch is not remembered, because an answer can change with the config.

- **EO-D25** *(superseded; by EO-D35)* **A component that a method returns is a child instance.** Archived: see archive.md.

- **EO-D26** *(approved; modified by EO-D36)* **A returned instance that is already an instance is returned as it is.**
  When the component that a method returns is an instance that the host already knows (it returned itself, or an instance
  it got from the finder), no child is made (`P-C13` request 6):
  1. The result is that instance. It has no `parentInstanceId`, it stays public, whoever started it still owns it, and
     the stop of the producer does not stop it.
  2. This applies to a shim that runs in the host process. A remote component returns a handle (`EH-D8`, `EX-D11`), and
     the shim makes a child for each call.

- **EO-D27** *(approved; modifies EO-D35; revised 2026-12-30)* **NotRestartable is a checked error.**
  The declared error `NotRestartable` of the shim contract is checked, as `ES-D4` lets each
  declared error say. Whether a declared error is checked stays the choice of its schema, with no general rule.

- **EO-D28** *(superseded; by EO-D35)* **A restart or a reconfigure stops the children of the instance.** Archived: see archive.md.

- **EO-D29** *(approved; modifies EO-D24; modified by EO-D39; settles JH-Q4)* **The finder describes one candidate at a time.**
  This completes `EO-D24` point 2 (`P-C16`):
  1. At the start of a call the finder takes the components of the contract from each shim once, in the order of the
     shims. It does not describe them then.
  2. It goes through them in that order, describes one, and skips it when its descriptor values do not match. A
     component that matches is started and checked as `EO-D24` point 1 says. The call ends at the first instance that
     matches, and the components after it are not described.
  3. Each component is tried at most once, as `EO-D24` point 2 says. A component that cannot be described fails the call with
     the unchecked error of the language, as before.

- **EO-D30** *(approved; modifies EO-D23; modified by JH-D42; settles JP-Q1)* **A capabilities call that fails fails the call.**
  This completes `EO-D23` (`P-C16`). When the `capabilities` call of an instance fails (the component raises an error, or
  its answer does not fit the typed record of the contract):
  1. `start` fails with `ComponentFailed`, and the shim releases the instance it made.
  2. `restart` and `reconfigure` fail with `ComponentFailed`, and the instance keeps its old config, its old transport or
     object and its old capability values, as `EO-D14` point 4 says of a failed `reconfigure`.
  3. The described values do not stand in place of a failed answer. They stand only when there is no answer (`EO-D23`
     point 2).

- **EO-D31** *(superseded; by EO-D35)* **The release of a child goes to the transport that issued its handle.** Archived: see archive.md.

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

- **EO-D33** *(approved; modifies EO-D23 and EO-D35; modified by EO-D36; revised 2026-12-30)* **An instance reports its capabilities through its language or its binding.**
  This changes how an instance says that it reports (`P-C28`). `EO-D23` and `EO-D35` otherwise stand:
  1. A shim asks an instance for its reported values when the instance has a way to answer: for a Java object, the
     interface `TengriCapabilityReporter` (`JH-D43`); for an HTTP or a process component, the `report` entry of its
     binding (`EH-D10`, `EX-D15`). With no way to answer, the described values stand.
  2. The shim asks at the times of `EO-D23` point 1, and for an instance that another component made, as `EO-D36` point 4 says, passing the described
     values. The answer is the typed record of `ES-D28` and replaces the whole set
     (`EO-D23` point 2). A failure fails the call (`EO-D30`).
  3. `EO-D23` point 5 is dropped: no host asks an instance for a live answer. A host reads `InstanceRef.capabilities`,
     which is as fresh as the last `start`, `restart` or `reconfigure`.
  4. The contract of a component has no method for the report. A language that adds a way to report follows point 2.

- **EO-D34** *(approved)* **Every reference to a component is a proxy.**
  This holds in every shim and every language (`P-C26`):
  1. What a caller holds for a component, a contract-typed parameter or result, and a component given in a config entry
     (`ES-D36`) is a proxy: an object of the language that implements the contract. The embedded shim makes the same
     proxy, with no network behind it.
  2. One instance has one proxy, made at its `start` and never replaced, so references to the instance compare equal.
     `restart` and `reconfigure` change what is behind it (`JH-D41`).
  3. When an argument or a result crosses a shim boundary, a reference to an instance that is not its proxy (such as
     `this`) is replaced by the proxy of its instance. The shim finds the instance of an object that it made.
  4. A call on the proxy of a stopped instance raises the error of the language for an instance that is gone.

- **EO-D35** *(approved; supersedes EO-D25, EO-D28, EO-D31; modifies EO-D14; modified by EO-D27, EO-D33, EO-D41)* **A component made by another component is independent.**
  Its creator owns it. This supersedes `EO-D25`, `EO-D28` and `EO-D31`, and drops the child instance (`P-C26`):
  1. A component is made only by a shim, at a `start`: the host starts it, or another component asks the finder for it
     (`acquire` with `StartPolicy.ALWAYS`). Code does not make one by hand, and a shim does not make an instance of a
     plain object that a method returns (`EO-D36`).
  2. A component that another component made is an ordinary instance: its own `instanceId` and `ComponentRef`, listed
     by `running()`, found by `find` and `acquire`, and restarted and reconfigured from its config. `InstanceRef` has no
     `parentInstanceId`, and its capability values start from its own described values.
  3. The creator owns it and stops it (`stop` of the finder, `EO-D18` point 4). Only that stop, or the close of the
     host, which stops every instance, ends it. The stop, `restart` and `reconfigure` of the creator do not. A shim that
     makes a component for its own instance stops it when that instance stops (`JP-D13` point 4).
  4. There is no reference counting. The proxy leaves room for a later `retain` and `release`, with the holders
     recorded by the host.

- **EO-D36** *(approved; modifies EO-D26, EO-D33; modified by EO-D37; revised 2026-12-30)* **A result is data or a component reference.**
  This holds in every shim, the embedded shim included, so that a component behaves the same everywhere (`P-C26`):
  1. The result of a method is a value of the types of the schema, or a component (`ES-D20`). A component result is the
     proxy of an instance that the host knows (`EO-D34`): one that the component made through the finder, or itself.
  2. Any other object is not a component, and the call raises `ComponentFailed`. The shim never makes an instance of it.
  3. `EO-D26` point 2 is replaced: the HTTP and process shims bind systems that are not Tengri aware and cannot ask
     the finder (a remote Tengri host that can is `P-C35`), so they make an instance for a handle (`EH-D8`, `EX-D11`).
     It is ordinary and independent (`EO-D35` point 2), is not
     stopped with the component that returned it, and is stopped by whoever received its proxy. The same handle twice
     gives two instances, and the stop sends `release`.
  4. `EO-D33` point 2 changes: an instance that another component made is asked with its own described values, and not
     with those of its creator.

- **EO-D38** *(approved)* **A fault is an exception, and a transient problem warns and retries.**
  This is the rule for every error that the host, a shim or a component finds (`P-C23`):
  1. A problem that shows a fault in the programming or in the configuration (a malformed manifest or binding file, a
     class that is not what the manifest says, a contract class from the wrong class loader, a missing or invalid config
     entry) is an exception. It is raised as early as it can be known (at build, `discover` or `start`, and not at the
     first call). It is never a skip, and a warning does not take its place.
  2. A problem that may be transient (a file that is being copied, an I/O or network failure, a busy resource) is
     logged as a warning, retried where it can be, and what failed is skipped until a retry succeeds.
  3. A problem that cannot be told apart from a fault is treated as a fault.

- **EO-D39** *(approved; modifies EO-D18, EO-D21, EO-D29; modified by EO-D50)* **A finder has a fixed order, and a failed start does not end the call.**
  This adds to `EO-D18` (`P-C23`):
  1. "The first match" follows the shims in their order (`EO-D21`). Within a shim, running instances follow the order in
     which they started, and components the order of their ids.
  2. When a matching candidate fails to start (it cannot be described, or `ComponentFailed`, a cycle included,
     `EO-D40`), `acquire` goes on to the next matching candidate.
  3. When no candidate starts, `acquire` raises one error: the first failure is its cause and the others are suppressed.
     When a later candidate starts, each failure that was passed over is reported to the host (`JH-D54`).
  4. A `ConfigInvalid` for the config of the caller is raised at once, because the next candidate would refuse the same
     config. A shim that is not configured, or fails to authenticate, fails the call.

- **EO-D40** *(approved; modifies EO-D18)* **IF_NONE is atomic, and a starting instance is reserved.**
  This adds to `EO-D18` point 2 (`P-C23`):
  1. The check of the running instances and the reservation of a start are atomic for a contract, so two callers of
     `IF_NONE` at the same moment get one instance. No lock is held while the code of a component runs (`JH-D52`).
  2. An instance that is starting is reserved before its code runs, with the caller that asked. A reserved instance is
     not listed by `find` and is not handed out before its start returns.
  3. `IF_NONE` that meets the reservation of another caller waits for it, up to a limit that the host sets (5 seconds
     by default), and then gets the instance or its failure. Past the limit it fails.
  4. A request for a component that the same call chain is starting (A starts B, B asks for A) is a cycle: a failure
     of that candidate that names the chain. `ALWAYS` too: a component cannot ask for another instance of itself in
     its own start.

- **EO-D41** *(approved; modifies EO-D35)* **A component stops only what it started, and may hand an instance over.**
  This adds to `EO-D35` point 3 (`P-C23`):
  1. A component asks the finder through a handle of its own (`JH-D51`). `stop` and `reconfigure` through it work only
     on an instance that this handle started, or one that was handed over (point 2). On any other instance they raise
     the invalid call error of the language. An instance that the host started is stopped by the host only.
  2. The creator may hand an instance over before it returns it from a method whose documentation says that ownership
     passes to the caller. From then on any holder of its proxy may stop and reconfigure it. Only an instance that the
     handle started may be handed over. One that is returned without a hand-over stays the creator's.
  3. `IF_NONE` means shared: the caller is never obliged to stop what it gets. A component that wants to control the
     life of what it made uses `ALWAYS`, and stops it in its own stop. When it does not, nothing is stopped and
     nothing is reported, because a leftover cannot be told from a hand-over.

- **EO-D42** *(approved; modifies EO-D19, ES-D36; modified by EO-D51)* **The host fills a declared dependency before it starts the component.**
  This adds to `ES-D36` and `EO-D19` (`P-C23`):
  1. A config entry of kind `instance` may have a `filter` and a `shared` flag (`ES-D37`). When the caller gives no
     value, the host fills it before the component starts: it acquires an instance of the contract that matches the
     filter (`IF_NONE` when `shared` is true, the default, and `ALWAYS` when it is false), and gives its proxy as the
     value. A value of the caller wins, as for any entry.
  2. A provider that is missing fails the start with `ConfigInvalid`, which names the entry. A provider that fails to
     start fails it with the failures of `EO-D39`. A dependency that makes a cycle is refused as `EO-D40` says.
  3. The host records the dependency as an edge from the component to its provider, for the order of the close
     (`JH-D53`). An entry with no `filter` and no value stays as `ES-D36` says.

- **EO-D37** *(approved; modifies EO-D36)* **An instance for a handle has the lifecycle of any instance.**
  This completes `EO-D36` point 3 (`P-C34`):
  1. The instance that the HTTP or the process shim makes for a handle follows the same rules as an instance that
     `start` made: `restart` and `reconfigure` do what they do for any instance of the component, the health check of
     the component included, and the capabilities are asked at the same times (`EO-D23` point 1).
  2. The only differences are the ones of `EO-D36` point 3: the instance comes from a handle, its stop sends `release`,
     and whoever received its proxy stops it.

- **EO-D43** *(proposed; modifies EO-D15)* **A config value reads as its kind, and a list is one item on each line.**
  This completes `EO-D15` point 4 (`P-C18`):
  1. The host checks every value of a `ComponentConfig` against the kind of its entry, for every shim: `flag` is
     `true` or `false`, `number` a whole number, `decimal` the text of `ES-D38` (read as a `BigDecimal`), `texts` a
     list as point 2 says. A value that does not read, or a required entry with no value, is `ConfigInvalid` that
     names the entry (`JH-D18`).
  2. A `texts` value is one item on each line. A newline in an item is `\n`, a carriage return `\r` and a backslash
     `\\`; a backslash before any other character is an error, so that a later escape changes no value that
     exists. An item ends with a newline when it is written, so the empty list is the empty text and a list of one
     empty item is a single newline. A reader accepts `\r\n` and `\r` as a line end and a last item with no
     newline, and a final newline is not an extra empty item.
  3. A path in a `texts` entry may use a forward slash on every system. A backslash in a path is written doubled.

- **EO-D44** *(proposed; modifies EO-D14)* **A restart does not wait for the running calls.**
  This completes `EO-D14` point 4 (`P-C18`):
  1. `restart` closes the old object at once, makes the new one with the config of the instance and installs it.
     It has no wait, no flag and no polite form, so an instance that hangs in a call can be restarted.
  2. A call that had begun stays on the old object, and `restart` does not interrupt it. The component has to allow
     `close()` while a call runs.
  3. A failed `restart` raises `ComponentFailed` (`ConfigInvalid` for a bad config). What it leaves behind is as
     `JH-D69` says: when it fails after the old object is closed, the instance is removed as `stop` removes it, and
     there is no instance with no object to restart again. A `restart` that fails before the old object is closed
     keeps the old object and the instance.
  4. An entry of kind `instance` that the caller leaves empty is filled as `reconfigure` fills it (`EO-D51` point 3).

- **EO-D45** *(proposed; supersedes EO-D27)* **NotRestartable is removed.**
  Only a child instance raised `NotRestartable`, and the child is gone (`EO-D35`, `P-C18`). The error is dropped
  from the shim contract and from its operations `restart` and `reconfigure`, and no shim or host raises it.

- **EO-D46** *(proposed; modifies EO-D29, EO-D39)* **A finder lists the components that it could start.**
  This adds the list of `P-C18`:
  1. The finder of a contract lists its components, running or not, with the `describe` of each. It starts nothing and
     does not say whether an instance runs.
  2. A null or blank filter lists every component. Any other filter is the capability filter (`ES-D11`) applied to the
     described values of each component, as `acquire` applies it.
  3. The order is the shims in order, then the components of a shim (`EO-D39` point 1).
  4. A component that cannot be described is treated as `acquire` treats a candidate that it passes over
     (`EO-D39` points 3 and 4): it is left out and reported to the host (`JH-D54`). This covers a failing candidate
     (`EO-D47` point 1, `EO-D52`, `ES-D39`), whose `describe` raises `ComponentFailed`. A `discover` that raises
     `DiscoverFailed` fails the call of `components`, as it fails `acquire` (`EO-D50` point 2).
  5. `describe` runs once for each component at each call, with no cache. A component of a bridge shim is listed as any
     other (`P-C35`).

- **EO-D47** *(approved; modified by EO-D48, EO-D50)* **A folder shim raises a fault and keeps a broken file as a candidate.**
  This is `JT-D10` for every shim that reads component files from folders, under `EO-D38` (`P-C36`):
  1. A file that gives its component id and its contract id but is broken (a malformed or missing part, a key that it
     may not have, a bad placeholder, a pattern that is not portable, a duplicate id that loses with another contract
     id) is still listed by `discover`. `describe` and `start` of it raise `ComponentFailed`, whose reason names the
     file, the component and what is wrong.
  2. A file that gives no component id or no contract id leaves no component to attach to, and so does a YAML file with
     no descriptor at all, because it cannot be told from a mistake (`EO-D38` point 3): `discover` raises
     `DiscoverFailed` (`ES-D37`), which names the file.
  3. A file or a folder that cannot be read now (it may be being copied) is reported to the host (`JH-D54`) and read
     again at the next scan. Nothing raises.
  4. A second file with the same component id and the same contract id as the first is left to `P-C39` point 1.

- **EO-D48** *(approved; modifies EO-D47)* **A contract id that is not a full id makes discover raise.**
  This states what `EO-D47` point 2 leaves to analogy (`P-C36`): a file or manifest whose contract id is not a full
  id (the namespace and the name, `ES-D30`) gives no contract id to attach a failing candidate to, so it is treated as
  one that gives none, and `discover` raises `DiscoverFailed`, which names the file. The HTTP, process and Tengri JAR
  shims do this already (`JT-D10` point 2).

- **EO-D50** *(approved; modifies EO-D39, EO-D47; modified by EO-D52; revised 2026-12-31)* **A duplicate loses as a failing candidate, and a failed discover fails the call.**
  This settles points 1 and 5 of `P-C39` under `EO-D38`:
  1. A second file or manifest with the same component id and the same contract id as an earlier one (the order of
     `EO-D39` point 1) loses. It stays listed as a failing candidate: `describe` and `start` of it raise
     `ComponentFailed`, whose reason names both sources. It is not dropped with a logged warning. This ends `EO-D47`
     point 4.
  2. A `discover` that raises `DiscoverFailed` (`ES-D37`) is a fault of the sources of that shim. The `acquire` call
     that lists the candidates fails with an error that names the shim and has the `DiscoverFailed` as its cause. `find`
     lists only the running instances and does not call `discover`. The host does not skip the shim, and does not go
     on to the next one. This adds to `EO-D39` point 4.

- **EO-D51** *(approved; modifies EO-D42)* **A failed start releases what it took, and reconfigure fills dependencies.**
  This settles points 2, 3 and 4 of `P-C39`:
  1. An instance that started but is refused by the check of its contract class (`JH-D55`) is stopped before the error
     is raised. It is not left in `running()`.
  2. When a component fails to start, the providers that the host started to fill its declared dependencies for this
     start are stopped, as the creator stops what it made (`EO-D35`). A provider that already ran stays.
  3. `reconfigure` fills a declared dependency that the new config leaves out in the same way as `start` does
     (`EO-D42` point 1); a value of the caller wins. A missing provider raises `ConfigInvalid`, a provider that fails
     to start raises the failures of `EO-D39`, and the instance keeps its old object and config (`EO-D14` point 4).

- **EO-D52** *(approved; modifies EO-D50)* **A ref that two files or manifests define is listed once and fails.**
  This replaces point 1 of `EO-D50`, which cannot be met: a `ComponentRef` is the component id and the contract id
  only, so two definitions of one ref cannot be listed apart, and `describe`, `start` and the seed address a ref
  (`P-C39`):
  1. A shim that reads component files or manifests lists such a ref once. `describe` and `start` of it raise
     `ComponentFailed`, whose reason names every file or manifest that defines it. No definition wins.
  2. A third definition is named in the same reason, and so is a definition that is itself broken.
  3. A second definition with the same component id and another contract id has another ref, and stays as `EO-D47`
     point 1 says.

## Questions
