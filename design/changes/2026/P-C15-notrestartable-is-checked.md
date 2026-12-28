# P-C15 Is NotRestartable a checked error

Summary: P-C15 Status: done Scope: ES Desc: Say whether the declared error `NotRestartable` of `PluginShim.yaml` is a checked or an unchecked exception in the generated Java, and record it in the schema design.

- *Created:* 2026-12-28
- *Outcome:* `NotRestartable` stays a checked error, as `PluginShim.yaml` already declares it (`EO-D27`). Whether a declared error is checked remains the choice of its schema (`ES-D4`), with no general rule. No code changed.
- *Spawned:* `EO-D27`

Source: an observation of the run of `P-C13` (`JH-I42`, 2026-12-28), which the user asked to be recorded as a change.

## Why

`JH-I42` declared `NotRestartable` in `PluginShim.yaml` as a checked error, because `EO-D25` does not say whether it is checked or unchecked. The generated `NotRestartableException` is therefore checked, and every caller of `restart` and `reconfigure` has to handle it.

## Questions to settle when accepted

1. *(done; by EO-D27)* Is `NotRestartable` checked, as built, or unchecked? Checked.
2. *(done; by EO-D27)* Does the answer follow a rule for every declared error of a schema (`ES-D*`), or is it only for this one? No rule: each declared error says (`ES-D4`).
