# P-C23 One plugin finds and uses another plugin

Summary: P-C23 Status: open Scope: project Desc: Explore and verify, with a real test, that one plugin can find another plugin through the host and use it, for the Java plugins of the Tengri JAR shim and the embedded shim, and record what the design still lacks.

- *Created:* 2026-12-29
- *Spawned:*
- *Outcome:*

Source: the user's request of 2026-12-29 to create a change to explore and verify the ability for one plugin to find and use another plugin.

## Why

1. **Only a shim uses another plugin today.** `JH-D24` gives a shim the Tengri object (`TengriAware`) so that the HTTP shim can start a `Service` that a `requires` entry names (`JP-D13`, `JP-D14`). A plugin itself has no such way: nothing in the design says how plugin code, once running, asks for another plugin.
2. **The pieces exist but are not shown together.** The provider can `get` an instance by a capability filter (`EO-D14`), the host adds `pluginId` to the values of every instance (`EO-D17`), and the shims make instances. No test starts a plugin that, from its own code, finds a second plugin and calls it.
3. **Class loading is the hard part.** A plugin of the Tengri JAR shim has its own class loader. It can call another plugin through an interface only if both see the same interface class. How that works, and what it forbids, is not recorded.

## What to explore

1. How the code of a plugin gets the Tengri object or the provider (a `TengriAware`-like hook on the plugin, a parameter of its factory, or a capability that the host passes).
2. How it finds the other plugin: by `pluginId`, by a capability filter, or by interface, and what happens when there is none, more than one, or one that fails to start.
3. How it calls the other plugin: through a generated interface (`JH-D15`), and which class loader owns that interface.
4. The life of the used instance: who starts it, who stops it, whether it is shared (`StartPolicy.IF_NONE`) or its own (`ALWAYS`), and what happens when the user stops first.
5. Cycles: plugin A requires B and B requires A.
6. The same questions across the shims: a JAR plugin using a JAR plugin, an embedded plugin using a JAR plugin, and a JAR plugin using an embedded one.

## The design in brief

- **A test first.** An integration test in `tengri-java-impl` (or `tengri-java-test-support`) builds two small plugins, `provider-plugin` that offers a capability and `consumer-plugin` that finds it and calls it, runs them under the Tengri JAR shim and the embedded shim, and checks the result. What fails is the finding.
- **Then the records.** Each gap the test shows becomes a `*(proposed)*` decision, or a question when no answer can be recommended. Nothing is invented in the code (the guide's rule).
- **Then the fix.** An implementation item for each approved decision.

## Not in this change

- The way the host puts its own code into the plugins that others can find: that is `P-C24`.
- Plugins in another language or in a process (`EX-`, `JX-`): the Java shims only.

## Questions to settle when accepted

1. Does a plugin get the Tengri object itself, or only a narrower handle that finds and starts plugins (so that a plugin cannot stop the host)?
2. Does a plugin name what it needs in its manifest (so the host can check it, order the start and refuse a missing one), or does it ask at run time?
3. Does the used plugin start when the consumer starts, or on the first call?
4. Which module holds the two test plugins, and are they built as JARs for the Tengri JAR shim test?
