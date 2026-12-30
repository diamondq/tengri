# P-C30 The Tengri JAR shim reads a config entry kind by its generated name

Summary: P-C30 Status: open Scope: project Desc: JarShim.java still reads a ConfigEntryKind with valueOf, which breaks ES-D34 and JH-D45 point 5; use the generated fromName.

- *Created:* 2026-12-29
- *Spawned:*
- *Outcome:*

Source: an observation of the child run of `P-C21`, during `JH-I69`; the user asked for it to be recorded.

## Why

1. **`valueOf` ignores the wire name.** `JarShim.java` (around line 397) reads a `ConfigEntryKind` with `ConfigEntryKind.valueOf`. `ES-D34` and `JH-D45` point 5 say that an enum is read by its declared name, and the generator already writes `fromName` for that. No item of `P-C21` covers the JAR shim here.

## What to explore

1. Replace `valueOf` with the generated `fromName` and make an unknown name raise the unknown-enum error that `JH-D45` describes.
2. Look for other `valueOf` calls on a generated enum in the shims and the host.

## Questions to settle when accepted

1. *(todo)* Is any other `valueOf` on a generated enum left in the shims or the host?
