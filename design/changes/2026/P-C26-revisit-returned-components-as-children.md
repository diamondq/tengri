# P-C26 Revisit whether a returned instance is a child that is tied to its producer

Summary: P-C26 Status: done Scope: EO Desc: Decide whether a component that a method returns should be tied to the instance that made it (stopped with it, stopped on its restart or reconfigure), or be an independent instance, and whether "child" is the right concept.

- *Created:* 2026-12-29
- *Spawned:* `EO-D34`, `EO-D35`, `EO-D36`, `ES-D36`, `JH-D49`, `JH-I73`, `JE-I11`, `JT-I11`, `JP-I20`, `JX-I21`
- *Outcome:* A returned instance is an ordinary, independent instance, not a child: every reference to a component is a proxy (`EO-D34`), a returned or created instance is public and owned by whoever started it (`EO-D35`), a result is data or a component reference (`EO-D36`), a config entry may name an instance (`ES-D36`), and the Java host has no child (`JH-D49`, `JH-D50`); the schema, the core API, the host and the four shims were changed (`JH-I73`, `JE-I11`, `JT-I11`, `JP-I20`, `JX-I21`).

Source: the user, while `P-C25` was accepted: calling a returned instance a "child" and tying it to its producer may have been a conceptual mistake.

## Why

1. **A returned instance is tied to its producer today.** `EO-D25` makes it an instance with a `parentInstanceId`, private (`find` and `acquire` skip it), stopped when its parent stops, and not restartable or reconfigurable. `EO-D28` stops it when its parent is restarted or reconfigured, so a caller that holds one must ask the producer again.
2. **The tie costs more than it gives.** `P-C25` keeps `EO-D28` as it is, and an in-place reconfigure (`JH-D42`) still has to stop the children, because the host cannot know which of them depend on the changed config. That takes away much of the benefit of an in-place reconfigure.
3. **The word suggests ownership that the design may not want.** A returned instance is a handle that the caller owns (`EO-D25` point 4), which looks more like an ordinary instance than a part of its producer.

## The design in brief

- Look again at `EO-D25` (the child instance), `EO-D26` (a returned instance that is already known), `EO-D28` and `EO-D31` (the stop and the release of children on a restart or reconfigure), `EO-D30`, `JH-D31` point 4 and `JH-D34` point 1, and at the same rules in the shims (`JE-I5`, `JT-I5`, `JP-I11`, `JX-I12`).
- The outcome may leave the rules as they are, keep the instance but drop the tie, or rename the concept.

## Note: every component reference is a proxy

Said by the user while `P-C21` was discussed, and not recorded before: a component that a caller holds, and a contract-typed parameter or result of a method (`P-C21`), is a proxy object that implements the contract through a Java interface. In the embedded shim it is the same proxy, with no network behind it. The stable proxy of `P-C25` is part of this. It was discussed in an agent conversation, and no change or decision records it yet, so the decision that makes the proxy the only form of a reference has to be written down when this change is accepted. It bears on the questions below, because a proxy can outlive the instance behind it (question 1), and on `P-C21`, which relies on it to give a contract-typed value a meaning.

## Direction under discussion (the user, 2026-12-30)

- A component is only ever created through the lifecycle mechanism of a shim, and the shim that created it owns its lifecycle. Code cannot create a component by hand.
- When component A asks Tengri to create component B (from any shim, also its own), B has a lifecycle of its own, independent of A. A may pass B back as a result. There is then no "child" and no tie to the producer, so `EO-D25` (as a creation rule) and `EO-D28` would go, and `EO-D26` becomes the only rule for a returned component.
- Every reference that a consumer holds is a proxy (the user: "I think", so decided). The HTTP and process shims bind systems that are not Tengri aware, so they never ask Tengri to create B: when such a system returns a handle (`EH-D8`, `EX-D11`), the shim makes an instance for it and the caller holds its proxy. A component of a remote Tengri host (the bridge of `P-C35`) receives a Tengri proxy, asks it to create B, and gets a proxy back.
- A component that passes `this` as an argument or result has it converted by the shim to the proxy of its instance, so the shim needs a map from the object to its instance, and the same instance always gives the same proxy.

- The creator owns the component: when A asks Tengri to create B, A must eventually stop B. The stop of A does not stop B; only an explicit stop by A ends it, apart from the close of the host (and, if kept, the close of the channel to a remote Tengri host, which ends what that host created; this is for `P-C35`). The user decided this on 2026-12-30.
- No reference counting for now. A stop of B while a consumer holds its proxy gives that consumer the "instance gone" error. The proxy protocol should leave room for a later retain and release, with the host recording the holders, if leaks turn out to matter.

- A method result is Tengri data or a component reference (a proxy), never a plain object: a call through a remote shim is serialized, so a result must be a type Tengri supports. The embedded shim enforces the same, so a component behaves the same in every shim. A result that is neither data nor a known instance is an error, and the shim never wraps a returned object into an instance. A session or a cursor is therefore a component made through Tengri. The user decided this on 2026-12-30.

- A config entry can be a component reference (like an `InstanceRef`), so a component can be started with another component given to it. A capability value cannot be a component reference, so the filter of the finder stays on data. The user decided this on 2026-12-30.

- A component in a process or behind HTTP does not create components: those systems are not Tengri aware, and the HTTP and process shims only bind a method to a call (the user, 2026-12-30, when `P-C23` dropped them). The remote cases that remain (a reverse channel to Tengri, what happens to what a remote component created, a process that hosts several components) belong to a remote Tengri host that joins as a distributable system, which is `P-C35`.

- A component that is created or returned is an ordinary instance: `find` and `acquire` can return it, so it is not private (this drops `EO-D25` point 5). It has no `parentInstanceId`: the creator has no effect on its lifecycle. The proxy of an instance stays valid across `restart` as well as `reconfigure`, so a reference that B holds to A keeps working when A is restarted. The finder gets no start by `ComponentRef` in this change; it can be added later. The user decided this on 2026-12-30.

How a component of a JAR or embedded shim asks Tengri to create B, and gets the finder to do it, is `P-C23`; the finder already has `acquire` and `stop`. How a component of a remote Tengri host does it is `P-C35`.

Still open under this direction: whether a start by `ComponentRef` (no filter) is worth adding to the finder, which depends on how many components are created and how often.

## Not in this change

- The stable proxy and the in-place reconfigure (`P-C25`), which keeps `EO-D28` as it is.

## Questions to settle when accepted

1. *(done; by EO-D35)* Should a returned instance outlive a `restart` or `reconfigure` of its producer, and if so what does it hold on to? Agreed: yes, it is independent, and what it holds is a proxy that stays valid across a restart (`EO-D34`, `ES-D36`).
2. *(done; by EO-D35)* Should the stop of the producer still stop what it returned? Agreed: no, only an explicit stop by the creator, or the close of the host.
3. *(done; by EO-D35)* Should a returned instance keep a `parentInstanceId`, stay out of `find` and `acquire`, and be listed by `running()`, or be an ordinary instance? Agreed: an ordinary instance, with no `parentInstanceId`.
4. *(done; by EO-D35)* Should the concept keep the name "child", and which records and manual pages change if it does not? Agreed: the concept goes; the records and pages that change are `JH-I73`, `JE-I11`, `JT-I11`, `JP-I20` and `JX-I21`.
