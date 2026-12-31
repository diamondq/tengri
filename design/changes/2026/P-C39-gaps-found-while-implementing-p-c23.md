# P-C39 Gaps found while implementing P-C23

Summary: P-C39 Status: done Scope: project Desc: Settle nine behaviours of the host, the embedded shim and the Tengri JAR shim that the approved decisions do not cover, found while implementing P-C23.

- *Created:* 2026-12-30
- *Spawned:* `EO-D50`, `EO-D51`, `JT-D14`, `JE-D9`, `JH-D68`, `JH-I89`, `JH-I90`, `JH-I91`, `JH-I92`, `JT-I19`, `JE-I16`, `JP-I25`, `JX-I29`, `JE-D10`, `JE-I17`, `JH-D69`, `JE-I18`, `JT-I20`, `JH-D70`, `JH-I93`, `EO-D52`
- *Outcome:* The nine points are settled and implemented (approved by the user, 2026-12-31). Point 1 (a duplicate ref): `EO-D52`, which replaced point 1 of `EO-D50` because a `ComponentRef` cannot tell two definitions of one ref apart; the HTTP, process and Tengri JAR shims list the ref once and it fails, naming every file (`JP-I25`, `JX-I29`, `JT-I19`). Point 5 (a failed `discover`): `EO-D50` point 2, with the words about `find` revised (`JH-I89`). Points 2, 3 and 4 (cleanup of a failed start, and `reconfigure` filling dependencies): `EO-D51` (`JH-I90`, the acquire says what it started and a failed start closes its handles). Point 6 (`-Interface`): `JT-D14` (`JT-I19`). Point 7 (one object behind one instance): `JE-D9` and `JE-D10`, where stopping the instance of an exported object ends the export (`JE-I16`, `JE-I17`). Point 8 (the proxy of a dependency): `JH-D68` and `JH-D70`, from the handle (`JH-I91`, `JH-I93`). A failed `restart` removes the instance: `JH-D69` (`JE-I18`, `JT-I20`). Point 9 (the `ComponentJars` temp folders): `JH-I92`. `JP-D20` was superseded by `EO-D52`.

Source: the observations returned by the child that implemented `P-C23`, which the user asked to keep as one open change on 2026-12-30.

## Why

The nine items of `P-C23` are done. While implementing them, the child found behaviour that no approved decision covers and that is outside the items. Each point below is what the code does now.

## The points

1. **A duplicate component id with the same contract id** is dropped with a warning. `JT-D10` does not say which one applies. `EO-D38` may make it a fault.
2. **An instance that started but fails the loader check** is not stopped. No decision names it.
3. **A consumer whose start fails** leaves the providers it acquired running. No decision says to stop them.
4. **`reconfigure` does not fill declared dependencies.** `EO-D42` says only that they are filled before start. The `restart` that `P-C18` adds to the finder has the same gap, and `EO-D51` point 3 holds for both: `restart` and `reconfigure` fill an empty `instance` entry the same way.
5. **`DiscoverFailed` fails the whole acquire.** `EO-D39` does not say to skip the source and report it.
6. **`-Interface` is optional in a manifest instance entry.** `JT-D11` marks only `-ContractId` as required.
7. **Instances are told apart by object identity.** An embedded factory that returns one shared object looks like several identical instances.
8. **A declared instance entry reaches component code as the text of the provider instance id.** The shims do not hand over a proxy as `ES-D36` point 2 says. `P-C23` lists how component code gets the proxy as open.
9. **The temp folders of `ComponentJars` sit inside the jar folder** that the Tengri JAR shim scans.

Points 1, 5 and 6 may fall under `P-C36` (the review against the error rule of `EO-D38`).

## Questions to settle when accepted

1. *(done; by EO-D50, EO-D51, JT-D14, JE-D9, JH-D68)* For each point above, what should the host or the shim do: is it a fault under `EO-D38` that raises, or a case that is handled and reported? Answered by the user on 2026-12-31: point 7 is a fault; points 2 to 6 as proposed; point 8 as drafted in `JH-D68`. Point 9 is a test-support bug and needs an item only.
2. *(done; by EO-D50)* Which points are decided by `P-C36` and which here? `JT-D10` and `EO-D47` settle the Tengri JAR duplicate and the different-contract duplicate; the same-contract duplicate (point 1) is `EO-D50`.
