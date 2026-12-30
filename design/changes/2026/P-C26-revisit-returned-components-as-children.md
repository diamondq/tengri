# P-C26 Revisit whether a returned instance is a child that is tied to its producer

Summary: P-C26 Status: open Scope: EO Desc: Decide whether a component that a method returns should be tied to the instance that made it (stopped with it, stopped on its restart or reconfigure), or be an independent instance, and whether "child" is the right concept.

- *Created:* 2026-12-29
- *Spawned:*
- *Outcome:*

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

## Not in this change

- The stable proxy and the in-place reconfigure (`P-C25`), which keeps `EO-D28` as it is.

## Questions to settle when accepted

1. Should a returned instance outlive a `restart` or `reconfigure` of its producer, and if so what does it hold on to?
2. Should the stop of the producer still stop what it returned?
3. Should a returned instance keep a `parentInstanceId`, stay out of `find` and `acquire`, and be listed by `running()`, or be an ordinary instance?
4. Should the concept keep the name "child", and which records and manual pages change if it does not?
