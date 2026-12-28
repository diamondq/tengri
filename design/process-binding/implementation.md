# Process Binding: implementation

*Subsystem `EX` (Process Binding). Design: `design.md`. Implementation item IDs are `EX-I<n>`.*

*Status:* todo

## Items

### EX-I1 The manual page for the process binding

Summary: EX-I1 Status: blocked Blocked By: JX-I6 Desc: The manual page that tells an author of a local-executable plugin how to write the plugin file, with the binding of a method and of a service, and worked examples.

- *Covers:* none (the manual page only; the decisions are covered by the items of `JX`)
- *Deliverables:*
  - Manual: `manual/process-binding.md`, with the plugin file, the program and its resolution, the placeholders and groups, `env`, `cwd`, `stdin`, the result forms, the failures, the service binding and the examples of `EX-R1` (a script, a `docker run` and a docker web server); it says that a number in `args` must be quoted, because an argument is text or a group
  - Example bindings: a method binding and a service binding as test resources of `java/shims/tengri-java-shim-process`, which the tests read
- *Done when:*
  - the examples of the page are the example bindings that the tests of `JX-I4` and `JX-I6` read
- *Implementation Item Dependencies:* `JX-I6`
- *Manual:* `manual/process-binding.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `EX-D1` | `JX-I2` | `ex_d1_*` |
| `EX-D2` | `JX-I3`, `JX-I4` | `ex_d2_*` |
| `EX-D3` | `JX-I3` | `ex_d3_*` |
| `EX-D4` | `JX-I1`, `JX-I6` | `ex_d4_*` |
| `EX-D5` | `JX-I4` | `ex_d5_*` |
| `EX-D6` | `JX-I4` | `ex_d6_*` |
| `EX-D7` | `JX-I5` | `ex_d7_*` |
| `EX-D9` | `JX-I5` | `ex_d9_*` |
| `EX-D8` | `JX-I6` | `ex_d8_*` |
