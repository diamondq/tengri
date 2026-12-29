# P-C16 The answers to the questions raised by the run of P-C13

Summary: P-C16 Status: done Scope: project Desc: Settle the questions that the run of `P-C13` raised, one at a time with the user, and carry each answer into a decision and the implementation items that it needs.

- *Created:* 2026-12-28
- *Spawned:* `EX-Q2`, `EX-Q3`, `JH-Q1`, `JH-Q2`, `JH-Q3`, `JH-Q4`, `JH-Q5`, `JP-Q1`, `JP-Q2`, `JP-I14`, `JX-I14`, `JX-Q2`, `JP-Q3`, `EH-D9`, `EX-D14`, `JP-I15`, `JX-I15`, `EO-D30`, `JP-I13`, `JX-I13`, `JH-D36`, `JH-I48`, `JE-I7`, `JT-I7`, `JP-I12`, `EO-D29`, `JH-I47`, `JH-D35`, `JH-I46`, `JE-I6`, `JT-I6`, `JP-I16`, `JX-I16`, `EO-D31`, `JH-I27`, `EX-D12`, `EX-D13`, `EO-D28`, `JX-I11`, `JE-I5`, `JT-I5`, `JP-I11`, `JX-I12`
- *Outcome:* Every answer is a decision and every item it needed is done: EO-D31 was approved by the user, and the items of the four shims (Java embedded, Tengri JAR, HTTP, process) for EO-D28, EO-D30, EO-D31, JH-D35, JH-D36, EX-D13, EX-D14, EH-D9 and ES-D15. JH-I23 was not spawned by this change.

Source: the questions that the user asked to be recorded from the observations of the run of `P-C13` (2026-12-28), and the user's answers to them, taken one by one. The observations that became their own changes are `P-C14` and `P-C15`.

## Why

The run of `P-C13` left observations that the approved decisions did not settle. The user asked for a question for each, to go through individually. Each answer is a decision, and an answer that changes behaviour has an implementation item. This change collects what those answers produce, so that the work can be found in one place. Every question that the run raised is now answered. The change is finished when its items are.

## Questions to settle when accepted

1. *(done; by EX-D12)* Where does the nested binding of a returned instance sit, and may a service binding return one? In the `result`; a service binding may not.
2. *(done; by EX-D13)* May `error-if-nonempty` take a message path? Yes.
3. *(done; by EO-D28)* What happens to the children of a parent that is restarted or reconfigured? They stop first.
4. *(done; by EO-D21)* Does a blank or null filter still raise an error in the Java finder? No: `EO-D21` already says it matches every instance, so the code is the gap, and `JH-I27` is its item.
5. *(done; by JH-D35)* Does the tag of an `any` get checked in generated errors, in calls on in-JVM components, and in a nested record's rules? Yes to all three, with the plain tag check and no CEL for errors.
6. *(done; by EO-D29)* Does the finder describe every component before it starts the first? No: it takes the components of each shim once and describes them one at a time.
7. *(done; by JH-D36)* Should the capabilities routine of the shims be one helper in the core API? Yes.
8. *(done; by EO-D30)* What does a failing `capabilities` call do? It fails `start`, `restart` and `reconfigure` with `ComponentFailed`, and a failed restart or reconfigure keeps the old state.
9. *(done; by ES-D15)* Which error does a record rule that a binding read breaks raise? The invalid-call error, as `ES-D15` point 3 says; the two shims wrap it in `IllegalArgumentException` and are the gap.
10. *(done; by EH-D9, EX-D14)* What is the form of `release`, and what happens to a nested method with a parameter named `handle`? One form, `{request, ok}`, and the file is skipped for a `handle` parameter.
11. *(done; by EX-D4)* Can a service component answer `capabilities`? The question does not arise: `EX-D4` point 2 says the `Service` contract has `endpoints()` and nothing else, so a service component has no `instanceCapabilities`.

## Answers so far

1. `EX-Q2` (where the nested binding of a returned instance sits): `EX-D12`. The nested `methods` and `release` sit in the `result`, and a `service` binding returns no component. No code changes.
2. `EX-Q3` (the message of `error-if-nonempty`): `EX-D13`. It may take an optional `message` path. The process shim item is `JX-I11`.
3. `JH-Q1` (restart of a parent and its children): `EO-D28`. A successful restart or reconfigure stops the children first. The items are `JE-I5`, `JT-I5`, `JP-I11` and `JX-I12`.
4. `JH-Q2` (a blank filter in `ShimProvider.parse`): already settled by `EO-D21`, with no new decision. The item `JH-I27` was already there, and now also names the Javadoc of `ComponentFinder` and `manual/embedded-components.md`.
5. `JH-Q3` (the tag check on `any` in errors and parameters): `JH-D35`. The items are `JH-I46` (errors, the core check and the nested record), `JE-I6` and `JT-I6` (the in-JVM shims), and `JP-I16` and `JX-I16` (the HTTP and process shims, added in the run).
6. `JH-Q4` (the finder describes every matching shim before the first start): `EO-D29`. The item is `JH-I47`.
7. `JH-Q5` (a shared helper for asking capabilities): `JH-D36`. The items are `JH-I48` (the helper) and `JE-I7`, `JT-I7` and `JP-I12` (the three shims that use it).
8. `JP-Q1` (a failing capabilities call): `EO-D30`. The items are `JP-I13` and `JX-I13`, the roll back of the HTTP and process shims.
9. `JP-Q2` (a record rule that a binding read violates): already settled by `ES-D15`, with no new decision. The items are `JP-I14` and `JX-I14`.
10. `JP-Q3` (the form of `release`, and a parameter named `handle`): `EH-D9` for the HTTP binding and `EX-D14` for the process binding. The items are `JP-I15` and `JX-I15`.
11. `JX-Q2` (a service component and the capabilities call): already settled by `EX-D4`, with no new decision and no item.
