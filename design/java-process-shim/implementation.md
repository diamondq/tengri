# Process Shim: implementation

*Subsystem `JX` (Process Shim). Design: `design.md`. Implementation item IDs are `JX-I<n>`.*

*Status:* done

## Items

### JX-I1 The Service contract in tengri-schemas

Summary: JX-I1 Status: done Blocked By: Desc: The `Service` contract, with its one method `endpoints()` that returns a map of text to text, as a YAML schema in `tengri-schemas`.

- *Covers:* `EX-D4`
- *Deliverables:*
  - Code: `Service.yaml` in `tengri-schemas/src/main/resources/schemas`, with the contract `Service` and the method `endpoints` that returns a map of text to text, and no other method
  - Unit tests: the schema generator reads it from the class path and generates a Java interface that compiles (`ex_d4_*`)
- *Done when:*
  - the schema generator generates the `Service` contract from the file of `tengri-schemas`
- *Implementation Item Dependencies:* `JH-I21`
- *Builds On:* `JH-D15`
- *Evidence:* `Service.yaml` in `tengri-schemas/src/main/resources/schemas` (contract `Service`, method `endpoints` with no parameters that returns `{text: text}`, no types, errors or capabilities); `FirstVersionProofTest` (`ex_d4_*`, 2 tests: the schema has the one method, and the generated Java compiles) and `SchemasModuleTest` passed with `./mvnw.cmd -q install`
- *Manual:* none: the contract is written up by `EX-I1`

### JX-I2 The module, the component files, the folders and discovery

Summary: JX-I2 Status: done Blocked By: Desc: The new module `tengri-java-shim-process` with `ProcessShim`, configured with the list of folders, that discovers and describes the components of the `<componentId>.yaml` files.

- *Covers:* `EX-D1`, `JX-D1`, `JX-D5`
- *Deliverables:*
  - Code: the module `java/shims/tengri-java-shim-process` (added to the reactor and the bom, with the profile markers `type-java-21` and `junit5`), `ProcessShim` with a public constructor without parameters, the `folders` entry, the reading of the descriptor, the `methods` or `service` key of the binding, `discover` with its seed, and `describe`
  - Unit tests: the `folders` entry and `ConfigInvalid`, several files in several folders, a malformed file, a file with neither `methods` nor `service`, two files with one id, and a scan with a seed, a stale seed, and a changed, a removed and an added file (`jx_d1_*`, `jx_d5_*`, `ex_d1_*`)
- *Done when:*
  - a host given a folder of component files finds their components through `discover`, with their capability values
- *Implementation Item Dependencies:* `JH-I19`, `JH-I21`
- *Builds On:* `P-C9`, `JP-I1`
- *Evidence:* `ProcessShim` (a `JavaShim`, public constructor without parameters) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`, with the module in the reactor and the bom; `ProcessShimTest` (`jx_d1_*`, `jx_d5_*`, `ex_d1_*`, 26 tests) passed with `./mvnw.cmd -q install`; the `folders` text is one folder on each line, a file is a component when its `binding` holds a `methods` map or a `service` map and not both (a file with both is skipped with a logged warning, `JX-D5`), `describe` returns no config entries and `start`, `stop`, `restart` and `reconfigure` throw `UnsupportedOperationException` until `JX-I3`
- *Manual:* none: the component file is written up by `EX-I1`

### JX-I3 The instances, the config entries and the program

Summary: JX-I3 Status: done Blocked By: Desc: The instances of `ProcessShim`: the config entries of a component, the resolution of the program, `start` with its health check, and `stop`, `restart`, `reconfigure` and `running`.

- *Covers:* `EX-D2`, `EX-D3`, `JX-D2`
- *Deliverables:*
  - Code: `describe` returning the entries of `JX-D2` and their defaults and secrets, the resolution of the program in the order of `EX-D3` (absolute path, `programSearchPath`, `PATH` with `inheritPath`, `PATHEXT` on Windows, a `.cmd` or `.bat` refused), `start` with the `health` command, and the table of instances with the capability values of an instance (`EO-D17`)
  - Unit tests: each step of the resolution and its order, a program not found, a `.cmd` refused (on Windows), the entries and their secrets, `start` that succeeds and fails by the health command, two instances of one component, `restart` and a failed `reconfigure` (`ex_d3_*`, `jx_d2_*`)
- *Done when:*
  - a host starts an instance of a component with the JDK `java` as its program, and a wrong program path fails the start with `ConfigInvalid`
- *Implementation Item Dependencies:* `JX-I2`
- *Builds On:* `EX-D7`
- *Evidence:* `ProgramResolver`, `CommandRunner` and the instance table of `ProcessShim` in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProgramResolverTest` (`ex_d3_*`, 12 tests) and `ProcessShimInstanceTest` (`jx_d2_*`, `ex_d3_*`, `ex_d2_*`, 29 tests, with the JDK `java` as the program) passed with `./mvnw.cmd -q install`; `describe` returns the program entry (named by `program.config`), `workDir`, `programSearchPath`, `inheritPath` and each `{config.name}` of the binding, secret when used only in `env`, with the `defaults` of the file; `start` resolves the program, runs `binding.health` (`args`, `ok` of `[0]` by default, `timeoutSeconds` of 10) with a minimal environment in the `workDir` or a fresh temporary directory, and a failed health command is `ComponentFailed`; a `.cmd` or `.bat` is refused on Windows only; `resolve` of a known instance throws `UnsupportedOperationException` until `JX-I4`
- *Manual:* none: the config entries are written up by `EX-I1`

### JX-I4 The calls of a method: arguments, environment, stdin and result

Summary: JX-I4 Status: done Blocked By: Desc: The call of a method: the `args` with their groups and placeholders, `env`, `cwd`, `stdin` and the `result`, the proxy that `resolve` returns, the limits and the adapter class.

- *Covers:* `EX-D2`, `EX-D5`, `EX-D6`, `JX-D3`, `JX-D6`
- *Deliverables:*
  - Code: the reading of the `methods` of a binding, the placeholders and the `when` and `unless` groups, the load-time error for an optional placeholder outside a group, `env`, the working directory (`workDir`, the binding's `cwd`, or a temporary directory deleted afterwards), `stdin` in its own thread, the result encodings including `file` kept inside `{tempDir}` or `cwd`, `timeoutSeconds` and `maxOutputBytes` with the kill of the process tree and `timeoutStop`, the proxy of `resolve` and the `adapter` class
  - Unit tests against a test helper program run by the JDK `java`: each argument form and group, a parameter holding spaces, quotes and `--` that stays one argument, the minimal environment and `env`, each `cwd` source and the deleted temporary directory, each stdin and result encoding, a `file` result and a path that leaves `{tempDir}`, a timeout that kills a child process too, and the output limit (`ex_d2_*`, `ex_d5_*`, `ex_d6_*`, `jx_d3_*`, `jx_d6_*`)
- *Done when:*
  - a host calls a method of a test contract through the shim, and the helper program receives the arguments, environment and stdin that the binding describes and the host gets the result
- *Implementation Item Dependencies:* `JX-I3`
- *Evidence:* `ProcessProxy` (the call of a method), `BindingCheck` (the checks of the `methods` when the file is loaded), `ProcessShimFailureException`, `CommandRunner.execute`, and `Json` and `Values` (as in the HTTP shim) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`, with `resolve` of `ProcessShim` giving the `Proxy` of the `javaInterface` of the file or its `adapter` class (the keys of `JP-D7`); `ProcessShimCallTest` (`ex_d2_*`, `ex_d5_*`, `ex_d6_*`, `jx_d3_*`, `jx_d6_*`, 45 tests, with the JDK `java` running `ToolHelper`) passed with `./mvnw.cmd -q install`; the load-time check knows an optional parameter from a boxed Java type (`Long`, `Double`, `Boolean`) and from a `when` or `unless` that names it, so an optional text used outside a group is found at the call as `TengriInvalidCallException`; a method with `cwdFromParameter: true` (`JX-D6`) may take its `cwd` from a parameter, checked like any placeholder at load time (a boolean only; an optional parameter outside a group is a load-time error), and a relative, missing or absent `cwd` value is a shim failure or `TengriInvalidCallException` as for any `cwd`; without the key a `cwd` that names a parameter skips the file with a warning; the binding `cwd` wins over the `workDir` entry; `maxOutputBytes` counts stdout and stderr together; a non-`ok` exit code is a `ProcessShimFailureException` with the exit code and the tail of stderr, and the mapping of `exitCodes.errors` and `stderr` is `JX-I5`; on Windows an argument that is empty or holds a quote, a space or a tab is quoted by the rules of the C runtime
- *Manual:* none: the binding is written up by `EX-I1`

### JX-I5 The failures: exit codes and stderr

Summary: JX-I5 Status: done Blocked By: Desc: The exit codes and the stderr of a call mapped to declared errors, and the failures of the shim itself.

- *Covers:* `EX-D7`, `EX-D9`, `JX-D3`, `JX-D7`
- *Deliverables:*
  - Code: `exitCodes` (`ok`, `errors`), the `stderr` policies `ignore`, `error-if-nonempty` and `patterns` in the order of `EX-D7` point 3, the portable regex check, `ProcessShimFailure` for what nothing maps, and the `health` timeout
  - Unit tests: a mapped exit code, an unmapped one, each stderr policy, a pattern that wins over an exit code, a warning on a success under `ignore`, a launch failure, a timeout and a missing `file`, with the tail of stderr in the message (`ex_d7_*`)
- *Done when:*
  - a helper program that exits with a mapped code, or prints a mapped message, gives the host the declared error, and any other failure is a `ProcessShimFailure`
- *Implementation Item Dependencies:* `JX-I4`
- *Evidence:* `ProcessProxy` (the order of `EX-D7` point 3 and `declared`, the declared error of `JX-D7`), `BindingCheck` (`exitCodes.errors`, `stderr` and `portablePattern`, the regex subset of `EX-D9`), `CommandRunner.Output` (the whole stderr for the policies) and `ProcessShimFailureException` in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessShimErrorTest` (`ex_d7_*`, `ex_d9_*`, `jx_d7_*`, 21 tests, with the JDK `java` running `ToolHelper`) passed with `./mvnw.cmd -q install`; a pattern is a search in the whole stderr and wins over `exitCodes.errors` after a failure, `error-if-nonempty` is checked only after a success, and under `ignore` a warning on a success is only logged at FINE; a file with a bad `stderr` or `exitCodes.errors` is skipped with a warning when it is loaded; the `health` timeout of 10 seconds was made in `JX-I3`
- *Manual:* none: the failures are written up by `EX-I1`

### JX-I6 The services

Summary: JX-I6 Status: done Blocked By: Desc: The `service` binding in the Java shim: launch, ready, stop, exports, the shared process counted by its users, the output ring buffer, the restart policy and the shutdown hook.

- *Covers:* `EX-D4`, `EX-D8`, `JX-D4`, `JX-D8`
- *Deliverables:*
  - Code: `launch` with `{port}`, `{port.<name>}` and `{instanceId}`, the four `ready` checks, `stop` with the grace period and the end of the process tree, `exports` returned by `endpoints()`, the counted shared process and `shared: false`, the ring buffer of 200 lines, `restartPolicy` and the shutdown hook
  - Unit tests with a small HTTP server run as a child process by the JDK `java`: each `ready` check, a `ready` that times out and a process that exits first (with the tail of its output), `endpoints()`, a stop that ends the process tree, two users of one process and the last release, `shared: false`, a process that dies while the instance runs, `on-failure` and the shutdown hook (`ex_d4_*`, `ex_d8_*`, `jx_d4_*`)
- *Done when:*
  - a service component starts a child web server, `endpoints()` gives its `baseUrl`, and `stop` ends it and every process under it
- *Implementation Item Dependencies:* `JX-I1`, `JX-I5`
- *Builds On:* `P-C10`
- *Evidence:* `ServiceProcess` (launch, the four `ready` checks, `stop`, the ring buffer of 200 lines, the restart by `restartPolicy`, the end of the process tree by `ProcessHandle.descendants()`), `ServiceProxy` (`endpoints()` returns the `exports` with their placeholders filled), `BindingCheck.checkService` (the checks of `launch`, `ready`, `stop`, `exports`, `ports` and `restartPolicy` when the file is loaded) and, in `ProcessShim`, the `shared` config entry, the table of processes counted by their users, `restart` and `reconfigure` of `JX-D8` point 1 and the shutdown hook, in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessShimServiceTest` (`ex_d4_*`, `ex_d8_*`, `jx_d4_*`, `jx_d8_*`, 39 tests, with a small HTTP server that the JDK `java` runs as `ToolHelper` mode `serve`) passed with `./mvnw.cmd -q install`; the layout is that of `EX-R1` example 3: `ready` holds one of `health` (`{args, ok}`), `tcp` (`{port}`), `http` (`{url, ok}`, plain `http://` only) and `stdout` (`{pattern}`) with `timeoutSeconds` and `intervalMillis`, and `stop` is `{args, graceSeconds}`; a `service` with no `ready` is started without a wait; the key of a shared process is the component id and its effective config (`shared` apart); `{instanceId}` of a shared process is that of the first instance; with `on-failure` a process that exited with a non-zero code is launched again (new ports) at the next `endpoints()` call, and one that exited with zero or has `never` fails the call with the tail of its output
- *Manual:* none: the service binding is written up by `EX-I1`

### JX-I7 Optional, enum keys, any and overloads in the process shim

Summary: JX-I7 Status: done Blocked By: Desc: `Values` and `ProcessProxy` of the process shim handle `Optional<T>`, a map keyed by an enum, an `any` envelope and the schema name of a method.

- *Covers:* `JX-D9`
- *Deliverables:*
  - Code: in the `Values` of the process shim (its own copy, beside `Json`), an empty `Optional` written as absent and an absent value read as an empty `Optional` where the declared type is `Optional<T>`, an enum map key by name with `TengriInvalidCallException` for an unknown name, and the `any` envelope through `TengriAny`; in `ProcessProxy`, `ServiceProxy` and `BindingCheck`, the binding found by the schema name of `@ContractMethod` and by the Java name when there is none
  - Unit tests: a host in each mode against a component in the other, each form above, an unknown enum key, an `any` of each class, and two overloads with their own commands (`jx_d9_*`)
  - Manual: none: the binding page is updated by `EX-I2`
- *Done when:*
  - a call between a host generated with `optional` and a program generated without it gives the same results as two in one mode
- *Implementation Item Dependencies:* `JH-I34`, `JH-I37`, `JH-I38`, `JH-I40`
- *Evidence:* `Values` (its own copy: `toJson` and `fromJson` by the declared type, the any envelope through `TengriAny`, the records and enums of the contract taken from its package and its nested classes), `ProcessProxy` (the binding found by `@ContractMethod` through `BindingCheck.schemaName`, an `Optional<T>` parameter given as its value or absent, an `Optional<T>` result), `ServiceProxy` and `BindingCheck` (the parameters of an overload by its schema name, an `Optional` parameter counted as optional) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessShimValuesTest` (`jx_d9_*`, 13 tests, with `OptionalApi` and `NullableApi` as the two modes against the `cat` and `args` modes of `ToolHelper`) passed with `./mvnw.cmd -q install`; bytes and a file reference in an `any` are refused with `TengriInvalidCallException`, because JSON carries neither
- *Manual:* none: the binding page is updated by `EX-I2`

### JX-I8 Errors with a message, a cause and a family in the process shim

Summary: JX-I8 Status: done Blocked By: Desc: `ProcessProxy` makes a declared error from an exit code or a stderr pattern with the message of stderr or of the `message` path, the failure as the cause, and any member of the family of a listed error.

- *Covers:* `EX-D10`, `JX-D10`
- *Deliverables:*
  - Code: the entry of `exitCodes.errors` as a bare name or as `{error, message}`, and the same `message` key in a `stderr` pattern, in the binding check and in `ProcessProxy`; the constructor whose last parameter is a `Throwable` (no longer "exactly one public constructor"), with the fields read from JSON on stderr, the message and the failure as the cause; a message path that does not lead to text giving the declared message; a subclass of a listed error accepted
  - Unit tests: a bare name, an object with a path, a path that is missing, stderr that is not JSON, a pattern with a message, a subclass of a listed error, an error that cannot be made (`ex_d10_*`, `jx_d10_*`)
  - Manual: none: the binding page is updated by `EX-I2`
- *Done when:*
  - a program that writes `{"detail": "The clip is silent"}` to stderr with an exit code mapped with `message: detail` raises the error whose `getMessage()` is that sentence
- *Implementation Item Dependencies:* `JH-I36`
- *Evidence:* `ProcessProxy` (`declared`, which picks the public constructor whose last two parameters are a `String` and a `Throwable`, reads the fields from JSON on stderr, and passes the message and the `ProcessShimFailureException` cause; `textAt` for the dotted message path; the `errors` entry and the pattern read as a bare name or `{error, message}`) and `BindingCheck` (`declaredEntry`, `messagePath`) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; the `ex_d10_*` and `jx_d10_*` tests of `ProcessShimErrorTest` (with the test errors `BadInputException`, `DetailedException`, `SubDetailedException` and `OldStyleException`) passed with `./mvnw.cmd -q install`; with no `message` path the message is now stderr, so the earlier test that expected the declared message changed; `error-if-nonempty` keeps a plain `error` name and takes no `message` (`EX-D10` names only `errors` and patterns)
- *Manual:* none: the binding page is updated by `EX-I2`

### JX-I9 The process shim asks an instance for its capabilities

Summary: JX-I9 Status: done Blocked By: Desc: After `start`, `restart` and `reconfigure`, the shim runs the `capabilities` method of the binding and stores the answer in the values of the instance.

- *Covers:* `EO-D23`, `JX-D11`
- *Deliverables:*
  - Code: the run of the mapped `capabilities` method with the described values before `start` returns and after `restart` and `reconfigure`, the answer converted with `toValues()`, replacing the whole set, and no answer when the binding leaves the method unmapped or the answer is absent
  - Unit tests: an answer that replaces the values, an unmapped method, an absent answer, `reconfigure` giving a new answer, and `find` seeing the answer (`eo_d23_*`, `jx_d11_*`)
  - Manual: none: the binding page is updated by `EX-I2`
- *Done when:*
  - a process component of a contract with `instanceCapabilities` that answers shows its own values in `running()`
- *Implementation Item Dependencies:* `JH-I41`, `JH-I43`, `JX-I7`
- *Evidence:* `askCapabilities` of `ProcessShim` in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/` (called in `start` before the instance is kept, and after `restart` and `reconfigure`; it sets the values to the described ones, then an answer replaces them); `ProcessShimCapabilitiesTest` with `CapApi` and the `capture` mode of `ToolHelper` (`eo_d23_*`, `jx_d11_*`, 6 tests) passed with `./mvnw.cmd -q install`; `find` is the host's filter over `running()`, which is tested in `ProviderRecheckTest`, so the shim tests check `running()`; a `capabilities` run that fails makes `start` fail with `ComponentFailed`, ends the process of a service it acquired and keeps no instance; a service component has no `methods` binding, so it gives no answer
- *Manual:* none: the binding page is updated by `EX-I2`

### JX-I10 A returned instance as a handle in the process shim

Summary: JX-I10 Status: done Blocked By: Desc: The process shim reads a handle from the result of a method, makes a child instance whose methods run the nested commands, and runs the `release` command when it stops.

- *Covers:* `EX-D11`, `EO-D35`, `JX-D11`
- *Deliverables:*
  - Code: the result `encoding: handle` (trimmed stdout, or a `path` into JSON on stdout); the nested `methods` of the child with the placeholder `{handle}` in `args`, `env` and `stdin`, in the binding check as well; the child registered with `parentInstanceId`; the `release` command at the stop of a child and of its parent; `NotRestartable` for `restart` and `reconfigure` of a child; the run of `capabilities` for a child
  - Unit tests: a handle read from stdout and from JSON, the child's commands carrying it, `release` at the stop of the child and of the parent, a second run that gives the same handle (two children), a binding with no nested `methods`, and `NotRestartable` (`ex_d11_*`, `eo_d35_*`, `jx_d11_*`)
  - Manual: none: the binding page is updated by `EX-I2`
- *Done when:*
  - a `withModel` served by a program returns an engine whose commands carry the model's handle and that is released on stop
- *Implementation Item Dependencies:* `JH-I44`, `JX-I7`, `JX-I9`
- *Evidence:* `ProcessProxy` (the result `handle`: the trimmed stdout, or the text at a dotted `path` into the JSON on stdout; the nested `methods` and the `release` command are keys of the `result`, beside `encoding`; `{handle}` is a parameter of every command of the child, in `args`, `env`, `stdin` and `cwd`; the child is a proxy of the same contract that is also `AutoCloseable` and runs `release` once on close, with a time limit of ten seconds when the command gives none, a failed release only logged), `BindingCheck` (the encoding `handle`, the nested `methods` checked against the parameters of the same method of the contract plus `handle`, nested to any depth, and the `release` checked with `handle` as its only parameter; `methods` or `release` on another encoding is an error) and `ProcessShim` (an `InstanceChildren` for `wrap`, `running`, `resolve`, `stop`, `requireRestartable` and `closeAll`; the instance wrapped for a contract marked `@ReturnsInstance`; `ask`, shared by the instance and the child, with the values of the parent as the described ones; a child whose `capabilities` run fails is released and not kept; the shim is now `TengriAware` and `AutoCloseable`) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessShimHandleTest` with `HandleApi` (`ex_d11_*`, `eo_d35_*`, `jx_d11_*`, 17 tests, against the `args`, `capture`, `cat`, `env` and `json` modes of `ToolHelper`) passed with `./mvnw.cmd -q install`; a method of a contract that is not marked `@ReturnsInstance`, or that does not return the contract itself or an `Optional` of it, fails with `TengriException` on a `handle` result; an empty handle is an empty `Optional` or a `ProcessShimFailureException`
- *Manual:* none: the binding page is updated by `EX-I2`

### JX-I11 A message path for error-if-nonempty in the process shim

Summary: JX-I11 Status: done Blocked By: Desc: A `stderr` of policy `error-if-nonempty` may have a `message` path, which the binding check accepts and the proxy uses for the message of the error.

- *Covers:* `EX-D13`
- *Deliverables:*
  - Code: in `BindingCheck`, the key `message` of `stderr` allowed with the policy `error-if-nonempty` and checked as a dotted path, and still refused with another policy; in `ProcessProxy`, the path passed to the declared error of an `error-if-nonempty`
  - Unit tests: a JSON stderr after a success gives the text at the path as the message, a stderr that is not JSON or a path that is missing gives the declared message, no `message` gives stderr as before, an invalid path or a `message` with another policy skips the file (`ex_d13_*`)
  - Manual: `manual/process-binding.md`, where the policy `error-if-nonempty` and the section "The errors of a method" say that it takes only `error`
- *Done when:*
  - a program that exits 0 and writes JSON to stderr raises the declared error with the text at the `message` path
- *Implementation Item Dependencies:* `JX-I8`
- *Evidence:* `BindingCheck` (`checkStderr`: the `message` of an `error-if-nonempty` checked as a dotted path, refused with another policy) and `ProcessProxy` (the path passed to `declared` for an `error-if-nonempty`) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessShimErrorTest` (`ex_d13_*`, 4 tests) passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### JX-I12 A restart or reconfigure of the process shim stops the children

Summary: JX-I12 Status: done Blocked By: Desc: A successful `restart` or `reconfigure` of an instance stops its children first, running their `release` commands, and a failed one leaves them running.

- *Covers:* `EO-D35`
- *Deliverables:*
  - Code: in `ProcessShim`, `restart` and `reconfigure` stop the children of the instance (deepest first, each with its `release` command) once the new binding state is made and its capabilities are asked, before it serves a call; a failure keeps the old state, its config and its children
  - Unit tests: the children of a restarted and of a reconfigured parent are stopped and released and a call on one raises the error of a gone instance, a failed reconfigure leaves the children running, and the parent can make a new child afterwards (`eo_d35_*`)
  - Manual: `manual/process-binding.md`, the section "A method that returns an instance"
- *Done when:*
  - a restart of a process parent runs the `release` of the child that its `withModel` returned
- *Implementation Item Dependencies:* `JX-I10`
- *Evidence:* `restart` and `reconfigure` of `ProcessShim` call `stopChildren` (`InstanceChildren.stopChildrenOf`) after `askCapabilities` has succeeded, so a failure before it keeps the children; `ProcessShimHandleTest` (`eo_d35_*`: restart stops and releases the children deepest first, reconfigure stops them, a failed reconfigure and a restart whose capabilities call fails leave them running, and the parent makes a new child afterwards) and the section "A method that returns an instance" of `manual/process-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### JX-I13 A failed capabilities call rolls back a restart or a reconfigure of the process shim

Summary: JX-I13 Status: done Blocked By: Desc: When the `capabilities` call fails after a `restart` or a `reconfigure`, the process shim keeps the old config, state and capability values and raises `ComponentFailed`.

- *Covers:* `EO-D30`
- *Deliverables:*
  - Code: in `ProcessShim`, `restart` and `reconfigure` ask for the capabilities before the new config and, for a service, the new process replace the old ones, or put the old ones back when the call fails and stop what the call started; `start` keeps failing with `ComponentFailed` and releasing the instance
  - Unit tests: a failing `capabilities` at `start`, at `restart` and at `reconfigure` raises `ComponentFailed`; after a failed `restart` or `reconfigure` the instance still has its old config and capability values and still answers calls, also for a service binding; an answer that does not fit the typed record is the same failure (`eo_d30_*`)
  - Manual: `manual/process-binding.md`, where it describes `capabilities`
- *Done when:*
  - a `reconfigure` whose `capabilities` call fails leaves the instance on its old config
- *Implementation Item Dependencies:* `JX-I9`
- *Evidence:* `restart` and `reconfigure` of `ProcessShim` call `replaceState`, which keeps the old config, process and capability values and puts them back (`rollback`) when `askCapabilities` fails, before the children stop; `ProcessShimCapabilitiesTest` (`eo_d30_*`: a failing restart and reconfigure keep the old values and config and the instance still answers, a record-mismatch answer fails a reconfigure and a start) and `ProcessShimHandleTest` (a failed restart keeps the old capability values and the children); the paragraph on `capabilities` in `manual/process-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### JX-I14 A record rule that a value read from a binding breaks is the invalid-call error

Summary: JX-I14 Status: done Blocked By: Desc: `Values.fromJson` of the process shim lets the `TengriInvalidCallException` of a record constructor out, in place of wrapping it in `IllegalArgumentException`.

- *Covers:* `ES-D15`
- *Deliverables:*
  - Code: in `Values.fromJson`, a record constructor that raises `TengriInvalidCallException` (a violated rule, `JH-D25`) has that error reach the caller, with the message that names the rule; a failure of any other kind keeps its current error
  - Unit tests: stdout JSON whose record breaks a rule raises `TengriInvalidCallException` that names the rule, for a result, a nested record and a record in a list; a record that is made well and a value that does not fit the type behave as before (`es_d15_*`)
  - Manual: `manual/process-binding.md`, where it describes the errors of a result
- *Done when:*
  - an output that breaks a record rule gives the caller `TengriInvalidCallException`
- *Implementation Item Dependencies:* `JH-I32`
- *Evidence:* `Values.fromJson` in `java/shims/tengri-java-shim-process` rethrows the `TengriInvalidCallException` of a record constructor, and keeps the `IllegalArgumentException` for any other failure; `ValuesRecordRuleTest` (`es_d15_*`: a result, a nested record, a record in a list, a record made well, a value that does not fit, another failure) and the text on a `json` result in `manual/process-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### JX-I15 No parameter named handle in the process shim

Summary: JX-I15 Status: done Blocked By: Desc: The process shim skips a binding whose nested method has a parameter named `handle`.

- *Covers:* `EX-D14`
- *Deliverables:*
  - Code: in `BindingCheck`, a nested method whose interface method has a parameter named `handle` makes the file be skipped with a logged warning, at any depth
  - Unit tests: a nested method with a `handle` parameter is skipped, also in a grandchild, and a binding with none is loaded (`ex_d14_*`)
  - Manual: `manual/process-binding.md`, the section "A method that returns an instance", says that a parameter named `handle` is refused
- *Done when:*
  - a binding with a `handle` parameter in a nested method is not loaded
- *Implementation Item Dependencies:* `JX-I10`
- *Evidence:* `BindingCheck.checkHandle` in `java/shims/tengri-java-shim-process` refuses a nested method whose interface method has a parameter named `handle`, at any depth; `ProcessShimHandleParameterTest` (`ex_d14_*`: a nested method, a grandchild, and a method of the component itself that is not refused) and the section "A method that returns an instance" in `manual/process-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### JX-I16 The process shim checks the tag of an any in a call

Summary: JX-I16 Status: done Blocked By: Desc: The process shim checks the tag of the `any` parameters and result of a call, when it writes and reads the envelope, so that a remote component behaves as an embedded one.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in the process shim, the arguments of a call are checked before they are written, and the result after it is read, with `AnyCallCheck` of the core API (`JH-I46`); a bad value raises `TengriInvalidCallException`
  - Unit tests: a bad `any` argument and a bad `any` result raise the invalid-call error, also inside a list, a map, a record and an optional, and a call with no `any` is unchanged (`jh_d35_*`)
  - Manual: `manual/process-binding.md`
- *Done when:*
  - a process component called with an `Object` that is not an allowed type raises the invalid-call error
- *Implementation Item Dependencies:* `JH-I46`
- *Evidence:* `ProcessProxy.invoke` in `java/shims/tengri-java-shim-process` (for a contract that `AnyCallCheck.hasAny` finds an any in, it runs `AnyCallCheck.arguments` before the parameters are written and `AnyCallCheck.resultRead` after the result is read, so that a null where an any is not nullable is refused too; the tag and the value of an envelope were already checked by `Values`); `ProcessShimAnyCheckTest` (`jh_d35_*`, with `AnyCheckApi`) and the section "An any in a call" of `manual/process-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/process-binding.md`

### JX-I17 The process shim reads the report entry of a binding

Summary: JX-I17 Status: done Blocked By: Desc: The process shim asks an instance through the `report` entry of its binding, and a nested binding may have its own, in place of a mapped method `capabilities`.

- *Covers:* `EO-D33`, `EX-D15`
- *Deliverables:*
  - Code: the binding reader takes `binding.report` (and the one of a nested binding), as a command in the form of a method with the parameter `described`; the shim runs it after `start`, `restart` and `reconfigure`, and after the start of a child, with the described values (those of the parent for a child), and replaces the set with the answer; a binding with no `report` gives no answer, also for a service binding; the check of a mapped method `capabilities` and the method `capabilities` of the proxy are removed
  - Unit tests: an answer that replaces the values, no `report`, a failed command, an answer that breaks a rule of the contract, a child with its own `report`, a service binding, and `restart` and `reconfigure` (`ex_d15_*`, `eo_d33_*`, `eo_d30_*`)
  - Manual: none: the page is changed by `EX-I3`
- *Done when:*
  - a process component with a `report` shows its reported values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I60`, `JH-I61`
- *Evidence:* `ProcessProxy` in `java/shims/tengri-java-shim-process` reads `binding.report` (and the `report` that sits in the `result` of a handle method, beside `methods` and `release`, for a nested binding) as a command in the form of a method with the parameter `described`, whose result is json or none; a proxy of a binding with a `report` also implements `TengriCapabilityReporter` (`ProcessProxy.newProxy`; for a service binding through `ServiceProxy`), so `ComponentCapabilities.ask` runs the command after `start`, `restart` and `reconfigure` and after the start of a child (with the values of the parent), and the answer replaces the set; a binding with no `report` gives no answer; `BindingCheck` checks the entry (a result that is not json or none, or a parameter other than `described`, skips the file); the method search of `ProcessShim.ask`, `hasValues`, `ProcessProxy.maps` and the method `capabilities` of the fixtures `CapApi`, `HandleApi` and `RuleApi` are gone, and the fixtures of the tests have `report` entries. `ProcessShimCapabilitiesTest` (`eo_d33_*`, `ex_d15_*`, `eo_d30_*`, with a method `capabilities` in `methods` that is no report, and a report of a result that is not json refused), `ProcessShimHandleTest` (`ex_d15_*`, with a child with its own `report` and one with none), `ProcessShimServiceTest` (`ex_d15_*`, a service binding with no `report`) and `ProcessShimRulesTest` (`es_d25_*`) pass. Process shim result with `./mvnw.cmd -q install -fae -Dmaven.test.failure.ignore=true`: 265 tests, none failing (259 before, plus 6; 2 skipped as before). The only failing tests of the reactor are the 23 expected ones, fixed by `JT-I9` and `JE-I9`: `tengri-java-shim-jar` (11: `JarShimCapabilitiesTest` 6, `JarShimChildrenTest` 1, `JarShimRulesTest` 4) and `tengri-java-shim-embedded` (12: `EmbeddedShimCapabilitiesTest` 5, `EmbeddedShimChildrenTest` 2, `EmbeddedShimRulesTest` 5); no other test fails. A `service` binding whose contract has no typed record of capabilities and that has a `report` fails `start` (`ComponentCapabilities.ask` cannot find the record); the manual page is changed by `EX-I3`
- *Manual:* `manual/process-binding.md`

### JX-I18 A service binding has no working report, and a nested report sits in the result

Summary: JX-I18 Status: done Blocked By: Desc: The process shim gives the described values back unchanged for a service binding and ignores a `report` beside `service` with a warning, and the tests and the manual name where a nested `report` sits.

- *Covers:* `EX-D16`, `EX-D17`
- *Deliverables:*
  - Code: a `report` beside `service` is not checked, is not run and makes no reporter (`BindingCheck.check`, `ProcessProxy.hasReport`, `ServiceProxy`, `ProcessShim.makeObject`), and the loader logs a warning for it and loads the file
  - Unit tests: a service binding with a `report` starts, gives the described values, is no reporter, survives a restart and never runs the command (`ex_d16_*`); a child is asked through the `report` in the `result` (`ex_d17_*`)
  - Manual: `manual/process-binding.md` says that a `report` beside `service` is ignored with a warning, and where a nested `report` sits
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JX-I17`
- *Evidence:* `ProcessShimServiceTest` (`ex_d16_a_service_binding_with_a_report_starts_and_gives_the_described_values`) and `ProcessShimHandleTest` (`ex_d17_*`) pass with `./mvnw.cmd -q install`; the whole reactor passes
- *Manual:* `manual/process-binding.md`

### JX-I19 The process shim resolves the error names of a binding against the contract

Summary: JX-I19 Status: done Blocked By: Desc: The process shim reads a name in `exitCodes.errors` and in a `stderr` pattern as the contract writes it, bare or qualified, and raises the class of the contract that declares the error.

- *Covers:* `EX-D18`
- *Deliverables:*
  - Code: the binding reader resolves a name in `exitCodes.errors` and in a pattern of `stderr` against the contract, as the HTTP shim does (`JP-I18`); the proxy raises the class of the contract that declares the error; the `contractId` of a file is the full id (`ES-D30`) and a file with another form is skipped with a logged warning
  - Unit tests: a bare declared error, a bare imported error, a qualified imported error, an unknown name, a pattern that names an imported error, and a file with a short contract id (`ex_d18_*`)
  - Manual: `manual/process-binding.md`
- *Done when:*
  - a process component whose binding maps an exit code to an error of an imported contract raises that error
- *Implementation Item Dependencies:* `JH-I65`, `JP-I18`
- *Evidence:* `ProcessProxy.errorClassName` in `java/shims/tengri-java-shim-process` finds `<Name>Exception` among the exception types of the method by its simple name (a qualified `Contract.Name` also by the last package segment, in lower case), looks for a family member in the package of each listed error and of the contract, and gives the plain `ProcessShimFailureException` for an unknown name; `ProcessShim.read` already skipped a file with a short contract id with a logged warning (`JH-I68`). `ProcessShimErrorNamesTest` (`ex_d18_*`, with `ImportedErrorsApi` and `lib.BoomException`) passes with `./mvnw.cmd -q install`; the whole reactor passes
- *Manual:* `manual/process-binding.md`

### JX-I20 The process shim reads an imported error that the method does not list by its full id

Summary: JX-I20 Status: done Blocked By: Desc: A name in `exitCodes.errors` or in a `stderr` pattern that is not a bare name of the contract is the full id of an imported error, and the shim finds its class from the id and no longer searches packages or reads `Contract.Name`.

- *Covers:* `EX-D19`
- *Deliverables:*
  - Code: `ProcessProxy.errorClassName` reads a bare name as before and any other name as a full id (`ES-D30`), as the HTTP shim does (`JP-I19`), and refuses `Contract.Name`; the package search for a family member is removed
  - Unit tests: a family member that the method does not list, named by its full id in an exit code and in a pattern, is raised; `Contract.Name` is refused; an unknown id gives `ProcessShimFailureException` (`ex_d19_*`)
  - Manual: `manual/process-binding.md`
- *Done when:*
  - a process component whose binding maps an exit code to a family member that the method does not list raises that error
- *Implementation Item Dependencies:* `JX-I19`, `JP-I19`
- *Evidence:* `ProcessProxy.errorClassName` in `java/shims/tengri-java-shim-process` reads a bare name among the exception types of the Java method (otherwise in the package of the contract) and any other name as a full id (`ES-D30`), whose class is `<id>Exception`; the search of packages and the `Contract.Name` form are gone. `ProcessShimErrorNamesTest` (`ex_d19_*`: a family member of an imported contract that the method does not list is raised by its full id, in an exit code and in a pattern, `Lib.Boom` is refused, an unknown id gives the `ProcessShimFailureException`, with `lib.BoomChildException`); the section on error names of `manual/process-binding.md`; passed with `./mvnw.cmd -q install` (whole reactor)
- *Known gaps:*
  - the shim finds the class of an error by its full id as a Java package and class name, so it does not find it when the generator option `packages` puts the contract in another package [accepted: `EX-D19` says the shim finds the class from the id, which is the generator default package]
- *Manual:* `manual/process-binding.md`

### JX-I21 The process shim makes an ordinary instance for a handle

Summary: JX-I21 Status: done Blocked By: Desc: The process shim makes an ordinary, independent instance for a returned handle, with no `parentInstanceId`, and no longer stops it when the component that returned it stops, restarts or reconfigures.

- *Covers:* `EO-D35`, `EO-D36`, `JH-D49`
- *Deliverables:*
  - Code: an instance for a handle has no `parentInstanceId`, is found by `find` and `acquire`, and is restarted and reconfigured as any other; the `release` command runs when it stops; a stop, restart or reconfigure of the component that returned it stops no instance
  - Unit tests: the tests of children, of the stop of children and of their release are rewritten to the rules of `EO-D35` and `EO-D36` (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`)
  - Manual: `manual/process-binding.md` says who stops a handle instance and no longer says "child"
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
  - nothing in the shim or its page names a child or `parentInstanceId`
- *Implementation Item Dependencies:* `JH-I73`
- *Evidence:* `ProcessShim.newHandleInstance` in `java/shims/tengri-java-shim-process` makes an `Instance` for a handle (its own instance id, the effective config of the instance that returned the handle, the component id `<component>/<method>`, no `parentInstanceId`) that `ProcessProxy` asks for through its `HandleMaker`; it is in `running()`, is wrapped by `TengriProxy.wrap` with `TengriProxy.known`, runs its `release` command when it stops (`stop`, or `close` of the shim), and is restarted and reconfigured as any other; `InstanceChildren` is no longer used, the proxy is no longer `AutoCloseable`, and a stop, restart or reconfigure of the creator stops no instance. `ProcessShimHandleTest` is rewritten (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`, `ex_d11_*`, `ex_d15_*`, with the test helper `com.diamondq.tengri.TestHost` and the test dependencies on the Tengri JAR shim, the embedded shim and the implementation); the section "A method that returns an instance" of `manual/process-binding.md`; passed with `./mvnw.cmd -q install` (whole reactor)
- *Manual:* `manual/process-binding.md`

### JX-I22 A handle instance of the process shim has its own id and the lifecycle of any instance

Summary: JX-I22 Status: done Blocked By: Desc: In the commands of a handle, `{instanceId}` is the id of the handle instance, and the handle instance is restarted and reconfigured as any other, with the health check of its component.

- *Covers:* `EO-D37`, `EX-D20`
- *Deliverables:*
  - Code: `{instanceId}` in the nested `methods` and the `release` of a handle is the id of the handle instance; `restart` and `reconfigure` of a handle instance run the same steps as for any instance
  - Unit tests: the substituted `{instanceId}` in a handle command and in `release` (`ex_d20_*`), and the restart and reconfigure of a handle instance with its health check (`eo_d37_*`)
  - Manual: `manual/process-binding.md` states both rules
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
- *Implementation Item Dependencies:* `JX-I21`
- *Evidence:* No code change was needed: `JX-I21` already gave the handle instance its own id, which `ProcessShim.newHandleInstance` passes to the `ProcessProxy` of the nested methods and of the `release`, and `ProcessShim.restart` and `ProcessShim.reconfigure` already run the health command of the component and ask the capabilities for it through `replaceState`, with the old state put back on a failure. `ProcessShimHandleTest` has the new tests `ex_d20_*` (`{instanceId}` in a nested method and in `release` is the id of the handle instance and not that of its creator) and `eo_d37_*` (the health command runs on `restart` and `reconfigure` of a handle instance with its id, and a failing one fails the call and keeps the instance); the section on a returned instance in `manual/process-binding.md` states both rules. `./mvnw.cmd -q install` passes from the root.
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

### JX-I23 The process shim runs the discovery command of a service

Summary: JX-I23 Status: done Blocked By: Desc: The process shim runs `discover` after the `ready` check of a service and fills `{found.<name>}` in its `exports`.

- *Covers:* `EX-D21`, `EX-D22`
- *Deliverables:*
  - Code: the binding reader reads `discover` and its `values`; the service proxy runs it after `ready`, on each launch, and fills the placeholders of `exports`
  - Unit tests: a value from stdout by `match` and by `path`, a failed or timed-out command, a missing value, and a restart that runs it again (`ex_d21_*`)
  - Manual: `manual/process-binding.md` describes `discover`
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
- *Implementation Item Dependencies:* `JX-I18`
- *Evidence:* `BindingCheck.checkDiscover` in `java/shims/tengri-java-shim-process` checks `discover` (`args`, `env`, `cwd`, `timeoutSeconds`, `values` of exactly one of `match`, with a portable regex that has a capture group, and `path`) and lets `exports` use `{found.<name>}` of a name in `values` only (anywhere else it is refused, so the file is skipped); `ServiceProcess.discover` runs it with the resolved program after `ready` on each launch (also a restart and an `on-failure` relaunch), reads stdout by `match` or `path`, fails `start` with the tail for a non-zero exit, a timeout or a missing value, and fills `exports` afterwards. `ProcessShimDiscoverTest` (`ex_d21_*`, `ex_d22_*`) and the section "`discover`" of `manual/process-binding.md`; passed with `./mvnw.cmd -q install` (whole reactor)
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

### JX-I24 A discover value name that YAML reads as a boolean is refused with a hint to quote it

Summary: JX-I24 Status: done Blocked By: Desc: A name in `discover` `values` that YAML reads as a boolean (`on`, `off`, `yes`, `no`) makes the load warning say to write the name in quotes.

- *Covers:* `EX-D22`
- *Deliverables:*
  - Code: `BindingCheck.checkDiscover` tells a non-text name from a name that is not plain, and says to quote it
  - Unit tests: a bare `on`, `off`, `yes` and `no` is refused with the hint, and the quoted name loads (`ex_d22_*`)
  - Manual: `manual/process-binding.md` tells the author to quote such a name
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
- *Implementation Item Dependencies:* `JX-I23`
- *Evidence:* `BindingCheck.checkDiscover` refuses a `values` name that is not text and says that YAML reads it as a boolean and that the name is to be written in quotes; `ProcessShimDiscoverTest` has `ex_d22_a_value_name_that_yaml_reads_as_a_boolean_is_refused_with_a_hint_to_quote_it` (bare `on`, `off`, `yes`, `no` refused with the hint, the quoted name loads) and the section "`discover`" of `manual/process-binding.md` says to quote such a name; passed with `./mvnw.cmd -q install` for the process shim
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

### JX-I27 The process shim keeps a broken file as a failing candidate

Summary: JX-I27 Status: done Blocked By: Desc: The process shim lists a broken component file and fails its `describe` and `start`, raises `DiscoverFailed` when no component can be named, and reports and rereads an unreadable file, in place of skipping and ignoring with a logged warning.

- *Covers:* `JX-D13`, `EX-D23`, `EO-D47`
- *Deliverables:*
  - Code: a file that gives a component id and a contract id and is broken (no `binding` map with `methods` or `service`, both of them, a `cwd` placeholder that names a parameter without `cwdFromParameter`, a placeholder of an optional parameter outside a group, `error-if-nonempty` without `error`, a `match` that is not portable, a nested method with a parameter named `handle`, a `{found.<name>}` outside `exports` or a name that `values` lacks, a `report` beside `service`, a duplicate id that loses with another contract id) is listed, and `describe` and `start` raise `ComponentFailed` that names the file, the component and the fault; a file with no component id or contract id, and a `*.yaml` file with no descriptor, make `discover` raise `DiscoverFailed` that names the file; an unreadable file or folder goes to the listener (`JH-D54`) and is read again at the next scan
  - Unit tests: each fault above (`jx_d13_*`, `ex_d23_*`); the existing tests of the shim that expect a skip or an ignore now expect a failing candidate or a raise (to list in the Evidence)
  - Manual: `manual/process-binding.md` says that a broken file is a failing candidate, what makes `discover` raise, and that `report` beside `service` is refused
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
- *Implementation Item Dependencies:* `JT-I13`, `JX-I23`
- *Evidence:* `ProcessShim` keeps a `fault` text on a `ComponentDef` and keys components by component id and contract id (the seed too). A file that gives a valid component id and a full contract id and is broken (no `binding` map, both or neither of `methods` and `service`, and every fault that `BindingCheck` throws: a `cwd` placeholder of a parameter without `cwdFromParameter`, a placeholder of an optional parameter outside a group, `error-if-nonempty` without `error`, a `match` that is not portable, a nested method with a parameter named `handle`, a `{found.<name>}` outside `exports` or of a name that `values` lacks, a `report` beside `service` (now refused in `BindingCheck.check`, with the key `report` in the reason), a `defaults` or `capabilities` of the wrong form, capabilities that break a contract rule, a duplicate id that loses with another contract id) is listed, and `describe` and `start` raise `ComponentFailed` with a reason that names the file, the component and the fault. A file with no usable component id or contract id (also a short contract id), and a YAML file that is not valid, not a map or not UTF-8 text, are collected and make `discover` raise `DiscoverFailed` naming each file. A folder or file that throws `IOException` goes to `tengri.listener().unreadable` at `discover` (a logged warning with no Tengri attached), is not cached and is read again at the next scan. A duplicate with the same id and contract id was left to `P-C39` then and is now a failing candidate (`JX-I29`). Tests: the new `ProcessShimFaultTest` (`ex_d23_*`, `jx_d13_*`, `eo_d47_*`: each fault, `DiscoverFailed` for each unnamed file, a losing duplicate with another contract id, an unreadable file and an unreadable folder that become readable); and these tests now expect a failing candidate or a raise instead of a skip or an ignore (renamed where the name said skip): `ProcessShimTest.jh_d46_a_file_with_a_short_contract_id_is_skipped` (now `..._makes_discover_raise`), `jx_d1_a_malformed_file_is_skipped_and_the_others_stay` (now `jx_d13_a_file_with_a_component_and_a_contract_id_but_a_fault_is_a_failing_candidate` and `jx_d13_a_file_with_no_descriptor_or_no_component_or_contract_id_makes_discover_raise`), `jx_d1_two_files_with_one_id_the_first_folder_wins`, `jx_d1_two_files_with_one_id_in_one_folder_the_first_file_name_wins` (its short contract id `FromB` is now a full id), `jx_d1_a_file_that_becomes_malformed_is_removed` (now raises `DiscoverFailed`), `ex_d1_a_file_with_neither_methods_nor_service_is_not_a_component`, `jx_d5_a_file_with_both_methods_and_service_is_skipped`, `jx_d5_a_file_with_both_keys_where_one_is_not_a_map_is_skipped`, `jx_d5_a_file_that_gains_the_second_key_is_removed`, `ex_d1_a_file_without_the_binding_is_not_a_component`; `ProcessShimCallTest` (`ex_d5_a_placeholder_of_an_optional_parameter_outside_a_group_*`, `ex_d5_other_binding_errors_found_at_load_*`, `ex_d2_a_cwd_from_a_parameter_*`, `jx_d6_without_the_opt_in_*`); `ProcessShimErrorTest` (`ex_d9_*` three tests, `ex_d13_*`, `ex_d10_*`); `ProcessShimServiceTest` (`ex_d8_load_*` tests, and `ex_d16_a_service_binding_with_a_report_starts_and_gives_the_described_values`, now `ex_d16_a_service_binding_with_a_report_is_a_failing_candidate_that_names_the_key`); `ProcessShimDiscoverTest` (`ex_d22_load_*` two tests); `ProcessShimCapabilitiesTest` (`ex_d15_*_refused_at_load` two tests); `ProcessShimHandleTest.ex_d11_a_nested_method_with_a_placeholder_that_is_no_parameter_*`; `ProcessShimHandleParameterTest` (`ex_d14_*` two tests); `ProcessShimInstanceTest.jx_d2_a_file_with_malformed_defaults_*`; `ProcessShimRulesTest.es_d25_a_descriptor_that_breaks_a_rule_is_*`; `ProcessShimErrorNamesTest.ex_d18_a_file_with_a_short_contract_id_*`. `manual/process-binding.md` is updated. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

### JX-I28 A component file whose capabilities break a contract rule is a failing candidate

Summary: JX-I28 Status: done Blocked By: Desc: The process shim lists a component file whose capability values break a rule of the contract and fails its `describe` and `start`, in place of leaving it out with a logged warning.

- *Covers:* `ES-D39`
- *Deliverables:*
  - Code: a file that gives a component id and a contract id and whose capabilities break a rule of the contract (`ES-D25` point 3) is listed, and `describe` and `start` raise `ComponentFailed` whose reason names the file, the component and the rule
  - Unit tests: a file that breaks a capability rule is listed and fails `describe` and `start` (`es_d39_*`); the existing test that expects the file to be left out changes (to list in the Evidence)
  - Manual: `manual/process-binding.md` says what a descriptor that breaks a capability rule does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
- *Implementation Item Dependencies:* `JX-I27`
- *Evidence:* No code change was needed: `ProcessShim` already checks the capabilities of a file that gives a valid component id and a full contract id against the rules of the contract and lists a file that breaks one as a failing candidate (made with `JX-I27`), so `describe` and `start` raise `ComponentFailed` and the reason names the file, the component and the rule. The test `ProcessShimRulesTest.es_d25_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` is renamed `es_d39_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` and now checks that the reasons of both `describe` and `start` name the file, the component and the rule `ordered`; the section "A broken file" of `manual/process-binding.md` lists a capability that breaks a rule. `./mvnw.cmd -q install` passes from the root.
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

### JX-I29 A duplicate component id with the same contract id is a failing candidate

Summary: JX-I29 Status: done Blocked By: Desc: The process shim lists a ref that two files define once, and `describe` and `start` of it raise `ComponentFailed` that names every file, in place of dropping the second file with a logged warning.

- *Covers:* `EO-D52`
- *Deliverables:*
  - Code: a component id and contract id that two or more files give is listed once; `describe` and `start` of it raise `ComponentFailed` whose reason names every file that defines it, a broken one too; no file wins; the warning that drops the second file goes
  - Unit tests: `eo_d52_*` in the process shim tests: two files, three files, a broken first file, and the same id with another contract id (a separate ref, as `EO-D47` says)
  - Manual: `manual/process-binding.md` says what a duplicate does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the process shim
- *Implementation Item Dependencies:* `JX-I27`
- *Evidence:* `ProcessShim.scan` now collects every definition of a ref (component id and contract id) in the order of the folders and file names, a broken one too, and lists a ref with two or more definitions once, as a failing candidate whose reason names every file and says that none wins; the warning that dropped the second file is gone. The same component id with another contract id is still a separate ref (the loser of `JX-D13` point 3 stays a failing candidate). Tests in `ProcessShimFaultTest`: `eo_d52_two_files_with_one_id_and_one_contract_are_listed_once_and_fail` (both folder orders), `eo_d52_three_files_are_all_named`, `eo_d52_a_broken_first_file_is_named_too`, `eo_d52_the_same_id_with_another_contract_id_is_a_separate_ref`. `manual/process-binding.md` says what a duplicate does. The stale known gap of `JX-I27` is cleared. `./mvnw.cmd -q install` passes from the root.
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

### JX-I26 The folder lists of the process shim use ConfigTexts

Summary: JX-I26 Status: done Blocked By: Desc: `folders` and `programSearchPath` are read with `ConfigTexts.decode`, and the manual, tests and examples change with it.

- *Covers:* `JX-D12`, `EO-D43`
- *Deliverables:*
  - Code: `ProcessShim` reads both entries with `ConfigTexts.decode`
  - Unit tests: `C:/data` and `C:\\data` give the same folder, and a bad backslash is `ConfigInvalid` for the entry (`jx_d12_*`)
  - Manual: `manual/process-binding.md` and the examples
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I83`
- *Evidence:* `ProcessShim.configShim` reads `folders` and `ProcessShim.effective` reads `programSearchPath` with `ConfigTexts.decode` (through `decodeLines`): a line is not trimmed, an empty line is ignored, and a text that `decode` refuses is `ConfigInvalid` for the entry. Tests: `ProcessShimTest` `jx_d12_a_forward_slash_and_a_doubled_backslash_give_the_same_folder`, `jx_d12_a_bad_backslash_in_folders_is_ConfigInvalid_for_the_entry`, `jx_d12_a_line_of_folders_is_not_trimmed`, and `ProcessShimInstanceTest` `jx_d12_programSearchPath_reads_a_doubled_backslash_and_refuses_a_bad_one`. The other tests of the module write their folders and search paths with a forward slash. `manual/process-binding.md` is updated; no example file names a folder. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/process-binding.md`

Coverage rows:
| `JX-D12` | `JX-I26` | `jx_d12_*` |

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `ES-D39` | `JX-I28` | `es_d39_*` |
| `JX-D13` | `JX-I27` | `jx_d13_*` |
| `EX-D23` | `JX-I27` | `ex_d23_*` |
| `EO-D47` | `JX-I27` | `eo_d47_*` |
| `EX-D21` | `JX-I23` | `ex_d21_*` |
| `EX-D22` | `JX-I23`, `JX-I24` | `ex_d22_*` |
| `EO-D37` | `JX-I22` | `eo_d37_*` |
| `EX-D20` | `JX-I22` | `ex_d20_*` |
| `EO-D35` | `JX-I10`, `JX-I12`, `JX-I21` | `eo_d35_*` |
| `EO-D36` | `JX-I21` | `eo_d36_*` |
| `JH-D49` | `JX-I21` | `jh_d49_*` |
| `EX-D19` | `JX-I20` | `ex_d19_*` |
| `EX-D18` | `JX-I19` | `ex_d18_*` |
| `EO-D33` | `JX-I17` | `eo_d33_*` |
| `EX-D15` | `JX-I17` | `ex_d15_*` |
| `EX-D1` | `JX-I2` | `ex_d1_*` |
| `JX-D1` | `JX-I2` | `jx_d1_*` |
| `JX-D5` | `JX-I2` | `jx_d5_*` |
| `JX-D6` | `JX-I4` | `jx_d6_*` |
| `EX-D2` | `JX-I3`, `JX-I4` | `ex_d2_*` |
| `EX-D3` | `JX-I3` | `ex_d3_*` |
| `JX-D2` | `JX-I3` | `jx_d2_*` |
| `EX-D5` | `JX-I4` | `ex_d5_*` |
| `EX-D6` | `JX-I4` | `ex_d6_*` |
| `JX-D3` | `JX-I4`, `JX-I5` | `jx_d3_*` |
| `EX-D7` | `JX-I5` | `ex_d7_*` |
| `EX-D9` | `JX-I5` | `ex_d9_*` |
| `JX-D7` | `JX-I5` | `jx_d7_*` |
| `EX-D4` | `JX-I1`, `JX-I6` | `ex_d4_*` |
| `EX-D8` | `JX-I6` | `ex_d8_*` |
| `JX-D4` | `JX-I6` | `jx_d4_*` |
| `JX-D8` | `JX-I6` | `jx_d8_*` |
| `JX-D9` | `JX-I7` | `jx_d9_*` |
| `EX-D10` | `JX-I8` | `ex_d10_*` |
| `JX-D10` | `JX-I8` | `jx_d10_*` |
| `JX-D11` | `JX-I9`, `JX-I10` | `jx_d11_*` |
| `EX-D13` | `JX-I11` | `ex_d13_*` |
| `EO-D30` | `JX-I13` | `eo_d30_*` |
| `ES-D15` | `JX-I14` | `es_d15_*` |
| `EX-D14` | `JX-I15` | `ex_d14_*` |
| `JH-D35` | `JX-I16` | `jh_d35_*` |
| `JX-D12` | `JX-I26` | `jx_d12_*` |

| `EO-D52` | `JX-I29` | `eo_d52_*` |
