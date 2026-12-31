# Process Shim

The Java shim for components that are local executables, read from the process binding (`EX-`), in the module
`tengri-java-shim-process` (`JH-D8`).

*Depends on:* Process Binding, Host.
*Used by:* nothing.

## Decisions

- **JX-D1** *(approved; modified by JX-D13, JX-D12)* **The shim is configured with a list of folders.**
  This is for the process shim what `JP-D1` and `JP-D6` are for the HTTP shim. The shim implements the shim contract (`EO-D14`, `EO-D15`). Its config has one entry, `folders`, a required `texts`, read as one folder on each
  line, and `configShim` raises `ConfigInvalid` for `folders` when it is empty or when an item is not a folder.
  `discover` reads the `*.yaml` files of each folder, not its sub-folders. A file is a component (`EX-D1`) when it has the
  descriptor and a `binding` map with `methods` or `service`; any other file is skipped with a logged warning. When two
  files have one component id, the first by the order of `folders` and then by file name wins. The seed of `discover`
  stands for the file names and modification times.

- **JX-D2** *(approved; modified by JX-D12)* **The config entries and the instances of a component.**
  This is for the process shim what `JP-D2` and `JP-D5` are for the HTTP shim.
  1. `describe` returns the entries of a component: the one that `program.config` names (text, required); `workDir`
     (optional text, `EX-D2`); `programSearchPath` (optional `texts`, one folder on each line) and `inheritPath`
     (optional flag, `false`, `EX-D3`); and each `{config.name}` that the binding uses (text, required). An entry is
     secret when its placeholder is used only in an `env` value. The file may give `defaults` as in `JP-D5` point 1.
  2. `start` resolves the program (`EX-D3`), makes the health check (`EX-D7` point 5) and fails when it does not
     succeed. A binding with no `health` only needs the program to resolve. A service component then launches its
     process (`EX-D8`).
  3. `stop`, `restart`, `reconfigure` and `running` work on the instance table (`EO-D14`); `reconfigure` makes the
     checks with the new config before it keeps it. `restart` of a service component restarts its process.
  4. A bad value raises `ConfigInvalid` for the entry; an executable that is not found, or a `.cmd` or `.bat`, is
     `ConfigInvalid` for the program entry (`EX-D3`), and a failed check or launch is `ComponentFailed`.

- **JX-D3** *(approved)* **The module, the proxy, the errors and the tests.**
  1. The shim is the module `tengri-java-shim-process` (`com.diamondq.tengri.java.shims`, `JH-D8`), with the class
     `com.diamondq.tengri.shim.process.ProcessShim`, a `JavaShim` (`JH-D17`) with a public constructor
     without parameters. It uses `ProcessBuilder` and `ProcessHandle`, with no shell and no other library.
  2. `resolve` returns a `java.lang.reflect.Proxy` that implements the Java interface; a call runs one process by the
     method's binding (`EX-D5`, `EX-D6`). A binding may name an `adapter` class as in `JP-D4` point 3.
  3. A launch failure, a timeout, a limit passed, a failure that nothing maps and a missing file (`EX-D7` point 4)
     raise `ProcessShimFailure`, with the exit code, if any, and the tail of stderr; they are errors of the shim, not
     of the contract. A file reference passes through as a path (`EX-D6` point 4).
  4. The tests run real, small programs: the JDK `java` launcher on a test helper class, and nothing else installed.
     One test shows that a parameter value holding spaces, quotes or `--` stays one argument.

- **JX-D4** *(approved)* **The services of the Java shim.**
  This completes `EX-D4` and `EX-D8` for Java. The shim keeps a table of the processes it started, counted by their
  users (`EX-D4` point 3). Its `Service` instance returns the `exports` of the instance from `endpoints()`.
  The process keeps the last 200 lines of stdout and stderr in a ring buffer. A JVM shutdown hook ends the processes
  that the shim started, and the shim ends the whole process tree (`ProcessHandle.descendants()`), never only the
  child. A start that fails, or a process that is ended, leaves no process of the shim behind.

- **JX-D5** *(approved; modified by JX-D13)* **A file with both `methods` and `service` is skipped.**
  This completes `JX-D1` with `EX-D4` point 1 (`binding.service` is "in place of" `binding.methods`). A file whose
  `binding` holds both `methods` and `service` is not a component: `discover` skips it with a logged warning, as it does
  any other file that is not a component.

- **JX-D6** *(approved; modified by JX-D13)* **A method opts in to a `cwd` from a parameter with `cwdFromParameter: true`.**
  This completes `EX-D2` point 3. A method that sets `cwdFromParameter: true` (a boolean next to `cwd` in the
  method's binding) may use a `cwd` whose placeholder names a parameter. Without it, a file whose `cwd` placeholder
  names a parameter is skipped with a logged warning, as before. The key is only for a method; the instance's
  `workDir` entry is not affected.

- **JX-D7** *(approved)* **The declared errors of the process shim are made as in the HTTP shim.**
  This completes `EX-D7` and `JX-D3` point 3 for the Java proxy, as `JP-D10` does for the HTTP shim. An error named
  in `exitCodes.errors`, in a `patterns` entry or in `error` of `error-if-nonempty` is the generated class
  `<package of the contract>.<name>Exception`. The shim calls its public constructor and gives each declared field
  null, or the zero of a primitive, since stderr is not a document with fields. The generated class has a fixed
  message, so the shim sets as its cause a `ProcessShimFailureException` with the exit code and stderr as its message.
  A class that cannot be made, or that the method does not declare (and is not unchecked), raises
  `ProcessShimFailureException`.

- **JX-D8** *(approved)* **How a service is shared, its ports and its Java object.**
  This completes `EX-D4` point 3, `EX-D8` and `JX-D4`, which leave open how the shim learns of `shared: false` (the
  requirer is `P-C10`) and what makes two users one.
  1. A service component has one more config entry, `shared` (optional flag, `true`), listed by `describe`. Each
     `start` of an instance is one user of a process. Instances of one component whose effective config is equal
     (`shared` apart) and whose `shared` is `true` use one process, which the shim starts for the first and ends when
     the last of them is stopped. An instance with `shared: false` has its own process. `restart` and `reconfigure`
     of an instance restart the process of that instance only when no other instance uses it; otherwise
     `reconfigure` with a changed config moves the instance to the process of the new config.
  2. `{port}` and `{port.<name>}` are free local ports that the shim picks when it launches. With no `ports` list,
     `{port}` is one port; with `ports`, `{port}` is the first of the names.
  3. `resolve` of a service instance gives the object of the `javaInterface` key of the file (`JP-D7`), a proxy whose
     `endpoints()` returns the `exports` with their placeholders filled; the file must name the `Service` class that
     the host generated, since the shim has no class of it.

- **JX-D9** *(approved)* **The process shim marshals Optional, enum keys, any and overloads.**
  The process shim marshals values as the HTTP shim does (`JP-D15`), where it turns Java values into the JSON of stdin
  and the result (`P-C13` requests 3, 5, 7 and 8):
  1. `Optional<T>` is absent when empty, and an absent value is an empty `Optional` where the type says so.
  2. A map keyed by an enum is an object whose keys are the names, and an unknown name is `TengriInvalidCallException`.
  3. An `any` is the envelope `{type, value}` of `TengriAny` (`JH-D32`).
  4. A proxy finds the binding of a method by the schema name of its `@ContractMethod` (`JH-D30`).

- **JX-D10** *(approved)* **The process shim makes an error with a message, a cause and a family.**
  The shim makes the declared error of an exit code or a stderr pattern as `EX-D10` says (`P-C13` requests 2 and 9):
  1. It uses the constructor of the error whose last parameter is a `Throwable` (`JH-D28` point 6), with the fields read
     from JSON on stderr, the message of `EX-D10` point 2 and the failure with the stderr as the cause.
  2. An error that extends an error that the method lists is allowed (`ES-D16` point 4).
  3. A failure that nothing maps is the failure of the shim, as before (`EX-D7` point 4).

- **JX-D11** *(approved; modified by EX-D15, JH-D49; revised 2026-12-30)* **The process shim makes a child of a returned instance and asks for capabilities.**
  The shim implements `EX-D11` and `EO-D23` (`P-C13` requests 4 and 6):
  1. For a method whose result has `encoding: handle`, the shim reads the handle, and makes a child instance
     (`EO-D35`) whose methods run the nested `methods`, in which `{handle}` is the handle. It registers it with
     `parentInstanceId`.
  2. `stop` of the child runs the `release` command when there is one. `restart` and `reconfigure` of it raise
     `NotRestartable`.
  3. When the contract has `instanceCapabilities`, the shim runs the `capabilities` method of the binding after `start`
     (before it returns), `restart` and `reconfigure`, and after the start of a child. A binding that does not map it
     gives no answer.

- **JX-D12** *(approved; modifies JX-D1, JX-D2)* **The folder lists of the process shim follow the rule of every list.**
  This is for the process shim what `JP-D18` is for the HTTP shim (`P-C18`): `folders` and `programSearchPath` are
  read with `ConfigTexts.decode` (`EO-D43`), with the same escapes, the same forward slash and the same
  `ConfigInvalid` for a bad escape.

- **JX-D13** *(approved; modifies JX-D1, JX-D5, JX-D6)* **The process shim raises a fault and no longer skips a file.**
  This applies `EO-D47` to the process shim and replaces the skips with a logged warning (`P-C36`):
  1. A file with a component id and a contract id but no `binding` map with `methods` or `service` (`JX-D1`), with both
     (`JX-D5`), or with a `cwd` placeholder that names a parameter and no `cwdFromParameter` (`JX-D6`), is a failing
     candidate.
  2. A `*.yaml` file with no descriptor makes `discover` raise `DiscoverFailed` (`JX-D1`), as does a file that gives no
     component id or no contract id.
  3. The second file with one component id (`JX-D1`) is a failing candidate when its contract id differs from the
     winner's. Where it is the same is left to `P-C39` point 1.
  4. A folder or a file that cannot be read is reported to the host and read again at the next scan (`EO-D47` point 3).

## Questions

- **JX-Q1** *(done; by JX-D6)* **How a binding opts in to a working directory taken from a parameter.**
  `EX-D2` point 3 says the binding must opt in, but no key is defined. Found during `JX-I4`.

- **JX-Q2** *(done; by EX-D4)* **A service component and the capabilities call.**
  A service component in the process shim never answers `capabilities`, because `ServiceProxy` handles only `endpoints`.
  Should a service binding be able to map `capabilities`, or is a contract with `instanceCapabilities` refused for
  a service? Found during `JX-I9` (`P-C13`).
