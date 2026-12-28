# Process Shim: implementation

*Subsystem `JX` (Process Shim). Design: `design.md`. Implementation item IDs are `JX-I<n>`.*

*Status:* done

## Items

### JX-I1 The Service interface in tengri-interfaces

Summary: JX-I1 Status: done Blocked By: Desc: The `Service` interface, with its one method `endpoints()` that returns a map of text to text, as a YAML schema in `tengri-interfaces`.

- *Covers:* `EX-D4`
- *Deliverables:*
  - Code: `Service.yaml` in `tengri-interfaces/src/main/resources/schemas`, with the interface `Service` and the method `endpoints` that returns a map of text to text, and no other method
  - Unit tests: the schema generator reads it from the class path and generates a Java interface that compiles (`ex_d4_*`)
- *Done when:*
  - the schema generator generates the `Service` interface from the file of `tengri-interfaces`
- *Implementation Item Dependencies:* `JH-I21`
- *Builds On:* `JH-D15`
- *Evidence:* `Service.yaml` in `tengri-interfaces/src/main/resources/schemas` (interface `Service`, method `endpoints` with no parameters that returns `{text: text}`, no types, errors or capabilities); `FirstVersionProofTest` (`ex_d4_*`, 2 tests: the schema has the one method, and the generated Java compiles) and `InterfacesModuleTest` passed with `./mvnw.cmd -q install`
- *Manual:* none: the interface is written up by `EX-I1`

### JX-I2 The module, the plugin files, the folders and discovery

Summary: JX-I2 Status: done Blocked By: Desc: The new module `tengri-java-shim-process` with `ProcessPluginShim`, configured with the list of folders, that discovers and describes the plugins of the `<pluginId>.yaml` files.

- *Covers:* `EX-D1`, `JX-D1`, `JX-D5`
- *Deliverables:*
  - Code: the module `java/shims/tengri-java-shim-process` (added to the reactor and the bom, with the profile markers `type-java-21` and `junit5`), `ProcessPluginShim` with a public constructor without parameters, the `folders` entry, the reading of the descriptor, the `methods` or `service` key of the binding, `discover` with its seed, and `describe`
  - Unit tests: the `folders` entry and `ConfigInvalid`, several files in several folders, a malformed file, a file with neither `methods` nor `service`, two files with one id, and a scan with a seed, a stale seed, and a changed, a removed and an added file (`jx_d1_*`, `jx_d5_*`, `ex_d1_*`)
- *Done when:*
  - a host given a folder of plugin files finds their plugins through `discover`, with their capability values
- *Implementation Item Dependencies:* `JH-I19`, `JH-I21`
- *Builds On:* `P-C9`, `JP-I1`
- *Evidence:* `ProcessPluginShim` (a `JavaPluginShim`, public constructor without parameters) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`, with the module in the reactor and the bom; `ProcessPluginShimTest` (`jx_d1_*`, `jx_d5_*`, `ex_d1_*`, 26 tests) passed with `./mvnw.cmd -q install`; the `folders` text is one folder on each line, a file is a plugin when its `binding` holds a `methods` map or a `service` map and not both (a file with both is skipped with a logged warning, `JX-D5`), `describe` returns no config entries and `start`, `stop`, `restart` and `reconfigure` throw `UnsupportedOperationException` until `JX-I3`
- *Manual:* none: the plugin file is written up by `EX-I1`

### JX-I3 The instances, the config entries and the program

Summary: JX-I3 Status: done Blocked By: Desc: The instances of `ProcessPluginShim`: the config entries of a plugin, the resolution of the program, `start` with its health check, and `stop`, `restart`, `reconfigure` and `running`.

- *Covers:* `EX-D2`, `EX-D3`, `JX-D2`
- *Deliverables:*
  - Code: `describe` returning the entries of `JX-D2` and their defaults and secrets, the resolution of the program in the order of `EX-D3` (absolute path, `programSearchPath`, `PATH` with `inheritPath`, `PATHEXT` on Windows, a `.cmd` or `.bat` refused), `start` with the `health` command, and the table of instances with the capability values of an instance (`EO-D17`)
  - Unit tests: each step of the resolution and its order, a program not found, a `.cmd` refused (on Windows), the entries and their secrets, `start` that succeeds and fails by the health command, two instances of one plugin, `restart` and a failed `reconfigure` (`ex_d3_*`, `jx_d2_*`)
- *Done when:*
  - a host starts an instance of a plugin with the JDK `java` as its program, and a wrong program path fails the start with `ConfigInvalid`
- *Implementation Item Dependencies:* `JX-I2`
- *Builds On:* `EX-D7`
- *Evidence:* `ProgramResolver`, `CommandRunner` and the instance table of `ProcessPluginShim` in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProgramResolverTest` (`ex_d3_*`, 12 tests) and `ProcessPluginShimInstanceTest` (`jx_d2_*`, `ex_d3_*`, `ex_d2_*`, 29 tests, with the JDK `java` as the program) passed with `./mvnw.cmd -q install`; `describe` returns the program entry (named by `program.config`), `workDir`, `programSearchPath`, `inheritPath` and each `{config.name}` of the binding, secret when used only in `env`, with the `defaults` of the file; `start` resolves the program, runs `binding.health` (`args`, `ok` of `[0]` by default, `timeoutSeconds` of 10) with a minimal environment in the `workDir` or a fresh temporary directory, and a failed health command is `PluginFailed`; a `.cmd` or `.bat` is refused on Windows only; `resolve` of a known instance throws `UnsupportedOperationException` until `JX-I4`
- *Manual:* none: the config entries are written up by `EX-I1`

### JX-I4 The calls of a method: arguments, environment, stdin and result

Summary: JX-I4 Status: done Blocked By: Desc: The call of a method: the `args` with their groups and placeholders, `env`, `cwd`, `stdin` and the `result`, the proxy that `resolve` returns, the limits and the adapter class.

- *Covers:* `EX-D2`, `EX-D5`, `EX-D6`, `JX-D3`, `JX-D6`
- *Deliverables:*
  - Code: the reading of the `methods` of a binding, the placeholders and the `when` and `unless` groups, the load-time error for an optional placeholder outside a group, `env`, the working directory (`workDir`, the binding's `cwd`, or a temporary directory deleted afterwards), `stdin` in its own thread, the result encodings including `file` kept inside `{tempDir}` or `cwd`, `timeoutSeconds` and `maxOutputBytes` with the kill of the process tree and `timeoutStop`, the proxy of `resolve` and the `adapter` class
  - Unit tests against a test helper program run by the JDK `java`: each argument form and group, a parameter holding spaces, quotes and `--` that stays one argument, the minimal environment and `env`, each `cwd` source and the deleted temporary directory, each stdin and result encoding, a `file` result and a path that leaves `{tempDir}`, a timeout that kills a child process too, and the output limit (`ex_d2_*`, `ex_d5_*`, `ex_d6_*`, `jx_d3_*`, `jx_d6_*`)
- *Done when:*
  - a host calls a method of a test interface through the shim, and the helper program receives the arguments, environment and stdin that the binding describes and the host gets the result
- *Implementation Item Dependencies:* `JX-I3`
- *Evidence:* `ProcessProxy` (the call of a method), `BindingCheck` (the checks of the `methods` when the file is loaded), `ProcessShimFailureException`, `CommandRunner.execute`, and `Json` and `Values` (as in the HTTP shim) in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`, with `resolve` of `ProcessPluginShim` giving the `Proxy` of the `javaInterface` of the file or its `adapter` class (the keys of `JP-D7`); `ProcessPluginShimCallTest` (`ex_d2_*`, `ex_d5_*`, `ex_d6_*`, `jx_d3_*`, `jx_d6_*`, 45 tests, with the JDK `java` running `ToolHelper`) passed with `./mvnw.cmd -q install`; the load-time check knows an optional parameter from a boxed Java type (`Long`, `Double`, `Boolean`) and from a `when` or `unless` that names it, so an optional text used outside a group is found at the call as `TengriInvalidCallException`; a method with `cwdFromParameter: true` (`JX-D6`) may take its `cwd` from a parameter, checked like any placeholder at load time (a boolean only; an optional parameter outside a group is a load-time error), and a relative, missing or absent `cwd` value is a shim failure or `TengriInvalidCallException` as for any `cwd`; without the key a `cwd` that names a parameter skips the file with a warning; the binding `cwd` wins over the `workDir` entry; `maxOutputBytes` counts stdout and stderr together; a non-`ok` exit code is a `ProcessShimFailureException` with the exit code and the tail of stderr, and the mapping of `exitCodes.errors` and `stderr` is `JX-I5`; on Windows an argument that is empty or holds a quote, a space or a tab is quoted by the rules of the C runtime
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
- *Evidence:* `ProcessProxy` (the order of `EX-D7` point 3 and `declared`, the declared error of `JX-D7`), `BindingCheck` (`exitCodes.errors`, `stderr` and `portablePattern`, the regex subset of `EX-D9`), `CommandRunner.Output` (the whole stderr for the policies) and `ProcessShimFailureException` in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessPluginShimErrorTest` (`ex_d7_*`, `ex_d9_*`, `jx_d7_*`, 21 tests, with the JDK `java` running `ToolHelper`) passed with `./mvnw.cmd -q install`; a pattern is a search in the whole stderr and wins over `exitCodes.errors` after a failure, `error-if-nonempty` is checked only after a success, and under `ignore` a warning on a success is only logged at FINE; a file with a bad `stderr` or `exitCodes.errors` is skipped with a warning when it is loaded; the `health` timeout of 10 seconds was made in `JX-I3`
- *Manual:* none: the failures are written up by `EX-I1`

### JX-I6 The services

Summary: JX-I6 Status: done Blocked By: Desc: The `service` binding in the Java shim: launch, ready, stop, exports, the shared process counted by its users, the output ring buffer, the restart policy and the shutdown hook.

- *Covers:* `EX-D4`, `EX-D8`, `JX-D4`, `JX-D8`
- *Deliverables:*
  - Code: `launch` with `{port}`, `{port.<name>}` and `{instanceId}`, the four `ready` checks, `stop` with the grace period and the end of the process tree, `exports` returned by `endpoints()`, the counted shared process and `shared: false`, the ring buffer of 200 lines, `restartPolicy` and the shutdown hook
  - Unit tests with a small HTTP server run as a child process by the JDK `java`: each `ready` check, a `ready` that times out and a process that exits first (with the tail of its output), `endpoints()`, a stop that ends the process tree, two users of one process and the last release, `shared: false`, a process that dies while the instance runs, `on-failure` and the shutdown hook (`ex_d4_*`, `ex_d8_*`, `jx_d4_*`)
- *Done when:*
  - a service plugin starts a child web server, `endpoints()` gives its `baseUrl`, and `stop` ends it and every process under it
- *Implementation Item Dependencies:* `JX-I1`, `JX-I5`
- *Builds On:* `P-C10`
- *Evidence:* `ServiceProcess` (launch, the four `ready` checks, `stop`, the ring buffer of 200 lines, the restart by `restartPolicy`, the end of the process tree by `ProcessHandle.descendants()`), `ServiceProxy` (`endpoints()` returns the `exports` with their placeholders filled), `BindingCheck.checkService` (the checks of `launch`, `ready`, `stop`, `exports`, `ports` and `restartPolicy` when the file is loaded) and, in `ProcessPluginShim`, the `shared` config entry, the table of processes counted by their users, `restart` and `reconfigure` of `JX-D8` point 1 and the shutdown hook, in `java/shims/tengri-java-shim-process/src/main/java/com/diamondq/tengri/shim/process/`; `ProcessPluginShimServiceTest` (`ex_d4_*`, `ex_d8_*`, `jx_d4_*`, `jx_d8_*`, 39 tests, with a small HTTP server that the JDK `java` runs as `ToolHelper` mode `serve`) passed with `./mvnw.cmd -q install`; the layout is that of `EX-R1` example 3: `ready` holds one of `health` (`{args, ok}`), `tcp` (`{port}`), `http` (`{url, ok}`, plain `http://` only) and `stdout` (`{pattern}`) with `timeoutSeconds` and `intervalMillis`, and `stop` is `{args, graceSeconds}`; a `service` with no `ready` is started without a wait; the key of a shared process is the plugin id and its effective config (`shared` apart); `{instanceId}` of a shared process is that of the first instance; with `on-failure` a process that exited with a non-zero code is launched again (new ports) at the next `endpoints()` call, and one that exited with zero or has `never` fails the call with the tail of its output
- *Manual:* none: the service binding is written up by `EX-I1`

## Coverage

| Decision | Item | Test names |
|---|---|---|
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
