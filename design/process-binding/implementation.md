# Process Binding: implementation

*Subsystem `EX` (Process Binding). Design: `design.md`. Implementation item IDs are `EX-I<n>`.*

*Status:* done

## Items

### EX-I1 The manual page for the process binding

Summary: EX-I1 Status: done Blocked By: Desc: The manual page that tells an author of a local-executable component how to write the component file, with the binding of a method and of a service, and worked examples.

- *Covers:* none (the manual page only; the decisions are covered by the items of `JX`)
- *Deliverables:*
  - Manual: `manual/process-binding.md`, with the component file, the program and its resolution, the placeholders and groups, `env`, `cwd`, `stdin`, the result forms, the failures, the service binding and the examples of `EX-R1` (a script, a `docker run` and a docker web server); it says that a number in `args` must be quoted, because an argument is text or a group
  - Example bindings: a method binding and a service binding as test resources of `java/shims/tengri-java-shim-process`, which the tests read
- *Done when:*
  - the examples of the page are the example bindings that the tests of `JX-I4` and `JX-I6` read
- *Implementation Item Dependencies:* `JX-I6`
- *Evidence:* `manual/process-binding.md` and the example bindings `py-transcriber.yaml`, `docker-tts.yaml`, `docker-kokoro-service.yaml`, `tool-example.yaml` and `web-example.yaml` in `java/shims/tengri-java-shim-process/src/test/resources/examples/`; `ProcessBindingExamplesTest` (`ex_i1_*`, 11 tests) loads all five with the shim, runs the method example (groups, a quoted number, `env`, `cwdFromParameter`, the `text`, `json` path and `file` results, an exit code and a stderr pattern mapped to declared errors) and the service example (the child web server, two instances sharing one process, `shared: false`), checks the config entries of the script, `docker run` and docker service examples, and checks that the page shows each of the five files word for word; the three examples of `EX-R1` need Python and Docker, so the tests load them and do not run them; the full suite passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### EX-I2 The manual page for the process binding: errors with a message and a returned instance

Summary: EX-I2 Status: done Blocked By: Desc: The manual page of the process binding gets the object form of an exit-code error with its `message` path, the family of a listed error, and the `handle` result with its nested methods and `release`.

- *Covers:* `EX-D10`, `EX-D11`, `EX-D12`
- *Deliverables:*
  - Manual: `manual/process-binding.md` gets the entry `{error, message}` of an exit code and of a stderr pattern, the rule for a path that does not lead to text, the errors that a method declares through the family of a listed error, the `handle` result, the nested `methods` with `{handle}` and `release`, and an example of a program with a `withModel`
- *Done when:*
  - the examples of the page are the bindings that the tests of `JX-I8` and `JX-I10` read
- *Evidence:* `manual/process-binding.md` (the section "The errors of a method", the section "A method that returns an instance" and its example "a program with a `withModel`"); the `withModel` example is the `HEAD` and `HANDLES` binding of `ProcessShimHandleTest` (`JX-I10`, `ex_d11_*`) and the error entries and the stderr of the error section are the ones of `ProcessShimErrorTest` (`JX-I8`, `ex_d10_*`, `jx_d10_*`), in `java/shims/tengri-java-shim-process`; the page puts the nested `methods` and `release` under `result` beside `encoding` and `path`, as implemented, and notes that `error-if-nonempty` takes no `message`
- *Implementation Item Dependencies:* `JX-I8`, `JX-I10`
- *Manual:* `manual/process-binding.md`

### EX-I3 The manual page for the process binding: the report entry

Summary: EX-I3 Status: done Blocked By: Desc: The manual page of the process binding describes the `report` entry in place of the mapped method `capabilities`.

- *Covers:* `EX-D15`
- *Deliverables:*
  - Manual: `manual/process-binding.md`, the section on the capabilities of an instance: the `report` command beside `methods` or `service`, with the parameter `described` and the typed record as the result, when it runs, a binding with none, a failure, a nested `report`, and a note that the top-level `capabilities` of the file stay the static values; the examples that map `capabilities` are changed
- *Done when:*
  - the examples of the page are the bindings that the tests of `JX-I17` read
- *Implementation Item Dependencies:* `JX-I17`
- *Evidence:* `manual/process-binding.md`: the section "The capabilities of an instance" describes the `report` entry (beside `methods` or `service`, the form of a method, the parameter `described`, the typed record as the result, when it runs, a binding with none, a failure, a nested `report`, the top-level `capabilities` as the static values), and the `withModel` example is the `HANDLES` binding of `ProcessShimHandleTest` (`JX-I17`, `ex_d15_*`) with `report` entries in place of the mapped method `capabilities`
- *Manual:* `manual/process-binding.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `EX-D20` | `JX-I22` | `ex_d20_*` |
| `EX-D19` | `JX-I20` | `ex_d19_*` |
| `EX-D18` | `JX-I19` | `ex_d18_*` |
| `EX-D15` | `EX-I3` | `ex_d15_*` |
| `EX-D16` | `JX-I18` | `ex_d16_*` |
| `EX-D17` | `JX-I18` | `ex_d17_*` |
| `EX-D1` | `JX-I2` | `ex_d1_*` |
| `EX-D2` | `JX-I3`, `JX-I4` | `ex_d2_*` |
| `EX-D3` | `JX-I3` | `ex_d3_*` |
| `EX-D4` | `JX-I1`, `JX-I6` | `ex_d4_*` |
| `EX-D5` | `JX-I4` | `ex_d5_*` |
| `EX-D6` | `JX-I4` | `ex_d6_*` |
| `EX-D7` | `JX-I5` | `ex_d7_*` |
| `EX-D9` | `JX-I5` | `ex_d9_*` |
| `EX-D8` | `JX-I6` | `ex_d8_*` |
| `EX-D10` | `EX-I2`, `JX-I8` | `ex_d10_*` |
| `EX-D11` | `EX-I2`, `JX-I10` | `ex_d11_*` |
| `EX-D12` | `EX-I2` | none |
| `EX-D23` | `JX-I27` | `ex_d23_*` |
| `EX-D14` | `JX-I15` | `ex_d14_*` |
| `EX-D13` | `JX-I11` | `ex_d13_*` |
| `EX-D21` | `JX-I23` | `ex_d21_*` |
| `EX-D22` | `JX-I23` | `ex_d22_*` |
