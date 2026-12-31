# P-C39 Gaps found while implementing P-C23

Summary: P-C39 Status: open Scope: project Desc: Settle six behaviours of the host, the embedded shim and the Tengri JAR shim that the approved decisions do not cover, found while implementing P-C23.

- *Created:* 2026-12-30
- *Spawned:*
- *Outcome:*

Source: the observations returned by the child that implemented `P-C23`, which the user asked to keep as one open change on 2026-12-30.

## Why

The nine items of `P-C23` are done. While implementing them, the child found behaviour that no approved decision covers and that is outside the items. Each point below is what the code does now.

## The points

1. **An instance that started but fails the loader check** is not stopped. No decision names it.
2. **A consumer whose start fails** leaves the providers it acquired running. No decision says to stop them.
3. **`reconfigure` does not fill declared dependencies.** `EO-D42` says only that they are filled before start. The `restart` that `P-C18` adds to the finder has the same gap, and the answer here holds for both: `restart` and `reconfigure` fill an empty `instance` entry the same way (decided in the review of `P-C18`, 2026-12-30).
4. **Instances are told apart by object identity.** An embedded factory that returns one shared object looks like several identical instances.
5. **A declared instance entry reaches component code as the text of the provider instance id.** The shims do not hand over a proxy as `ES-D36` point 2 says. `P-C23` lists how component code gets the proxy as open.
6. **The temp folders of `ComponentJars` sit inside the jar folder** that the Tengri JAR shim scans.

Three more points were found with these (a duplicate component id with the same contract id, `DiscoverFailed` failing the whole acquire, and `-Interface` optional in a manifest instance entry). They moved to `P-C36` on 2026-12-30, because they fall under the error rule of `EO-D38` ("Gaps found while implementing `P-C23`").

## Questions to settle when accepted

1. For each point above, what should the host or the shim do: is it a fault under `EO-D38` that raises, or a case that is handled and reported?
