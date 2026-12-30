# P-C20 Move the instance operations of Tengri to ComponentFinder

Summary: P-C20 Status: done Scope: JH Desc: Move `stop` and `reconfigure` from `Tengri` to `ComponentFinder<T>`, where they take an `InstanceEntry<T>`, and leave `Tengri` with the operations of the host as a whole.

- *Created:* 2026-12-28
- *Spawned:* `JH-D40`, `JH-I55`
- *Outcome:* `JH-D40` settles the five questions, and `JH-I55` made it: `ComponentFinder<T>` has `stop(InstanceEntry<T>)`, `reconfigure(InstanceEntry<T>, ComponentConfig)` and `instanceOf(Object)`, `Tengri` lost `stop`, `reconfigure` and `requireMethod`, and the callers and the manual pages go through the finder.

Source: the user's request after `P-C19`, in which `Tengri` becomes a contract. This change changes the contract that `P-C19` made; `P-C19` is done.

## Why

1. **The operations belong to the component.** `stop` and `reconfigure` act on one instance of one component: `reconfigure` checks the config against the entries of that component (`JH-D18`) and fills it from the stores (`EO-D19`). `ComponentFinder` already has `stop(InstanceRef)`, which only forwards to `Tengri.stop`, so the host has the same operation twice.
2. **A small `Tengri`.** After `P-C19`, `Tengri` is the contract of the host: `builder()`, `finder(...)`, `close()`, the embedded components and the lookup of an instance by its object. The operations of one contract are on the finder of that contract.
3. **A typed finder should take a typed instance.** `ComponentFinder<Greeter>.stop(InstanceRef)` accepts the instance of any component. With an `InstanceEntry<T>` the compiler rejects an instance of another contract.

## The design in brief

- **`ComponentFinder<T>` has `stop(InstanceEntry<T>)` and `reconfigure(InstanceEntry<T>, ComponentConfig)`.** `Tengri` has neither. The behaviour is that of today: `stop` stops the children of the instance first, the deepest first (`EO-D25` point 4, `JH-D31` point 4), and an instance that is gone raises no error (`EO-D14` point 4); `reconfigure` checks the config (`JH-D18`), fills it from the stores (`EO-D19`), raises `NotRestartable` for a child (`EO-D25` point 6) and stops the children on success (`EO-D28`).
- **`stop(InstanceRef)` of the finder ends.** It is replaced by the typed form, and not kept beside it.
- **What stays on `Tengri`:** `builder()`, `finder`, `close`, `embeddedComponent`, `removeEmbeddedComponent`, `instanceOf` and `knownInstance`. The last two look over every shim and every contract, and `knownInstance` is public for the shims (`JH-D34` point 2; no shim calls it today).
- **A child.** `knownInstance(Object)` gives an `InstanceEntry<Object>`, so a child has no typed instance for the finder of its contract. This change settles how a caller gets one (question 1).
- **Records.** `JH-D19` point 4 and `JH-D31` point 2 name `Tengri.reconfigure` and `Tengri.instanceOf`, and `EO-D14` point 4, `EO-D18` point 4 and `JH-D20` describe `stop`. The new decision modifies them, and the tests that call `Tengri.stop` and `Tengri.reconfigure` (the tests of the shim modules and of the implementation, and `HttpShim`, which already calls `finder.stop`) change with it, and so do the manual pages `manual/embedded-components.md` and `manual/jar-components.md`, which call `tengri.stop(...)` (the child example gets its instance from `tengri.instanceOf`).

## Not in this change

- A change of behaviour of `stop` or `reconfigure`.
- `restart`, which is an operation of the shim contract only and has no method on `Tengri`.
- `P-C19`, and the fake shim and the conformance tests of `P-C18`.

## Questions to settle when accepted

1. *(done; by JH-D40)* How does a caller get the typed instance of a child (a component that a method returned, `EO-D25`) for `stop`? Options: a cast of `knownInstance`, a method of `Tengri` that takes the interface class and the object, or a method of the finder that finds the instance of an instance.
2. *(done; by JH-D40)* Does `requireMethod(Class, String)`, a static method of `Tengri` that no shim or main code calls (only `TengriHostApiTest` does), move to a helper class of the API in this change, or is it dropped, since a contract is an odd home for a static helper?
3. *(done; by JH-D40)* Does the typed `stop` replace the id-only form for a caller that has only an instance id (for example one that was saved), or does that caller look the instance up with `find` first?
4. *(done; by JH-D40)* An `InstanceEntry<T>` carries only the instance id that the finder uses; erasure lets a caller pass an instance of another contract (`knownInstance` gives an `InstanceEntry<Object>`). Does the finder check that the instance belongs to its contract, and what does it raise when it does not (`TengriInvalidCallException`), or does it act on the id alone as `Tengri.stop` does today?
5. *(done; by JH-D40)* Does `reconfigure` read the component from the `InstanceEntry` (its `component` field) or only its `instance`, and does the instance of the instance stay valid after a `reconfigure` as it does today?
