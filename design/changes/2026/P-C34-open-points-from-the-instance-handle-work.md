# P-C34 Open points from the work on instances without children

Summary: P-C34 Status: open Scope: project Desc: Four points that the run of `P-C26` noticed and that no decision settles: the Tengri JAR `contractId`, the `{instanceId}` of a process handle command, the health command on a handle restart, and `InstanceChildren` in `JH-D37`.

- *Created:* 2026-12-30
- *Spawned:*

Source: observations of the child run of `P-C26`; the user asked for them to be recorded in one change.

## Why

1. **The Tengri JAR shim has no `contractId` header.** Its manifest parser accepts `Config-n-Kind: instance` but has no header for the `contractId` of the instance, so it passes null. No decision covers it (`JT-I11`).
2. **`{instanceId}` of a process handle command.** In the handle commands of the process shim, `{instanceId}` is now the own id of the handle instance. Neither `EX-D11` nor `JX-D11` settles it (`JX-I21`).
3. **A handle restart runs the health command again.** A restart or a reconfigure of a handle instance re-runs the health command of its component. The design does not say so (`JX-I21`, `JP-I20`).
4. **`JH-D37` still lists `InstanceChildren`.** Point 1 of `JH-D37` names `InstanceChildren` among the API helpers, but `P-C26` removed it. `JH-D37` is approved, so only the user can have it superseded or revised.

## What to explore

1. What `contractId` the Tengri JAR manifest should carry for an `instance` entry, and the name of its header.
2. Whether `{instanceId}` in a handle command is the handle instance's own id, and the decision that says so.
3. Whether a handle instance has a health command of its own, or none.
4. The revision or superseding of `JH-D37` that removes `InstanceChildren`.

## Questions to settle when accepted

1. *(todo)* Which of the four points need a decision, and which only a correction of the text?
