# Process Binding

The language-neutral description of how the methods of a contract map to the command line, environment, stdin,
stdout, stderr and exit code of a local executable, and of a `service` that is one process kept for the life of an
instance. It is kept in one file with the descriptor of the component. Every language's process shim reads the same file.

*Depends on:* Contract Schema, HTTP Binding.
*Used by:* nothing.

## Decisions

- **EX-D1** *(approved; settles P-C9 questions 2 and 3)* **A binding only runs a process.**
  A component that is a local executable is one YAML file, `<componentId>.yaml`, that holds the descriptor of the component
  (`ES-D6`) and, under the key `binding`, either `methods` or `service` (`EX-D4`). As in `EH-D1` and `EH-D2`, the
  descriptor and the binding are in one file, and the binding is declarative with no scripting. A command is a list
  of arguments launched directly, never a shell string. The shim only runs the process: it offers no wrappers (docker,
  firejail), since `docker run` in the command list covers the container case. A persistent process with a protocol
  on stdin and stdout is not a binding in this version.

- **EX-D2** *(approved; settles P-C9 questions 4, 5 and 6)* **Defaults of stderr, environment and working directory.**
  1. The `stderr` policy of a method is `ignore` unless the binding sets `error-if-nonempty` or patterns that map to
     declared errors (`ES-D4`).
  2. The child gets a minimal environment plus the entries of `env`, not the host's environment. A binding inherits
     more only through an explicit setting.
  3. When neither the binding's `cwd` nor the instance's `workDir` entry is given, the shim makes a fresh temporary
     directory per call, exposes it as `{tempDir}` and deletes it afterwards. The host's working directory is never
     inherited. A `cwd` that comes from a parameter is allowed only when the binding opts in.

- **EX-D3** *(approved; settles P-C9 question 7)* **How the program is resolved.**
  The binding names the program by a logical name tied to a config entry, and the shim resolves it once at `start`:
  an absolute path in the config entry wins; then a bare name searched in `programSearchPath`; then the host's `PATH`,
  only when the config says `inheritPath: true` (off by default). On Windows the search tries `PATHEXT`, but a `.cmd`
  or `.bat` is refused, so that nothing goes through `cmd.exe`. A program that is not found is a shim failure at
  `start`.

- **EX-D4** *(approved; settles P-C9 questions 8 and 9; modified by JP-D13)* **The service binding and the Service contract.**
  1. A binding with `binding.service` in place of `binding.methods` describes one process that runs for the life of
     the instance. It uses the program resolution, `cwd`, `env` and argument rules of a method.
  2. A component with a service binding implements the `Service` contract, which tengri defines in `tengri-schemas`
     (`JH-D15`). It has one method, `endpoints()`, that returns a map of text to text, and nothing else.
  3. When two components require the same service, the shim keeps one process and counts its users, and stops it when
     the last releases it; `shared: false` in the requirer gives it its own process.
  4. How an HTTP component declares and uses a service (`requires`) is not settled here (`P-C10`).

- **EX-D5** *(approved; settles EX-Q1; modified by EX-D23)* **The command of a method: program, args and groups.**
  This completes `EX-D1` and `EX-D3`. The findings are in `EX-R1`.
  1. `binding.program` is `{name, config}` (`EX-D3`). A method has `args`, a list that does not hold the program, so a
     binding cannot name another executable. An item is a text, or a group `{when: <param>, args: [...]}` or
     `{unless: <param>, args: [...]}`. A group is kept when the parameter is present (for a flag, true) and left out
     whole otherwise.
  2. A placeholder is `{name}` (a parameter), `{config.name}`, `{tempDir}`, or an allocated value: `{callId}` (a call),
     `{instanceId}` and `{port}` (a service). It is substituted inside one item and never splits it. The allocated
     ids use lowercase letters, digits and `-` only.
  3. A placeholder of an optional parameter outside a group is a binding error, found when the shim loads the file;
     the shim skips the file with a logged warning (`JP-D1`).
  4. `env` is a map of names to values with placeholders. A value may come from a parameter; a name may not.
  5. `cwd` is as in `EX-D2`. `timeoutSeconds` and `maxOutputBytes` limit a call; a call that passes either is ended
     with its whole process tree and is a shim failure. `timeoutStop` is an optional command, run with the resolved
     program before the kill, for a program that does not stop with its client (`docker stop`).

- **EX-D6** *(approved; settles EX-Q1; modified by EX-D11)* **The input and the result of a method.**
  This completes `EX-D1`, in the manner of `EH-D3` and `EH-D4`.
  1. `stdin` has an `encoding`: `bytes` or `text` (`param`, sent as it is, text in UTF-8), `json` (`fields` or
     `param`, as in `EH-D3` point 3) or `none` (the default). The shim writes it in a thread of its own and closes the
     stream.
  2. `result` has an `encoding`: `text`, `json` (the whole document, or a dotted `path`), `bytes`, `none` or `file`.
     The output is read only when the exit code is in `ok` (`EX-D7`).
  3. `{encoding: file, path, as}` reads the file that the program wrote, as `bytes`, `text` or `json`. The path is a
     value with placeholders and must resolve inside `{tempDir}` or the `cwd`: a `..` or a link that leaves them is a
     shim failure. The shim reads the file before it deletes `{tempDir}`. A missing file is a shim failure that names
     the path and holds the tail of stderr.
  4. A file reference parameter (`ES-D8`) passes through as a path, and a relative one resolves against `cwd`.

- **EX-D7** *(approved; settles EX-Q1; modified by EX-D10, EX-D18)* **Exit codes and stderr.**
  This completes `EX-D2` point 1 and `P-C9` direction 6.
  1. `exitCodes` has `ok`, a list (`[0]` when absent), and `errors`, a map from an exit code to an error that the
     method declares (`ES-D4`), with stderr as its message.
  2. `stderr` has a `policy`: `ignore` (the default), `error-if-nonempty`, or `patterns`, a list of
     `{match: <regex>, error: <declared error>}`. A regex is a search in stderr, in the portable subset that Java,
     Python and Rust `regex` share. The first match wins.
  3. The order: patterns are checked after a failure (an exit code not in `ok`), and a pattern wins over `errors`;
     `error-if-nonempty` is checked after a success. Neither maps a warning on a success to an error under `ignore`.
  4. A failure that nothing maps (a non-zero exit, a launch failure, a timeout, a missing file) is the shim's own
     failure (`JP-D3`), with the tail of stderr as its message.
  5. `health` is `args` and `ok`, with no result, and a `timeoutSeconds` of 10 by default. It is the check of `EH-D4`
     point 3, run with the resolved program (`EX-D3`).

- **EX-D8** *(approved; settles EX-Q1; modified by EX-D21)* **The launch, readiness, stop and exports of a service.**
  This completes `EX-D4`. `binding.service` has:
  1. `launch`, with `args`, `env` and `cwd` as in `EX-D5`.
  2. `ready`: exactly one of `health` (a command and `ok`), `tcp` (`{port}`, a connection to `127.0.0.1` is accepted),
     `http` (`{url, ok}`, plain HTTP, `200` when `ok` is absent) or `stdout` (`{pattern}`, a line of stdout or stderr
     matches), with `timeoutSeconds` (60) and `intervalMillis` (250). A check that times out, or a process that exits
     first, fails `start` with the tail of stdout and stderr (`EO-D14` point 7).
  3. `stop`, an optional command run with the resolved program, then a wait of `graceSeconds` (10), then a graceful
     and then a forced end of the process tree. With no `stop`, it goes straight to the tree.
  4. `exports`, a map of text to text with placeholders: what `endpoints()` returns. `ports`, an optional list of
     names, gives `{port.<name>}`, and `{port}` is the first.
  5. `restartPolicy`: `never` (the default) or `on-failure`. A process that exits while the instance runs fails the
     next call with the tail of its output. A JVM shutdown hook ends the services that the shim started.

- **EX-D9** *(approved; modified by EX-D13, EX-D23)* **The error of `error-if-nonempty` and the regex subset.**
  This completes `EX-D7` points 2 and 3.
  1. A `stderr` of policy `error-if-nonempty` has `error`, the declared error (`ES-D4`) that a non-empty stderr after
     a success (an exit code in `ok`) raises, with stderr as its message. The `error` is required for this policy, and
     a file without it is skipped with a logged warning. The key is not allowed with another policy.
  2. A `match` that is not a valid regex, or that uses a look-behind, a back-reference, an atomic group or a
     possessive quantifier (what Java, Python and Rust `regex` do not share), skips the file with a logged warning.

- **EX-D10** *(approved; modifies EX-D7; modified by EX-D18)* **The error of an exit code has a message and may name a family.**
  This completes `EX-D7` points 1 and 2 and `EX-D9` point 1, with `ES-D16` and `ES-D17` (`P-C13` requests 2 and 9):
  1. An entry of `exitCodes.errors` is a bare error name or an object `{error: Name, message: path}`, where `path` is a
     dotted path into JSON on stderr. A pattern of `stderr` may have the same `message` key.
  2. The message of the error is stderr as text. With a `message` path it is the text at that path. When a path is named
     and does not lead to text (stderr is not JSON, or the path is missing), the message is the declared one. The raw
     stderr stays available to the shim as the cause of the error.
  3. The fields of the error are read from JSON on stderr by name, when it is JSON, and are absent or zero otherwise.
  4. The error is one that the method declares, which includes any member of the family of a listed error (`ES-D16`).

- **EX-D11** *(approved; modifies EX-D6; modified by EX-D12, EX-D14, EX-D20; revised 2026-12-30)* **A method may return an instance as a handle.**
  This completes `EX-D6` point 2, for a method whose result is a component (`ES-D20`, `P-C13` request 6):
  1. The `result` has `encoding: handle`. The handle is the trimmed stdout text, or the text at a dotted `path` into JSON
     on stdout.
  2. The `result` has a nested `methods`, the methods of the child, keyed by the schema names of the methods
     (`ES-D19`). A child does not reuse the methods of its parent. `{handle}` is a placeholder in the `args`, the `env`
     and the `stdin` of those methods.
  3. The nested binding may have `release`, a command that frees the handle when the child stops.
  4. A program that gives the same handle twice gets two instances (`EO-D36` point 3), and keeps the thing alive until both are
     released.

- **EX-D12** *(approved; modifies EX-D11; settles EX-Q2)* **Where the nested binding of a returned instance sits.**
  1. The nested binding is part of the `result` of the method, with `encoding: handle`: the nested `methods` and the
     optional `release` of `EX-D11` sit in the `result`, beside `encoding` and `path`, and not in the method.
  2. A `service` binding (`EX-D8`) maps no methods, so it has no handle and returns no component. A component that a service
     component gives is served by the shim that uses the service (`EH-D8`).

- **EX-D13** *(approved; modifies EX-D9; settles EX-Q3)* **error-if-nonempty may name a message path.**
  A `stderr` of policy `error-if-nonempty` may have a `message`, a dotted path into JSON on stderr, as an entry of
  `errors` and a pattern of `stderr` have (`EX-D10` points 1 and 2). With it, the message of the error is the text at
  that path. With no `message`, or when the path does not lead to text (stderr is not JSON, or the path is missing), the
  message is as before: stderr (`EX-D9` point 1) for no `message`, and the declared message for a path that fails. The
  key is not allowed with another policy, as `error` is not (`EX-D9` point 1).

- **EX-D14** *(approved; modifies EX-D11; settles JP-Q3; modified by EX-D23)* **A method with a parameter named handle is refused.**
  `{handle}` always stands for the handle in the nested binding (`EX-D11` point 2). A method of the nested binding whose
  method in the contract has a parameter named `handle` makes the file be skipped with a logged warning, so that no
  value is shadowed (`P-C16`, as `EH-D9` point 2 does for the HTTP binding).

- **EX-D15** *(approved; modifies JX-D11; modified by EX-D16, EX-D17; revised 2026-12-30)* **A binding may have a report entry.**
  This is the process side of `EO-D33` (`P-C28`), in place of a method `capabilities` in `methods`:
  1. The key `binding` may have `report`, beside `methods` or `service` and not in them: one command in the form of a
     method (`EX-D5`, `EX-D6`), with the parameter `described`, the typed record of the described values (`ES-D28`),
     and the typed record as its result. The top-level `capabilities` of the file stay the static values of the
     descriptor.
  2. The shim runs it after `start` (before it returns), `restart` and `reconfigure`, and after the start of a child.
     A binding with no `report` gives no answer, and the described values stand. A failed command, or an answer that
     does not fit the record, fails the call (`EO-D30`).
  3. A nested binding of a returned instance (`EX-D11`) may have its own `report`, which is asked with its own described
     values (`EO-D36` point 4).

- **EX-D16** *(approved; modifies EX-D15; modified by EX-D23)* **A service binding has no working report in this version.**
  The user decided this during `P-C28`. A service has nothing specific to a kind of program, so how it reports values
  that it only learns at run time needs a design of its own (`P-C29`). Until then:
  1. The shim gives the described values back unchanged for a service binding, and does not run a `report` command
     for it. EX-D15 point 1 stands for the other bindings, and its words `or service` no longer hold.
  2. A `report` beside `service` is ignored with a logged warning, not refused: the file loads, nothing in it is
     checked, and no start fails because of it.

- **EX-D17** *(approved; modifies EX-D15)* **A nested report sits in the result, beside the nested methods.**
  The `report` of a nested binding of a returned instance (`EX-D15` point 3) sits in the `result` of the method that
  returns the handle, beside `encoding`, `methods` and `release` (`EX-D12` point 1), and not in the `binding` of the
  file. The user approved the place that `JX-I17` already uses, during `P-C28`.

- **EX-D18** *(approved; modifies EX-D7, EX-D10; modified by EX-D19)* **An error in a binding is named as in the contract.**
  This completes `EX-D7` point 1 and `EX-D10` point 1 with `ES-D29` and `ES-D30` (`P-C21`). A name in `exitCodes.errors`
  or in a pattern of `stderr` is written as the schema of the contract writes it: bare for an error that the contract
  declares or imports with a list, and `Contract.Name` for another error of an imported contract. The `contractId` of the
  file is the full id of the contract (`ES-D30`). The shim resolves the name against the contract and not against the file.

- **EX-D19** *(approved; modifies EX-D18)* **An unlisted imported error is named by its full id.**
  This is the same rule as `EH-D12` for `exitCodes.errors` and for a pattern of `stderr` (`P-C33`):
  1. A bare name is an error that the contract declares or imports with a list, as in `EX-D18`.
  2. Any other error of an imported contract is written by its full id (`ES-D30`), and the shim finds its class from
     the id. `Contract.Name` is not read.

- **EX-D20** *(approved; modifies EX-D11)* **`{instanceId}` in a handle command is the id of the handle instance.**
  This completes `EX-D11` (`P-C34`). In the nested `methods` and the `release` of a handle, `{instanceId}` is the
  `instanceId` of the instance that the shim made for that handle (`EO-D36` point 3), and not the id of the instance
  whose method returned the handle. `{handle}` stays the handle (`EX-D11` point 2).

- **EX-D21** *(approved; modifies EX-D8; modified by EX-D23)* **A service finds run-time values with a discovery command.**
  This settles `P-C29`. A service may know a value only when it runs (a port that the program chooses, an address):
  1. `binding.service` may have `discover`, a command of the resolved program (`EX-D3`) that the shim runs after the
     `ready` check passes and before `start` returns. It gives named values that `exports` uses as placeholders.
     It is generic: nothing in it belongs to one kind of program (`docker port <name>` is one use of it).
  2. The values are shown only through `endpoints()` (`EX-D4` point 2). They are not capabilities: the `Service`
     contract declares none, so a service has no typed record to report into (`ES-D28`). Whether a service may show
     such a value as a capability is left for a later change, if a case for filtering on it appears.
  3. `EX-D16` stands: a `report` beside `service` is still ignored with a logged warning.

- **EX-D22** *(approved; modified by EX-D23)* **The form of the discovery command.**
  This is the format that `EX-D21` leaves open:
  1. `discover` has `args`, `env` and `cwd` as in `EX-D5`, a `timeoutSeconds` (10) and `values`, a map from a name to
     either `{match: <regex>}` (the first capture group of the first match in stdout, in the portable subset of
     `EX-D9` point 2) or `{path: <dotted path>}` (into JSON on stdout).
  2. A value is the placeholder `{found.<name>}`, allowed in `exports` only. `discover` itself may use `{port}`,
     `{instanceId}` and `{config.name}`. A `{found.<name>}` anywhere else, or a name that `values` lacks, makes the shim
     skip the file with a logged warning, as in `EX-D5` point 3.
  3. A non-zero exit, a timeout, or a value that does not match fails `start` with the tail of stdout and stderr, as a
     failed `ready` does (`EX-D8` point 2).
  4. The shim runs it again after each launch, including a restart after a failure (`EX-D8` point 5), and
     `endpoints()` gives the values of the last run. A value that changes while the process runs is not seen.

- **EX-D23** *(approved; modifies EX-D5, EX-D9, EX-D14, EX-D16, EX-D21, EX-D22)* **A broken process binding file is a failing candidate.**
  This replaces the skips and the ignore with a logged warning of these decisions, as `EO-D47` says (`P-C36`):
  1. These make a file a broken component file: a placeholder of an optional parameter outside a group (`EX-D5` point 3),
     `error-if-nonempty` without `error` and a `match` that is not portable (`EX-D9`), a nested method with a
     parameter named `handle` (`EX-D14`), and a `{found.<name>}` outside `exports` or a name that `values` lacks
     (`EX-D22` point 2). The reason names the method or the key.
  2. A `report` beside `service` is refused the same way, and the reason names the key. This replaces `EX-D16` point 2
     and `EX-D21` point 3: the choice to ignore it did not outlast `P-C29`.
  3. A shim that reads the file keeps a broken file with a component id and a contract id as a failing candidate, and
     raises on `discover` for one with neither (`EO-D47` points 1 and 2).

## Questions

- **EX-Q1** *(done; by EX-D5, EX-D6, EX-D7, EX-D8)* **The details of the binding format.**
  How is a group of arguments left out for an absent optional parameter, and how are the `file` result, the stderr
  patterns, and the `ready` checks and `exports` of a service written? It needs the worked examples of `EX-R1`.

- **EX-Q2** *(done; by EX-D12)* **Where the nested binding of a returned instance sits.**
  `EX-D11` does not say where the nested binding of a method that returns an instance sits. `JX-I10` put it under
  `result`, with `methods` and `release` beside `encoding` and `path`, and documented it in
  `manual/process-binding.md`. Should `EX-D11` state that, or is another place wanted? A service binding has no handle
  support; is that intended?

- **EX-Q3** *(done; by EX-D13)* **The message of an error-if-nonempty stderr.**
  A stderr rule `error-if-nonempty` takes no message key, because `EX-D10` names only `errors` entries and patterns.
  Should it take a message, or use the text of stderr? Found during `JX-I8` (`P-C13`).

## Research

- **EX-R1** *(done; findings research/EX-R1-worked-examples.md)* **Worked examples of the binding details.**
  Write worked examples for a Python script, a `docker run`, and a docker image that exposes a web server as a
  service, to fix how a group of arguments is left out for an absent optional parameter, the `file` result, the
  stderr patterns, and the `ready` checks and `exports` of a service.
