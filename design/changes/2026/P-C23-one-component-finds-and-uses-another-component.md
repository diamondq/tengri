# P-C23 One component finds and uses another component

Summary: P-C23 Status: open Scope: project Desc: Explore and verify, with a real test, that one component can find another component through the host and use it, for the components of the Tengri JAR shim, the embedded shim, the HTTP shim and the process shim, and record what the design still lacks.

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
7. The HTTP and process shims (`EH-`, `EX-`, `JP-`, `JX-`): how a component behind HTTP or in a process finds, creates and stops another component, and how it is given a proxy (a reverse channel to Tengri, since calls go one way today), how that channel is authenticated, and how a proxy crosses it. Also the case where one process hosts several components, and whether the restart of one ends the others.

## The design in brief

- **A test first.** An integration test in `tengri-java-impl` (or `tengri-java-test-support`) builds two small components, `finder-component` that offers a capability and `consumer-component` that finds it and calls it, runs them under the Tengri JAR shim and the embedded shim, and checks the result. What fails is the finding.
- **Then the records.** Each gap the test shows becomes a `*(proposed)*` decision, or a question when no answer can be recommended. Nothing is invented in the code (the guide's rule).
- **Then the fix.** An implementation item for each approved decision.

## Added from the discussion of P-C26 (2026-12-30)

`P-C26` is heading for a design in which a component asks Tengri to create another component and owns it. That bears on this change:

- **The pair that exists.** The finder already has `acquire(filter, ALWAYS, config)` to start a component and `stop(entry)` to stop it, and the shims already start components through `start(component, config)`. Exploration item 4 (who starts and who stops) is answered in the direction of `P-C26`: the creator owns what it created, and only its explicit stop (or the close of the host) ends it. A stop of the creator does not stop it. A use of an instance that was stopped gives the "instance gone" error.
- **Every reference is a proxy.** What a component gets from the finder, and a contract-typed parameter or result, is a proxy (`P-C21`), also in the embedded shim. The code of a component that passes `this` gets it converted to the proxy at the shim boundary.
- **A config entry may be a component reference** (and a capability value may not), so one component can be started with another one given to it.
- **Remote components are in this change.** Today a component behind HTTP or in a process does not call Tengri at all (calls go one way, from the host), and no reverse channel exists in `EH-` or `EX-`. The user has said to assume that this change gives them one. It must carry a Tengri proxy to the component, so it can ask the host to create a component and get a proxy back (the remote handle of `EH-D8` and `EX-D11` becomes a Tengri reference).
- **No transport to close.** The design has no concrete transport: HTTP is request and response and a process is a command or a service process. A shim that creates a component stops it when its own instance stops (`JP-D13` point 4 is the model). What happens to what a remote component created when that component stops or its process dies is a question for this change.

## Not in this change

- The way the host puts its own code into the components that others can find: that is `P-C24`.
- Components in a language other than Java: the Java host and its shims only.

## Questions to settle when accepted

1. Does a component get the Tengri object itself, or only a narrower handle that finds and starts components (so that a component cannot stop the host)?
2. Does a component name what it needs in its manifest (so the host can check it, order the start and refuse a missing one), or does it ask at run time?
3. Does the used component start when the consumer starts, or on the first call?
4. Which module holds the two test components, and are they built as JARs for the Tengri JAR shim test?
