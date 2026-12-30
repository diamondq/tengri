# P-C30 The Tengri JAR shim reads a config entry kind by its generated name

Summary: P-C30 Status: done Scope: project Desc: JarShim.java still reads a ConfigEntryKind with valueOf, which breaks ES-D34 and JH-D45 point 5; use the generated fromName.

- *Created:* 2026-12-29
- *Spawned:* `JT-I10`
- *Outcome:* `JT-I10` made `JarShim` read a `ConfigEntryKind` with the generated `fromName`. An unknown name raises the invalid-call error of `JH-D45`, and the discovery loop still skips that component with a logged warning (`JT-D4`). No other `valueOf` on a generated enum is left.

Source: an observation of the child run of `P-C21`, during `JH-I69`; the user asked for it to be recorded.

## Why

1. **`valueOf` ignores the wire name.** `JarShim.java` (around line 397) reads a `ConfigEntryKind` with `ConfigEntryKind.valueOf`. `ES-D34` and `JH-D45` point 5 say that an enum is read by its declared name, and the generator already writes `fromName` for that. No item of `P-C21` covers the JAR shim here.

## What to explore

1. Replace `valueOf` with the generated `fromName` and make an unknown name raise the unknown-enum error that `JH-D45` describes.
2. Look for other `valueOf` calls on a generated enum in the shims and the host.

## Questions to settle when accepted

1. *(done; by JT-I10)* Is any other `valueOf` on a generated enum left in the shims or the host? No: a search of the shims, the host and the API found only `JarShim.java` line 403 (the other `valueOf` calls are `String.valueOf` and `Long.valueOf`), so this is the whole change.
