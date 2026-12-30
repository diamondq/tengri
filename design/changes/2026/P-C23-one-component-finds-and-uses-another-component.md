# P-C23 One component finds and uses another component

Summary: P-C23 Status: accepted Scope: project Desc: Explore and verify, with a real test, that one component can find another component through the host and use it, for the components of the Tengri JAR shim and the embedded shim, and record what the design still lacks.

- *Created:* 2026-12-29
- *Spawned:* `EO-D39`, `EO-D40`, `EO-D41`, `EO-D42`, `ES-D37`, `JH-D51`, `JH-D52`, `JH-D53`, `JH-D54`, `JH-D55`, `JH-D56`, `JT-D10`, `JT-D11`, `JH-I74`, `JH-I75`, `JH-I76`, `JH-I77`, `JH-I78`, `JH-I79`, `JH-I80`, `JT-I13`, `JT-I14`
- *Outcome:*

Source: the user's request of 2026-12-29 to create a change to explore and verify the ability for one component to find and use another component.

## Why

1. **Only a shim uses another component today.** `JH-D24` gives a shim the Tengri object (`TengriAware`) so that the HTTP shim can start a `Service` that a `requires` entry names (`JP-D13`, `JP-D14`). A component itself has no such way: nothing in the design says how component code, once running, asks for another component.
2. **The pieces exist but are not shown together.** The finder can `acquire` an instance by a capability filter (`EO-D14`), the host adds `componentId` to the values of every instance (`EO-D17`), and the shims make instances. No test starts a component that, from its own code, finds a second component and calls it.
3. **Class loading is the hard part.** A component of the Tengri JAR shim has its own class loader. It can call another component through a contract only if both see the same interface class. How that works, and what it forbids, is not recorded.

## What to explore

1. How the code of a component gets the Tengri object or the finder (a `TengriAware`-like hook on the component, a parameter of its factory, or a capability that the host passes).
2. How it finds the other component: by `componentId`, by a capability filter, or by contract, and what happens when there is none, more than one, or one that fails to start.
3. How it calls the other component: through a generated interface (`JH-D15`), and which class loader owns that contract.
4. The life of the used instance: who starts it, who stops it, whether it is shared (`StartPolicy.IF_NONE`) or its own (`ALWAYS`), and what happens when the user stops first.
5. Cycles: component A requires B and B requires A.
6. The same questions across the shims: a JAR component using a JAR component, an embedded component using a JAR component, and a JAR component using an embedded one.
7. *Dropped (2026-12-30, the user):* the HTTP and process shims (`EH-`, `EX-`, `JP-`, `JX-`). See "Correction on the remote shims" below.

## The design in brief

- **~~A test first.~~ Revised 2026-12-30: the tests come with each implementation item** (see "Direction on the tests"). The first plan was an integration test in `tengri-java-impl` (or `tengri-java-test-support`) with two small components, `finder-component` and `consumer-component`. It is overtaken: a consumer needs the handle and the filled `instance` config entry, which do not exist, and the guide forbids inventing them in code before the decisions. The findings came from reading the code.
- **Then the records.** Each gap the test shows becomes a `*(proposed)*` decision, or a question when no answer can be recommended. Nothing is invented in the code (the guide's rule).
- **Then the fix.** An implementation item for each approved decision.

## Added from the discussion of P-C26 (2026-12-30)

`P-C26` is heading for a design in which a component asks Tengri to create another component and owns it. That bears on this change:

- **The pair that exists.** The finder already has `acquire(filter, ALWAYS, config)` to start a component and `stop(entry)` to stop it, and the shims already start components through `start(component, config)`. Exploration item 4 (who starts and who stops) is answered in the direction of `P-C26`: the creator owns what it created, and only its explicit stop (or the close of the host) ends it. A stop of the creator does not stop it. A use of an instance that was stopped gives the "instance gone" error.
- **Every reference is a proxy.** What a component gets from the finder, and a contract-typed parameter or result, is a proxy (`P-C21`), also in the embedded shim. The code of a component that passes `this` gets it converted to the proxy at the shim boundary.
- **A config entry may be a component reference** (and a capability value may not), so one component can be started with another one given to it.
- **Correction on the remote shims (2026-12-30, the user): they are out of this change.** This section first said that remote components are in this change, with a reverse channel that carries a Tengri proxy to a component behind HTTP or in a process. That does not apply. The HTTP shim and the process shim only bind a method to an HTTP call or to process arguments: what is behind them is a system that does not know Tengri, so it never asks to create a component. Nothing is a gap for them. The shim itself already uses other components, which is the case that exists (`JP-D13`: the HTTP shim starts a `Service` that a `requires` entry names, with the finder of `JH-D24`). A shim that bridges to a running separate Tengri process (a distributable system) may come later. It would bring the reverse channel, its authentication, a proxy that crosses it, one process with several components, and what a remote component made when it or its process dies; that is a change of its own, `P-C35`, not this one (see "Not in this change").

## Added from the review of this change against the approved P-C26 decisions (2026-12-30)

`EO-D34`, `EO-D35`, `EO-D36`, `ES-D36` and `JH-D49` are approved. What they settle and what stays open for this change:

**Settled by them (no longer to explore):**

- Who owns a made component: its creator (`EO-D35` points 2 and 3). The stop of the creator does not stop it.
- A use of a stopped instance: the "instance gone" error (`EO-D34` point 4).
- A reference is a proxy, one per instance, with `this` converted at the boundary (`EO-D34`, `JH-D49` point 1).
- One declarative route exists: a config entry of kind `instance` (`ES-D36`). The host checks that it names a running instance and the shim hands over its proxy.

**Still open (gaps found):**

1. **How the code of a component gets a finder** (direction in "Direction on the handle": a new optional interface, as `TengriReconfigurable`; declared dependencies in "Direction on declared dependencies"). `JH-D24` gives the Tengri object only to a shim (`TengriAware`). Nothing says how component code gets one (a hook on the component, a parameter of its factory or constructor, `JT-D7`, or a capability the host passes). To verify in the code: whether a component has any such hook today.
2. **Declarative or imperative use.** `ES-D36` takes an instance that already runs. It cannot start the dependency on demand, which `JP-D13` does for an HTTP `requires`. Do components need both a declared dependency (checked and ordered by the host) and an `acquire` from code? This is questions 2 and 3 below.
3. **Ownership of a shared instance.** `EO-D35` says the creator owns and stops what it made, but `acquire` with `IF_NONE` may return an instance that already ran. The caller cannot tell whether it created the instance, so it cannot tell whether it may stop it. The result of `acquire` may need to say so.
4. **No cleanup of what a component created.** `EO-D35` point 3 rules out stopping a made component with its creator, so a component that acquires with `ALWAYS` and then stops without calling `stop` leaks an instance. To verify: whether a component has a stop or close hook where it could release what it made.
5. **The edges of `find` and `acquire` (`EO-D18`).** None matched gives none, and a failed start is an unchecked error. Not recorded: more than one match (which one, in what order), and a candidate that fails to start while another one would match.
6. **Cycles and re-entrancy.** If A asks for B in its own `start` and B asks for A, A is not yet a running instance. Does it deadlock, recurse, or return none? Does the host hold a lock during `start`? Exploration item 5 covers the cycle, but not this re-entrancy of the finder itself.
7. **Class loading (exploration item 3).** `JH-D39` says where the factory class is found. It does not say which class loader defines the generated contract interface that two component loaders must both see, nor how an exception type crosses two loaders. Direction in "Direction on class loading" below.
8. **Authority.** `stop(instance)` is on the finder, so a component that has a finder could stop any instance, including one the host started. This is question 1 below, and the direction of 2026-12-30 settles it (see "Direction on the handle" after this list).
9. *Withdrawn (2026-12-30, the user):* remote components. The HTTP and process shims bind to systems that do not know Tengri, so it is not a gap (see "Correction on the remote shims").
10. **The order in which the host closes.** `JH-D34` point 1 stops every instance when the host closes, and says nothing of the order. A consumer that stops after its provider gets the "instance gone" error (`EO-D34` point 4) in its own `close`. Proposed (not yet chosen by the user): stop in reverse order of start, as a best effort (a dependency that a component acquired late, after another one started, can invert it). Question 13.
11. **A component that hands out an instance with its ownership.** A component makes an instance and returns it from a method, and the documentation of the method says that ownership passes to the caller. Under "Direction on the handle" a handle stops only what it started, so the caller (another component with its own handle) cannot stop it. The user raised this on 2026-12-30; the host sees only that the instance left its creator as a result, and cannot tell a hand-out from a long-lived instance that the creator returns for shared use. Question 14.

**Direction on the handle (2026-12-30, the user):** question 1 is answered as follows, to become a proposed decision when the test shows the shape of it.

- A component gets a **narrow handle made for that component instance**, not the Tengri object. It has `finder(Class)` and nothing of `close`, `embeddedComponent`, `removeEmbeddedComponent`, `instanceOf` or `knownInstance`.
- The host records which handle started which instance. `stop` and `reconfigure` through a handle work **only on the instances that handle started**; on any other instance they raise `TengriInvalidCallException`. This makes the ownership of `EO-D35` something the host enforces, and gives gap 3 (does the caller know it started the instance) and the visibility of `P-C24` point 5 a caller identity to work with.
- **No grant for authority over instances that others made.** A group of peers that share a resource (for example components that use one GPU, where one must stop the others to free memory) is handled by a component that owns the group: an ownership component that creates the individual components, hands out their proxies, and is the only one that stops or reconfigures them. The users of a proxy can call it but cannot stop it. A grant by the host of a filter (and a contract-less `stopMatching`) was discussed and dropped.
- **An instance that the host started** (not a component) has no handle that owns it, so only the host stops it, through the full Tengri object that the host holds (the user, 2026-12-30). Through a handle, `stop` and `reconfigure` of it raise `TengriInvalidCallException`.
- **How the handle reaches the component (gap 1; the direction of the user, 2026-12-30):** by the pattern of `TengriReconfigurable` and `TengriCapabilityReporter`, an optional interface that the instance implements next to its contract, which is not a contract and has no schema. `TengriAware` is not reused as it is: its `attach(Tengri)` gives the full object, which is for shims (`JH-D24`). So a new interface, with a name to choose (here `TengriHandleAware`), with one method `attach(<handle>)` and a type for the handle (a name to choose):
  1. A shim that runs the instance in the JVM (the Tengri JAR shim and the embedded shim) calls it on the real object behind the proxy (`TengriProxy.unwrap`), after the object is made and before `start` returns, so the instance has the handle before its first call. It is not a constructor parameter, which stays the config (`JT-D7`).
  2. One instance has one handle for its whole life, as it has one proxy (`EO-D34` point 2). `restart` makes a new object (`JH-D42` point 3), and `attach` is called on it with the same handle. A reconfigure in place keeps the object and calls nothing.
  3. When the instance stops, its handle can still find, but a `stop` through it of an instance it started is no longer its to do. What a stopped handle may do (nothing, or only raise the "instance gone" error) is for the test to show.
  4. To check in the code: that both in-JVM shims can reach the real object where `TengriReconfigurable` and `TengriCapabilityReporter` are asked today.
  5. HTTP and process components do not use it: they are not Tengri aware (see "Correction on the remote shims").

**Direction on class loading (2026-12-30, the user):**

What the code does (read, not yet run): each JAR has a `URLClassLoader` whose parent is the loader of the shim, and it looks in the parent first (`JT-D3`, `JarShim`). Embedded components are on the host class path. `TengriProxy.wrap` defines the proxy in the loader of the contract class, and the finder casts a result to the `Class` that the caller passed (`TengriImpl`, `componentContract.cast`). Nothing sets the thread context class loader during a call; only `Tengri.builder()` reads it (`JH-D39`).

- **The rule:** a contract that components share is on the host class path, with every type in its signatures (records, enums, `any` types, errors). All three pairs (JAR to JAR, embedded to JAR, JAR to embedded) then see one `Class`. A JAR that bundles a copy that the host does not have gets its own `Class` for it, and the finder's cast to the class of the caller fails with `ClassCastException`. A contract that only a JAR holds can be named by no one else.
- **A contract class that comes from the JAR's own loader is an exception, not a skip with a warning.** The Tengri JAR shim checks where the contract class was defined when it loads the component. A class defined by the loader of the JAR itself (the host class path has none) is an error that names the JAR, the component and the contract. `start` raises it, as `ComponentFailed` (the component stays a failing candidate), and `discover` does not (question 11, see "Direction on a broken component of a JAR"). This differs from `JT-D3`, which skips a component with a malformed header and logs; the other skips of `JT-D3` become errors the same way (question 9).
- **No switch of the thread context class loader on a call.** A call runs with the context loader of its caller, and a provider that needs its own loader (for `ServiceLoader`, JDBC or a serialization library) sets it itself. Recorded as a known limit.
- **Version skew is open.** The loading is parent first, so the contract of the host wins over a copy bundled in a JAR, and a JAR built against another version of the contract fails with a `LinkageError` at call time. Whether the manifest should carry a contract version for a check at load is question 10.
- **To test:** two JARs that share a contract on the host class path (works), and one JAR that bundles its own copy of a contract (raises the error above). To check in the code: how many of the existing JAR tests bundle their own contract, since they would now fail.

**Direction on the finder (2026-12-30, the user):** read in `TengriImpl` (`ShimProvider`: `find`, `acquire`, `running`, `candidates`, `start`), where the code does not yet do what this says.

- **The order of "the first match" is defined per shim.** The shims in their order (`EO-D21`). Within a shim, running instances in the order they started, and components in the order of their ids (the Tengri JAR shim sorts by JAR file name, then component id). To check in the code: the order of the folder scan of the Tengri JAR shim, which may be unsorted today.
- **No flag for the owner; `ALWAYS` to own.** The result of `acquire` stays `Optional<InstanceEntry<T>>`. `IF_NONE` means shared: the instance lives until the host closes, and the caller is never obliged to stop it. A component that wants to control the life of what it started uses `ALWAYS`. The host records that the handle started an instance (inside the call that starts it), and `stop` or `reconfigure` through a handle on an instance it did not start raises `TengriInvalidCallException`. This answers gap 3 and question 6, and leaves gap 4 (what a component must do on its own stop) open.
- **`IF_NONE` is atomic per contract.** Today `acquire` calls `running()` and then `start()` with no lock (`TengriImpl`), so two callers at the same moment can each start an instance of a shared component. The check and the start happen under one lock for the contract. The same-thread re-entry (a component that asks for itself or for a cycle in its own start, gap 6) is to be settled with it, since a lock held during `start` and a component that asks for itself recurse without end.
- **A failed start does not end the call, and the failure is not lost (the user chose, 2026-12-30).** Today a failed start (`ComponentFailed`, `ConfigInvalid`, a describe failure) raises at once and no other candidate is tried, so a later call meets the same failure and never reaches a component that would work. Now `acquire` goes on to the next matching candidate, and keeps the failure in two ways:
  1. **Raised when nothing starts.** `acquire` keeps each failure. When no candidate starts, it raises one `TengriException` with the first failure as its cause and the others suppressed (as `Tengri.close()` collects, `JH-D34`). The `ConfigInvalid` of a start (an invalid config of the caller) is not a failure of the candidate: it is raised at once as today, since the next candidate would refuse the same config.
  2. **Reported to the host when a later candidate starts.** Each failure that was passed over goes to a listener that the host builder sets (a name to choose, here `onStartFailure(componentId, error)`). With no listener set, the failure is logged at error level. The listener sees the failures of calls that succeed, and those that raise.
  - Left out for now: a candidate that failed is not put at the back or kept out for a time (a quarantine). Add it if a test shows a failing start that is slow or has side effects each time.
  - To decide when the decision is written: whether the `ConfigInvalid` exception above is right for every `ConfigInvalid` (a config entry that only one candidate rejects).
- **A shim that fails fails the find.** `running()` and `candidates()` raise `TengriException` when one shim is not configured or fails to authenticate, also for a contract that the shim has nothing of. Kept: no skip (the user's view of skips, above).
- **A class mismatch raises a `TengriException`, not a raw `ClassCastException`.** `componentContract.cast(object)` (in `running` and `start`) should name the contract and the two loaders (the class-loading direction above).

**Direction on cycles and re-entrancy (2026-12-30, the user):** read in `JarShim` (`start`, `startInternal`, `construct`), where the code does not yet do this. The embedded shim has the same shape in `start` (not read).

What the code does: `start` is `synchronized (mLock)` and the constructor of the component runs under it. The instance is added to `mInstances` only after the constructor and the capabilities answer, so `running()` does not list it while its code runs. A same-thread cycle (A asks for B in its start, B asks for A) finds no A, starts a second A, and recurses until `StackOverflowError`. A start that waits on another thread that asks the finder blocks on the same lock. A find from another thread blocks for as long as a slow start holds it, also for an unrelated contract.

- **The host holds no lock while component code runs.** The constructor, `attach`, the capabilities answer (`TengriCapabilityReporter`), `reconfigure` (`TengriReconfigurable`) and `close` run outside any lock; the lock covers bookkeeping only. This changes `start` in the Tengri JAR shim and the embedded shim.
- **A starting instance is reserved.** Before its code runs, the host records the component being started, who asked and on which thread. A reserved instance is not listed by `find` or `running()` and is never given out, so no one gets a half-initialized instance.
- **`IF_NONE` looks at running instances and at reservations** (under the per-contract lock of the direction on the finder, which now covers the check and the reservation only, not the start). A match that another thread is starting: the caller waits for it, 5 seconds unless the host sets another limit (the limit of `JH-D41` point 5), and then gets the instance or its failure; past the limit it fails. A match that the same call chain is starting is a cycle.
- **A cycle is a failure of that candidate**, which names the chain (A, B, A). It goes through the failed-start mechanism of the direction on the finder: the next matching candidate is tried, and the failure is raised with the others or reported to the host listener.
- **A component's own start may not ask for another instance of the same component** (`ALWAYS` included): the same chain check refuses it as a cycle. A component that needs a second instance of itself asks after its start.
- **Lazy use avoids the problem.** A component that keeps its handle and acquires at its first call finds both components running, so a call from A to B to A is an ordinary re-entrant call. A cycle through config references (`ES-D36`) cannot happen at start, because the referenced instance must already run, and no stop cascades through one (`EO-D35`).

**Direction on the stop of a component and on the close order (2026-12-30, the user):** read in `TengriImpl.close`, `JarShim` (`retire`, `closeObject`) and `EmbeddedShim` (`closeObject`), where the code does not yet do this.

What the code does: the shim calls `AutoCloseable.close()` on the real object when its instance stops (the embedded shim only when the component says `ownsObject`), after it has marked the proxy stopped. A `close()` that throws is caught and logged as a warning in both shims, although `Shim.stop` can raise `ComponentFailedException`. `Tengri.close()` goes through the shims in order and, within a shim, through `running()`, which is the order of the start, so a provider stops before its consumer, and every instance of one shim before those of the next.

- **The stop hook of a component is `AutoCloseable.close()`.** A component stops what it made in its `close()`, through its handle. The handle works until `close()` returns, and every call on it after that raises the "gone" error. This answers gap 4 and question 7.
- **Nothing happens to what a component made and did not stop, and nothing is reported.** `EO-D35` point 3 stands: it keeps running until the host closes. The host cannot tell a leftover from an instance that its creator handed out with ownership (see gap 11), so a report or a stop would break that pattern.
- **A `close()` that throws surfaces.** The instance still counts as stopped, and `stop` raises `ComponentFailed` with the failure. At the close of the host it is collected with the others (`JH-D34` point 1). This replaces the logged warning in both shims.
- **The host closes in the order of the dependencies, then the reverse of the start.** The host records each acquire through a handle (also one that found a running instance) and each config reference (`ES-D36`) as an edge from the consumer to the provider, beside the table of the creators. `close()` stops a consumer before the providers it acquired or was given, across all shims. The reverse of the order in which instances finished starting, across all shims and not within one, breaks the ties and the cycles. This answers gap 10 and question 13. To check in the code: that the host can order across the shims (the instance id of a shim is its own, `i<n>`).

**Direction on a hand-out with ownership (2026-12-30, the user):** gap 11 and question 14 are answered as follows.

- **The creator hands an instance out explicitly.** The handle has a method (a name to choose, here `handOver(instance)`) that the creator calls before it returns the instance from a method whose documentation says that ownership passes to the caller. From then on any holder of the proxy may stop it (and `reconfigure` it) through its own handle: the instance has no single owner any more. The creator keeps no ownership of it after the call, so it must not stop it afterwards unless it holds it as any other holder.
- **A returned instance that was not handed over stays the creator's.** A long-lived instance that a component returns for shared use is not stoppable by its callers. `stop` of it through another handle raises `TengriInvalidCallException`, as `Direction on the handle` says.
- **A hand-over is for an instance that the handle started.** A handle cannot hand over an instance that it did not start, or that it received as a hand-over (a holder that wants to pass it on returns it, and the one who receives it already may stop it).
- **The check is on the instance only** (the user, 2026-12-30): a hand-over is allowed for any instance that the handle started, wherever the call is made. A handed-over instance, stopped by its holder, leaves no trace for the creator: its proxy gives the "gone" error on its next call (`EO-D34` point 4).

**Direction on declared dependencies (2026-12-30, the user):** gap 2 and questions 2 and 3 are answered as follows.

What exists: a config entry of kind `instance` with a `contractId` takes the id of a running instance and the host hands the component its proxy (`ES-D36`), and the host refuses a required entry with no value with `ConfigInvalid`, which names it (`JH-D18`). It cannot start anything, and instance ids are made at run time, so an operator cannot write one in a config file. The manifest of a JAR does not carry the kind yet: `JT-D4` has `flag`, `number`, `text` and `texts`, so a JAR component cannot declare such an entry. The HTTP shim starts a service on demand with its own `requires` list (`JP-D13`, `JP-D14`).

- **A component may declare what it needs, and may ask in code.** The declaration is for the fixed case, checked and ordered by the host. The handle (the direction on the handle) stays for the dynamic one: choosing among several candidates, starting a number of workers with `ALWAYS`, acquiring only when needed.
- **A declaration is a config entry of kind `instance`,** extended (a change of `ES-D36`) with an optional `component` or capability filter and a `shared` flag, true by default as in `JP-D13` (`shared: false` is `ALWAYS`, a shared one is `IF_NONE`). When the caller gives no value, the host fills the entry as it fills any missing config (`EO-D19`): it acquires the instance and gives the proxy in the config. A value that the caller gives wins, as for any entry. `JH-D18` and the manifest config headers are reused, and no second list (`requires`) is made for components.
- **A declared dependency starts before the consumer.** The host acquires it when it fills the config, so a provider that is missing, or fails to start, fails the start of the consumer with an error that names the entry (`ConfigInvalid` for a missing one, the failures of the finder direction for one that does not start). The host records the edge from the consumer to the provider for the close order (the direction on the close order), and a declared cycle (A requires B, B requires A) is refused by the chain check of the direction on cycles.
- **An imperative acquire starts when the code asks,** which is lazy when the code keeps its handle and asks at its first call.
- **To do for the code, once decided:** the manifest of a JAR carries the kind `instance`, its `contractId`, the Java class of the contract (as `JP-D14` has for `requires`, because the host has only the contract id and the finder needs the class) and the filter and `shared`; and `ConfigEntryDescription` gains the same fields, which changes the schema of `ConfigEntryDescription` (`JH-D46`).
- **Left for the decisions:** whether the Java class of the contract is given in the entry, or the host looks it up by contract id; and whether a filter may name more than the `componentId`.

**Direction on the tests (2026-12-30, the user):** questions 4 and 8 are answered as follows.

What the tests look like today: each test of `tengri-java-shim-jar` compiles component source with the JDK compiler and packs it with a manifest into a temp folder (`JarShimTest`, `JarShimChildrenTest` and others, each with its own helper). The contract classes are test classes on the class path of the test, which is the host's class path (the class-loading rule). `tengri-java-impl` cannot take the shims at test scope, because the shim modules take the implementation at test scope (`JH-D38`), which would be a cycle.

- **A new module, `java/tengri-java-integration-test`,** depends on the implementation and both shims, and holds the cross-shim tests, so that tests of different shims share one host. It is a leaf of the reactor, with the profiles `type-java-21` and `junit5` (the layout of the other modules).
- **The test components are compiled at test time,** as the JAR shim tests do it. A shared helper in `tengri-java-test-support` builds a component JAR from source strings and a manifest map (the four private copies of that helper in the JAR shim tests can move to it later). The contracts are hand-written test interfaces on the class path of the module; embedded components are registered in code. The negative cases (a JAR that bundles its own contract, a JAR that starts slowly) are one source string each.
- **The tests are written with each implementation item,** not first. The decisions are recorded as proposed, then approved, then an item for each, and each item brings its rows of the matrix below. The matrix is the acceptance list of the change.
- **The matrix.** The pairs are JAR to JAR, embedded to JAR, JAR to embedded and embedded to embedded. Each is tried in the two ways of use: a declared config entry and an imperative acquire through the handle. The scenarios:
  1. Find and call (the happy path).
  2. None matches: `acquire` with `NEVER` gives none, and a declared required entry gives `ConfigInvalid` that names it.
  3. More than one match: the first by the order of the shim.
  4. A candidate fails to start: the next one is used and the failure goes to the host listener; when all fail, one exception carries the first failure and the others suppressed.
  5. Two threads ask for a shared (`IF_NONE`) instance at once: one instance.
  6. Ownership: the creator stops what it made; `stop` or `reconfigure` of a not-owned instance, or of one that the host started, raises `TengriInvalidCallException`.
  7. A hand-over, and the holder stops the instance.
  8. Cycles: a declared cycle, a cycle in a start with the chain named, an `ALWAYS` of the component itself in its own start (refused), and a lazy cycle (works).
  9. Close: the consumer's `close()` can still call its provider (dependency order); a `close()` that throws surfaces from `stop` and is collected at the close of the host.
  10. Class loading: a shared contract works in every pair; a JAR that bundles its own copy of a contract is an error; a mismatch in the finder gives a `TengriException`.
  11. A restart or reconfigure of the provider while the consumer holds its proxy.
  12. A slow start of a provider does not block a `find` on another thread; the wait for a start in progress ends at the limit.

**Direction on a broken component of a JAR (2026-12-30, the user):** questions 9 and 11 are answered as follows.

What the code does: `JarShim.readJar` logs a warning and skips for each of: a malformed component id, an id listed twice in one JAR, a malformed header, an unknown class, a class that does not implement the contract, broken capabilities, an unreadable JAR, and (`JT-D4` point 1) a second JAR with the same component id. The component is then absent, and a later `start` gives `ComponentNotFound`, with the cause only in the log. `discover` declares only `ShimNotConfigured` and `AuthenticationFailed` (`Shim.yaml`), and the finder calls `discover` on every shim at each `acquire` that has to start something (`candidates()`), so a `discover` that raised for any bad JAR would fail every start through the shim, for every contract.

- **A broken component whose manifest gives its component id and its contract id stays listed by `discover`, and every start of it raises `ComponentFailed` with the cause,** which names the JAR, the component and what is wrong. The failed-start handling of the finder applies to it as to any candidate (the next one is tried, the failure goes to the host listener or is raised with the others), and a bad JAR does not stop the rest. This covers: a contract class that comes from the JAR's own loader (question 11), an unknown class, a class that does not implement the contract, broken capabilities, a malformed header of a component that is otherwise named, and the JAR that loses a duplicate component id (`JT-D4` point 1 changes from "skipped with a logged warning" to this).
- **An error with no component to attach to is raised by `discover`:** a malformed list of component ids, or a missing `ContractId`. It needs a new error on `discover` in `Shim.yaml` (a name and a type to choose when the decision is written; the shim contract is shared by every shim).
- **An unreadable JAR is the exception.** A JAR that is being copied into the folder at run time is unreadable for a moment. It is reported to the host listener (the listener of the finder direction) and looked at again at the next scan (the seed has the modification times), and nothing raises. This is a condition of the environment and not a wrong declaration.
- **This is the rule of `EO-D38`** (approved, from the user's general rule of 2026-12-30): a fault in the programming or the configuration is an exception, as early as it can be known, and only a transient problem warns, retries and skips. The unreadable JAR above is the transient case. The other approved decisions that skip with a logged warning are reviewed in `P-C36`.
- **This answers question 9 and replaces the skips of `JT-D3` and `JT-D4`.** `JT-D3` and `JT-D4` are approved decisions, so the change is a new decision that modifies them, written when the change is taken on.
- **To check in the code:** how many existing tests of the JAR shim expect a skip, since they would now expect a failing candidate or a raise (`JarShimTest` and others).

## Not in this change

- The way the host puts its own code into the components that others can find: that is `P-C24`.
- Components in a language other than Java: the Java host and its shims only.
- Components behind the HTTP shim or the process shim: they are not Tengri aware, and nothing is asked of them.
- A shim that bridges to a fully running separate Tengri process (a distributable system). If it is made, the reverse channel and what follows from it (authentication, a proxy that crosses it, one process with several components, what a remote component made when it or its process dies) come with it, as a change of its own: `P-C35`.

## Questions to settle when accepted

All the questions below are answered (2026-12-30). The decisions that record the answers, all approved by the user on 2026-12-30: question 1 `EO-D41` and `JH-D51`; questions 2 and 3 `EO-D42`, `ES-D37` and `JT-D11`; question 4 and 8 `JH-D56`; question 5 `EO-D36` point 3, as revised (the remote case is `P-C35`); question 6 and 7 `EO-D41`; question 9 and 11 `JT-D10` and `ES-D37`; question 10 `JT-Q2` (deferred, tied to `ES-Q1`, and left out of `Spawned` because a deferred record keeps a change from closing, a change recorded in the dq-design repository); question 12 `EO-D39`; question 13 `JH-D53`; questions 14 and 15 `EO-D41` and `JH-D51`. The cycle, finder order and class-loading directions are `EO-D40`, `EO-D39`, `JH-D52`, `JH-D54` and `JH-D55`.

On the approval the decisions were given their `modifies` clause, and each decision that they modify gained `modified by <id>` (the tag-only edit of the guide). They modify: `EO-D39` (`EO-D18`, `EO-D21`, `EO-D29`), `EO-D40` (`EO-D18`), `EO-D41` (`EO-D35`), `EO-D42` (`EO-D19`, `ES-D36`), `ES-D37` (`ES-D36`, `EO-D10`), `JH-D51` (`JH-D40`), `JH-D52` (`JH-D41`), `JH-D53` (`JH-D34`), `JH-D56` (`JH-D38`), `JT-D10` (`JT-D3`, `JT-D4`, `JT-D7`) and `JT-D11` (`JT-D4`).

1. *(done; by EO-D41, JH-D51)* Does a component get the Tengri object itself, or only a narrower handle that finds and starts components (so that a component cannot stop the host)? *Direction: a narrow handle made for each component instance, which stops only what it started. See "Direction on the handle".*
2. *(done; by EO-D42, ES-D37, JT-D11)* both. A component may declare what it needs as a config entry of kind `instance`, and may ask in code through its handle. See "Direction on declared dependencies".
3. *(done; by EO-D42)* a declared dependency starts before the consumer; an imperative one starts when the code asks.
4. *(done; by JH-D56)* a new module `java/tengri-java-integration-test`; the test components are compiled at test time. See "Direction on the tests".
5. *(done; by EO-D36)* the remote case is not in this change. The HTTP and process shims bind non-Tengri systems, and a bridge shim to a separate Tengri process is a later change of its own.
6. *(done; by EO-D41)* no flag. `IF_NONE` means shared and the caller is never obliged to stop it; a component that wants to own an instance uses `ALWAYS`. See "Direction on the finder".
7. *(done; by EO-D41)* a component stops what it made in its own `close()`, through its handle; nothing is stopped or reported for it. See "Direction on the stop of a component and on the close order".
8. *(done; by JH-D56)* the matrix is four pairs, two ways of use and twelve scenarios, written with each implementation item. See "Direction on the tests".
9. *(done; by JT-D10)* yes. A broken component that has an id and a contract id is a failing candidate, an error with no component to attach to is raised by `discover`, and an unreadable JAR is reported and retried. See "Direction on a broken component of a JAR".
10. *(done; by JT-Q2)* Does the manifest carry a version of the contract, checked at load, against the version skew of "Direction on class loading"?
11. *(done; by JT-D10)* `start` raises `ComponentFailed` (the component is a failing candidate); `discover` does not. The new error of `discover` is for the cases with no component to attach to.
12. *(done; by EO-D39)* when a matching candidate fails to start, `acquire` goes on to the next one; the failures are raised together if none starts, and reported to a host listener (logged by default) if a later one does. See "Direction on the finder".
13. *(done; by JH-D53)* the host closes in the order of the dependencies, then the reverse of the start. See "Direction on the stop of a component and on the close order".
14. *(done; by EO-D41, JH-D51)* the creator calls `handOver(instance)` on its handle before it returns the instance, and then any holder may stop it. See "Direction on a hand-out with ownership".
15. *(done; by EO-D41)* `handOver` is checked against the instance only (it must be one that the handle started), not against the contract.
