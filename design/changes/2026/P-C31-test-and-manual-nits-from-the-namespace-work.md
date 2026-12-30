# P-C31 Test name and manual package name left over from the namespace work

Summary: P-C31 Status: done Scope: project Desc: Rename the jh_d45_* refusal test in HttpShimErrorNamesTest that really checks JH-D46 and ES-D30, and settle the Java package the manual gives for ConfigSource.

- *Created:* 2026-12-29
- *Spawned:* `JH-D48`, `JH-I70`, `JH-I72`
- *Outcome:* `JH-I72` renamed the refusal test of `HttpShimErrorNamesTest` to `jh_d46_*`. `JH-D48` and `JH-I70` settled the Java package of `ConfigSource` as `com.diamondq.tengri.configsource` and moved the classes, the tests and the manual to it.

Source: observations of the child run of `P-C21`; the user asked for them to be recorded.

## Why

1. **A test carries the wrong id.** `HttpShimErrorNamesTest` has a `jh_d45_*` refusal test that checks `JH-D46` and `ES-D30` (the name only), so the id in its name misleads.
2. **The manual and the default disagree.** The manual says the Java package of `ConfigSource` is `com.diamondq.tengri.configuration`, while the namespace rule gives `com.diamondq.tengri.configsource` by default.

## What to explore

1. Rename the test to the id it checks.
2. Decide whether the manual or the namespace of `ConfigSource` is right, and change the other to match.

## Questions to settle when accepted

1. *(done; by JH-D48)* Is the package of `ConfigSource` `configuration` or `configsource`? The user chose `configsource`.
