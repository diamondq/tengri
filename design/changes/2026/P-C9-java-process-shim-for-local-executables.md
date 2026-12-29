# P-C9 A Java shim for components that are local executables

Summary: P-C9 Status: done Scope: project Desc: Add a language-neutral process binding that maps the methods of a contract to the command line, environment, stdin, stdout, stderr and exit code of a local executable, and a Java shim that reads it, so a host calls a program such as `docker run` or `python my_script.py` through an ordinary contract. A second kind of binding, a service, runs one process for the life of an instance and publishes where it can be reached, so that another shim (the HTTP shim) can use a server that this shim launched.

- *Created:* 2026-12-27
- *Outcome:* The language-neutral process binding (`EX-D1` to `EX-D8`) and the Java process shim `tengri-java-shim-process` (`JX-D1` to `JX-D4`, `JX-I1` to `JX-I6`) are built and tested, with the manual page and example bindings (`EX-I1`). A method maps to the command line, environment, stdin, stdout, stderr and exit code of a local program. A `service` binding runs one process for the life of an instance and publishes `endpoints()` through the `Service` contract. The HTTP shim uses such a service through `requires` (`P-C10`).
- *Spawned:* `EX-D1`, `EX-D2`, `EX-D3`, `EX-D4`, `EX-D5`, `EX-D6`, `EX-D7`, `EX-D8`, `JX-D1`, `JX-D2`, `JX-D3`, `JX-D4`, `EX-Q1`, `EX-R1`, `JX-I1`, `JX-I2`, `JX-I3`, `JX-I4`, `JX-I5`, `JX-I6`, `EX-I1`, `P-C10`

Source: the user's request of 2026-12-27 for a shim that calls a local executable (such as `docker run --rm ubuntu bash
echo Hi` or `python3 my_python.py`), like the HTTP shim (`P-C7`), and the user's agreement on the design thoughts below.

## Why

The shims so far run a component in the host's process (`P-C4`, `P-C6`) or reach a server over HTTP (`P-C7`). Many useful
tools are neither: a command-line program that takes arguments and environment variables, reads stdin, writes a result
to stdout and reports failure by its exit code and stderr. The host must see such a program as one contract, the same
as an embedded, JAR or HTTP component of that contract (`EO-D3`: where a component runs is the shim's business).

## Direction already set

1. **Two pieces, as in `P-C7`.** The host sees only the contract. The program is described by a process binding, a
   YAML file kept with the component descriptor (`ES-D6`) in one file per component, so that the two cannot drift apart. The
   binding is declarative, with no scripting, and language-neutral (`EO-D1`). A program that does not fit is served by
   an adapter class (`JP-D4`).
2. **Arguments are an array, never a shell string.** A method's `command` is a list of arguments launched directly
   (`ProcessBuilder`), with no shell. A placeholder (`{param}`, `{config.name}`) is substituted inside one argument and
   cannot split it or inject another. An argument, or a group of arguments, can be left out when an optional
   parameter is absent. The binding file is trusted code, so bindings come only from the trusted folders of the
   shim's config, and a test of its own shows that a parameter value cannot inject an argument.
3. **Environment.** `env` maps variable names to values with placeholders. The environment policy is explicit: by
   default the child gets a minimal environment plus the mapped entries, and not the host's whole environment.
4. **stdin** is the counterpart of the HTTP `body`: a parameter sent as text or bytes, or a JSON document made from
   fields.
5. **The result** is made from stdout with an `encoding`: `text`, `json` (the whole document or a dotted `path`),
   `bytes` or `none`, and possibly `file` (the program writes a file whose path the binding names with a placeholder).
6. **Failures.** `exitCodes` has an `ok` list (`0` when absent), and `errors` maps an exit code to a declared error
   (`ES-D4`), as the HTTP binding maps a status. A `stderr` policy per method is `ignore` (the default),
   `error-if-nonempty`, or patterns that map to declared errors. A failure that nothing maps (a non-zero exit, a
   launch failure, a timeout) is the shim's own failure (`JP-D3`), with stderr as its message.
7. **Limits.** Each method has a `timeoutSeconds` with a kill of the whole process tree and a cap on the size of the
   captured output.
8. **Working directory is a binding.** A method's `cwd` is a value with placeholders (`{config.workDir}`,
   `{tempDir}`), as the arguments and `env` are. The instance has a `workDir` config entry as the default, and
   the binding's `cwd` overrides it per method. When neither is given, the shim makes a fresh temporary directory for
   the call, exposes it as `{tempDir}` (a safe place for a `file` result) and deletes it afterwards; the host's own
   working directory is never inherited. The directory must exist, or the call fails before launch as a shim failure.
   A file reference (`ES-D8`) is a shared local path and passes through as it is; a relative one resolves against
   `cwd`. A `cwd` that comes from a parameter is a path-traversal risk, so it is allowed only when the binding opts in,
   and by default `cwd` comes from config.
9. **Health check** is a command and an `ok`, as in `EH-D4` (for example `docker version`).
10. **Portability.** The executable (and any interpreter) is a config entry of the component (`{config.python}`), not
   written into the binding, since `python3` and a `.cmd` launcher differ by machine and a program may run in WSL.
11. **Resolving the program.** The host's `PATH` is unknown (a service may have a minimal one), so the binding names
   the program by a logical name tied to a config entry (`program: {name: python, config: python}`), and the shim
   resolves it in this order: (1) an absolute path in that config entry, which always wins; (2) a bare name searched
   in `programSearchPath`, a list of directories in the config, which does not depend on the host's `PATH`; (3) the
   host's `PATH`, only when the config says `inheritPath: true` (off by default). On Windows the search tries
   `PATHEXT` (`.exe`, `.cmd`, `.bat`). The shim resolves once at `start`, fails early with a clear shim failure when
   the program is not found (`describe` reports it as a config problem), and keeps the resolved path in the instance;
   the health check runs with it. A `.cmd` or `.bat` is run through `cmd.exe`, which brings back shell quoting and
   injection, so it is refused unless the binding opts in; the real `.exe` is preferred.
12. **A second kind of binding: `service`.** The same shim, in the same module, also reads bindings that have
    `binding.service` in place of `binding.methods`. A service binding describes one process that runs for the life of
    the instance (a docker image that exposes a web server, say), and the shim handles it with the same program
    resolution, `cwd`, `env`, argument and kill rules as a method. It is not a separate shim: the shim reads whichever
    key is present, and both kinds are components with the same `start`, `stop`, `restart` and `running`
    (`EO-D3`, `EO-D14`).
13. **What a `service` has.** `launch` (the command, as in a method), `ready` (when the service is usable: the health
    command, a TCP port that accepts connections, an HTTP URL that answers OK, or a stdout pattern, each with a
    timeout), an optional `stop` command (run with the resolved program; docker needs `docker stop {containerName}`,
    because killing the `docker` client does not stop the container) and `exports`, a map of named values that the
    instance publishes (`baseUrl: "http://127.0.0.1:{port}"`). The shim allocates the placeholders `{port}`, a free
    port, and `{instanceId}`, so that a launch can name its container (`--name tengri-{instanceId}`).
14. **The `Service` contract.** A service component implements a small contract that tengri itself defines in
    `tengri-schemas` (`JH-D15`), with one method, `endpoints()`, that returns the exports. The host, or another
    shim, sees only that contract.
15. **Lifecycle of a service.** `start` launches the process, waits for `ready` and fails when it times out
    (`EO-D14` point 7). `stop` runs the stop command, then a graceful kill, then a forced kill after a grace period.
    `restart` restarts the process. If two components require the same service, the shim keeps one process and counts its
    users, and stops it when the last user releases it (`shared: false` in the requirer gives it its own process). A
    JVM shutdown hook stops the services that the shim started, and a launch with `--rm` and a unique name leaves no
    orphan that cannot be found after a crash of the host. The shim keeps the last lines of stdout and stderr in a ring
    buffer; if the process exits while the instance runs, the next call fails with a clear shim failure that includes
    that tail, and `restartPolicy` (`never` by default, or `on-failure`) says whether it restarts.
16. **The HTTP shim uses it, from its own change.** The HTTP shim never starts a process itself: an HTTP component that
    declares `requires` asks the `ComponentFinder` for the component that implements `Service`, starts it and reads
    `endpoints()` to fill `baseUrl` (`EO-D14` point 8). The `requires` entry and the handling of it are an expansion of
    the HTTP binding and of `JP-D3` (which says that the HTTP shim never starts the server), and belong to that
    expansion, not to this change. This change builds the `service` binding and the `Service` contract that it needs.
17. **Java.** A new module `tengri-java-shim-process` in `java/shims/tengri-java-shim-process` (`JH-D8`), with a proxy
    that implements the Java interface, as `JH-D17` allows. Tests run small real programs (the JDK's own `java` and
    a test helper), with no external tool needed.

## Scope

- New subsystems in `README.md`: one in layer `E` for the process binding (next to `http-binding/`) and one in layer
  `J` for the Java process shim. Their prefixes are chosen when the change is accepted.
- The binding format, with a documented shape, and a manual page.
- The `service` binding and the `Service` contract in `tengri-schemas`.
- The Java shim, its module and its tests.
- Small example bindings (a one-shot method binding and a service binding), used by the tests.

## Not in this change

- Sandboxing beyond what the command itself does: the shim only runs the process, and `docker run` in the command
  array already covers the container case.
- A long-lived process that the host talks to over stdin and stdout (a persistent worker with a protocol). A managed
  server that others reach over the network is in scope (a `service`).
- The `requires` entry of the HTTP binding and the HTTP shim's use of a service, which are the expansion of `JP-D3`.
- Monitoring the health of a running service beyond the `ready` check.
- Streaming stdout line by line; the capabilities leave room for it later.
- Shims of other languages.

## Questions to settle when accepted

1. *(done; by EX-D1)* Which subsystem prefixes and folders? A proposal: `EX-` for the process binding (layer `E`, folder
   `process-binding/`) and `JX-` for the Java process shim (layer `J`, folder `java-process-shim/`), and the
   module name `tengri-java-shim-process`.
2. *(done; by EX-D1)* Does the shim only run the process, or offer optional wrappers (docker, firejail)? A proposal: it only
   runs the process.
3. *(done; by EX-D1)* Are persistent, interactive processes with a stdin/stdout protocol in scope? A proposal: no. A managed
   service that is reached over the network is in scope (direction 12).
4. *(done; by EX-D2)* Is `error-if-nonempty` on stderr off by default? A proposal: yes, `ignore` is the default, since many tools
   print warnings to stderr and still succeed.
5. *(done; by EX-D2)* Does the child get a minimal environment by default, or the host's environment? A proposal: a minimal one,
   plus the mapped entries, with an explicit way to inherit.
6. *(done; by EX-D2)* What is the default for `cwd` when nothing is bound? A proposal: a fresh temporary directory per call,
   exposed as `{tempDir}` and deleted afterwards, and a parameter-supplied `cwd` only when the binding opts in.
7. *(done; by EX-D3)* Are `inheritPath` and the opt-in for `.cmd` and `.bat` in the first version? A proposal: `inheritPath` is
   in (off by default), and `.cmd` and `.bat` are refused in the first version, so that nothing goes through
   `cmd.exe`.
8. *(done; by EX-D4)* When two components require the same service, is it one process counted by its users, or one process per
   requirer? A proposal: one process, counted, with `shared: false` in the requirer for its own process.
9. *(done; by EX-D4)* What is the `Service` contract exactly (the type of `endpoints()`, and whether it also reports the
   state of the process)? A proposal: `endpoints()` returns a map of text to text, and nothing else.
10. *(done; by EX-D4)* How do the HTTP shim and its binding declare and use a service (`requires`)? A proposal: the HTTP
    expansion of `JP-D3` settles it, in its own change, and this change only provides the `service` binding.
11. *(done; by EX-Q1)* How are the details written: how a group of arguments is left out for an absent optional parameter, the
    `file` result, the stderr patterns, and the `ready` checks and `exports` of a service? This needs worked
    examples (a Python script, a `docker run`, and a docker image that exposes a web server as a service) before the
    format is fixed.
