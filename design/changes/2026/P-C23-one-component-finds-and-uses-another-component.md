# P-C23 One component finds and uses another component

Summary: P-C23 Status: open Scope: project Desc: Explore and verify, with a real test, that one component can find another component through the host and use it, for the components of the Tengri JAR shim and the embedded shim, and record what the design still lacks.

- *Created:* 2026-12-29
- *Spawned:*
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

- **A test first.** An integration test in `tengri-java-impl` (or `tengri-java-test-support`) builds two small components, `finder-component` that offers a capability and `consumer-component` that finds it and calls it, runs them under the Tengri JAR shim and the embedded shim, and checks the result. What fails is the finding.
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

1. **How the code of a component gets a finder** (direction in "Direction on the handle": a new optional interface, as `TengriReconfigurable`). `JH-D24` gives the Tengri object only to a shim (`TengriAware`). Nothing says how component code gets one (a hook on the component, a parameter of its factory or constructor, `JT-D7`, or a capability the host passes). To verify in the code: whether a component has any such hook today.
2. **Declarative or imperative use.** `ES-D36` takes an instance that already runs. It cannot start the dependency on demand, which `JP-D13` does for an HTTP `requires`. Do components need both a declared dependency (checked and ordered by the host) and an `acquire` from code? This is questions 2 and 3 below.
3. **Ownership of a shared instance.** `EO-D35` says the creator owns and stops what it made, but `acquire` with `IF_NONE` may return an instance that already ran. The caller cannot tell whether it created the instance, so it cannot tell whether it may stop it. The result of `acquire` may need to say so.
4. **No cleanup of what a component created.** `EO-D35` point 3 rules out stopping a made component with its creator, so a component that acquires with `ALWAYS` and then stops without calling `stop` leaks an instance. To verify: whether a component has a stop or close hook where it could release what it made.
5. **The edges of `find` and `acquire` (`EO-D18`).** None matched gives none, and a failed start is an unchecked error. Not recorded: more than one match (which one, in what order), and a candidate that fails to start while another one would match.
6. **Cycles and re-entrancy.** If A asks for B in its own `start` and B asks for A, A is not yet a running instance. Does it deadlock, recurse, or return none? Does the host hold a lock during `start`? Exploration item 5 covers the cycle, but not this re-entrancy of the finder itself.
7. **Class loading (exploration item 3).** `JH-D39` says where the factory class is found. It does not say which class loader defines the generated contract interface that two component loaders must both see, nor how an exception type crosses two loaders. Direction in "Direction on class loading" below.
8. **Authority.** `stop(instance)` is on the finder, so a component that has a finder could stop any instance, including one the host started. This is question 1 below, and the direction of 2026-12-30 settles it (see "Direction on the handle" after this list).
9. *Withdrawn (2026-12-30, the user):* remote components. The HTTP and process shims bind to systems that do not know Tengri, so it is not a gap (see "Correction on the remote shims").
10. **The order in which the host closes.** `JH-D34` point 1 stops every instance when the host closes, and says nothing of the order. A consumer that stops after its provider gets the "instance gone" error (`EO-D34` point 4) in its own `close`. Proposed (not yet chosen by the user): stop in reverse order of start, as a best effort (a dependency that a component acquired late, after another one started, can invert it). Question 13.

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
- **A contract class that comes from the JAR's own loader is an exception, not a skip with a warning.** The Tengri JAR shim checks where the contract class was defined when it loads the component. A class defined by the loader of the JAR itself (the host class path has none) is an error that names the JAR, the component and the contract. Not yet decided: which call raises it (`discover`, which would fail the whole scan, or `start`) and which exception. This differs from `JT-D3`, which skips a component with a malformed header and logs; the user does not want a skip with a warning where a wrong thing is found, so whether the other skips of `JT-D3` should also become errors is a separate question (question 9).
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

## Not in this change

- The way the host puts its own code into the components that others can find: that is `P-C24`.
- Components in a language other than Java: the Java host and its shims only.
- Components behind the HTTP shim or the process shim: they are not Tengri aware, and nothing is asked of them.
- A shim that bridges to a fully running separate Tengri process (a distributable system). If it is made, the reverse channel and what follows from it (authentication, a proxy that crosses it, one process with several components, what a remote component made when it or its process dies) come with it, as a change of its own: `P-C35`.

## Questions to settle when accepted

1. Does a component get the Tengri object itself, or only a narrower handle that finds and starts components (so that a component cannot stop the host)? *Direction: a narrow handle made for each component instance, which stops only what it started. See "Direction on the handle".*
2. Does a component name what it needs in its manifest (so the host can check it, order the start and refuse a missing one), or does it ask at run time?
3. Does the used component start when the consumer starts, or on the first call?
4. Which module holds the two test components, and are they built as JARs for the Tengri JAR shim test?
5. *Answered (2026-12-30, the user):* the remote case is not in this change. The HTTP and process shims bind non-Tengri systems, and a bridge shim to a separate Tengri process is a later change of its own.
6. Does `acquire` tell the caller whether it started the instance or found one that ran, so that only the creator stops it (gap 3)?
7. Does a component stop what it created when it stops, and with what hook (gap 4)?
8. The test matrix: a JAR component using a JAR component, an embedded one using a JAR one, and a JAR one using an embedded one, each with the failure cases of gaps 5 and 6.
9. Should the other skips of `JT-D3` (a component with a missing or malformed header, an unknown class, a class that does not implement the contract, a malformed capability) become errors too, as the private contract now is?
10. Does the manifest carry a version of the contract, checked at load, against the version skew of "Direction on class loading"?
11. Which call raises the error for a contract class that comes from the JAR's own loader, and with which exception?
12. *Answered (2026-12-30):* when a matching candidate fails to start, `acquire` goes on to the next one; the failures are raised together if none starts, and reported to a host listener (logged by default) if a later one does. See "Direction on the finder".
13. In what order does the host stop the instances when it closes (gap 10)? Proposed: the reverse of the order they started.
