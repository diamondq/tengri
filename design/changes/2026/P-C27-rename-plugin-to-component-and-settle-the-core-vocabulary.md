# P-C27 Rename plugin to component and settle the core vocabulary

Summary: P-C27 Status: open Scope: project Desc: Replace the overloaded word "plugin" with "component", rename "interface" to "contract" and "plugin object" to "instance", and settle the other core names, in the design, the schema and the code.

- *Created:* 2026-12-29
- *Spawned:*
- *Outcome:*

Source: the user's review of 2026-12-29 of the naming conventions of Tengri, started from the request to look through the code and the design and name the top 5 to 10 concepts.

## Why

1. **"Plugin" means four things.** The design and the code use it for the startable unit (`PluginRef`, `pluginId`), for a registration (`EmbeddedPlugin`), for the object that a caller invokes ("the plugin object", `EO-D18`) and for a method result (`ES-D20`, "a method may return a plugin").
2. **"Interface" means three things.** A Java interface, a schema interface (`ES-D6`) and the "plugin shim interface". `@TengriInterface`, `interfaceId` and the module `tengri-interfaces` all use it for the second.
3. **"Instance" means two things.** `PluginInstance` is a reference with an `instanceId`, while `TengriInstance<T>` pairs it with the object, and in Java an instance is the object itself.
4. **The prefixes disagree.** The model types are `Plugin*` and the host machinery is `Tengri*`, but `TengriInstance`, `TengriProvider` and `TengriInterface` are model types.

## The concepts, as the user confirmed them on 2026-12-29

| | Concept | Name chosen | Replaces |
|---|---|---|---|
| A | A piece of functionality that implements a contract | **Component** | Plugin |
| | The contract that a component implements | **Contract** | Interface, plugin interface |
| B | The metadata that describes a component | **ComponentRef** (component id and contract id), **ComponentDescription**, **descriptor** | `PluginRef`, `PluginDescription` |
| C | The functionality that manages the life cycle of components | **Shim** (unchanged) | Shim |
| D | The object that a caller invokes, which implements the contract | **Instance** | "the plugin object" |
| E | A complete reference to one started component, which points to D | **InstanceRef** | `PluginInstance` |

1. **Component** was chosen after the alternatives `Provider`, `Implementation`, `Service`, `Module`, `Unit`, `Capsule`, `Agent`, `Facet`, `Aspect`, `Spirit`, `Vessel` and `Weave` were looked at. None was clearer. OSGi uses the word in the same sense (`P-C6`). The clash with Spring and AWT usage is accepted.
2. **A binding is not metadata.** A binding (`EH-`, `EX-`) is the wire protocol between a host and a remote component. It belongs with the shim and the instance, not with B.
3. **A shim is itself a component.** `PluginShim` is a contract in `tengri-interfaces`, so C is a special case of A.
4. **An instance is not always a proxy.** For an embedded component the caller gets the real object, and the host wraps it only when the contract returns components or uses `any` (`JH-D31`). For a remote component it is a proxy that talks over the binding.
5. **A component may have many instances.** Starting a component twice gives two instances, each with its own `InstanceRef`.

## Proposed, not yet chosen

These came from the same review. The user has not decided them, and they are for the next steps of this change.

1. **The prefix rule.** `Component*` names the model and wire types, and `Tengri*` names only the host entry point and its machinery (`Tengri`, `TengriFactory`, `TengriProxy`, `TengriAny`).
2. **`TengriInstance<T>`** becomes `InstanceEntry<T>(InstanceRef ref, T instance)`, chosen by the user on 2026-12-29: the pair of the reference (E) and the instance it points to (D), as a `Map.Entry` pairs a key and a value. It is not itself an instance, so `RunningInstance`, `ActiveComponent` and `Located` were dropped, and `InstancePair` and `InstanceTuple` were the other candidates.
3. **`TengriProvider<T>`** becomes `ComponentFinder<T>`, `Tengri.provider(Class)` becomes `finder(Class)`, and `get(..., StartPolicy, ...)` becomes `acquire(...)`, because `get` may start an instance.
4. **`criteria`** becomes `filter` everywhere, and the capability sources are called "described" (descriptor) and "reported" (the `capabilities` call).
5. **`Configuration`** becomes `ConfigStore`, and the duplicate `ConfigEntryDescription` and `ConfigEntryKind` in the `shim` and `configuration` packages are merged.
6. **The module `tengri-interfaces`** becomes `tengri-schemas`.
7. **`@TengriInterface`** becomes `@Contract`, and `interfaceId` becomes `contractId`.
8. **`@TengriReturnsPlugin`** becomes `@ReturnsInstance`, and "a method may return a plugin" (`ES-D20`) becomes "a method may return an instance".
9. **Housekeeping.** `java/tengri-java-core` still exists beside `tengri-java-api` and `tengri-java-impl`, and `java/shims` has the HTTP and process shims that CLAUDE.md does not list.

## What to explore

1. **Every place the words occur.** The decisions, questions, research topics, items and changes, the schema YAML, the generated Java, the tests and the manual. `dq-design search plugin` is the start.
2. **What may be renamed.** An approved decision is never edited (the approval guard), so a rename of every affected decision through a modification or a supersession would rewrite most of the design to change no rule. The approach below avoids that.
3. **Wire compatibility.** The names `PluginRef`, `pluginId`, `interfaceId` and `PluginInstance` are in the schema and so in the HTTP and process bindings. The first version is not released (`EO-D22`), so a rename is free now and a cost later.
4. **The order.** Design first (the glossary decision), then the schema and the generator, then the Java API, then the implementation and the shims.

## The approach: one decision and a mechanical bulk replace

The user agreed on 2026-12-29 that the rename is a bulk search and replace across everything, and not a supersession of each approved decision. The scale is about 1,660 occurrences of "plugin" in 45 design files and about 7,265 in the Java, YAML and POM files. The rename keeps every meaning, so it changes no rule, and the approval guard exists to stop a change of a rule.

1. **One vocabulary decision.** A `*(proposed)*` decision in `EO` that the user approves. It lists each old word and its new one (the table above, and the points of "Proposed" that the user takes on), and says that the rename is mechanical: no rule changes, and an old id read at an old commit means the same thing as its renamed text. It is the audit trail, and it makes the bypass below a documented and approved exception.
2. **A script and a mapping table.** The agent writes a script and a table of phrases, applied longest first, and runs it as a dry run that prints the diff.
   1. The table is phrase by phrase, never a blind replace of "plugin". Examples: `plugin interface` becomes "contract", `interfaceId` becomes `contractId`, "the plugin object" becomes "the instance", `PluginInstance` becomes `InstanceRef`, `PluginRef` becomes `ComponentRef`, and a bare "plugin" becomes "component".
   2. "Interface" alone stays where it means a Java interface, so that mapping is reviewed by hand.
   3. The script fixes the article ("a" or "an") where a replacement changes the first letter.
   4. A word the table does not cover is listed in the dry run for the user to decide, and is not replaced.
3. **The design files go in one commit by the user.** The user reviews the diff and commits with the bypass variable (`[approval] bypass_env`, here `DQ_DESIGN_ALLOW_APPROVED_EDIT`) set to `1`, so the `approved-text-changed` findings become notices. The agent never sets the variable and never commits. `dq-design build --strict` must be clean after it, and no id changes.
4. **The code follows in separate commits.**
   1. First the schema YAML, then the schema generator, and the regeneration of the Java from the schema.
   2. Then the API, the implementation, the shims and the tests, with `git mv` for each renamed file so that history follows.
   3. Each step ends with `./mvnw.cmd -q install` passing.
5. **Nothing is kept as an alias.** The first version is not released (`EO-D22`), so the old names are removed and not deprecated.

## Not in this change

- New behaviour. This change renames and defines, and changes no rule.
- The operation names `describe`, `describeShim`, `discover` and `running`, unless the review of point 1 of "Proposed" shows they must follow.

## Questions to settle when accepted

Answered by the user on 2026-12-29 (the approach above):

1. *(answered)* Is the vocabulary one new decision (a glossary in `EO`) plus a list of renames, or one decision per concept? One decision, as point 1 of the approach says. The user approves the decision.
2. *(answered)* Are the old names kept as deprecated aliases in the Java API for one release, or is the rename clean because nothing is released? Clean, as point 5 says.
3. *(answered)* Are the old decisions edited in place with the bypass variable, or left as they are and read through the glossary? Edited by the script, in one commit by the user with the bypass variable, as points 2 and 3 say.

Answered by the user on 2026-12-29 (the answers are in the same order as the questions):

4. *(answered)* Does `PluginShim` become `ComponentShim`, or just `Shim`? Just `Shim`: the schema name and the Java interface become `Shim`.
5. *(answered)* Does the product description ("a plugin ecosystem", `EO-D1`) become "a component ecosystem", or is it ordinary English that stays? It becomes "a component ecosystem".
6. *(answered)* Do the historical files (the bodies in `archive.md`, the files in `rationale/` and `research/`, and the `done` change files) get the rename, or stay as written? They get the rename, so `dq-design search` finds the new words everywhere.

Still open:

7. Do the points of "Proposed, not yet chosen" come into this change, or into a second change after the core words are done? A second change keeps this rename mechanical.
