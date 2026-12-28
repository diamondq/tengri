# P-C9 A Java shim for plugins that are local executables

Summary: P-C9 Status: open Scope: project Desc: Add a language-neutral process binding that maps the methods of a plugin interface to the command line, environment, stdin, stdout, stderr and exit code of a local executable, and a Java shim that reads it, so a host calls a program such as `docker run` or `python my_script.py` through an ordinary interface.

- *Created:* 2026-12-27
- *Spawned:*

Source: the user's request of 2026-12-27 for a shim that calls a local executable (such as `docker run --rm ubuntu bash
echo Hi` or `python3 my_python.py`), like the HTTP shim (`P-C7`), and the user's agreement on the design thoughts below.

## Why

The shims so far run a plugin in the host's process (`P-C4`, `P-C6`) or reach a server over HTTP (`P-C7`). Many useful
tools are neither: a command-line program that takes arguments and environment variables, reads stdin, writes a result
to stdout and reports failure by its exit code and stderr. The host must see such a program as one interface, the same
as an embedded, JAR or HTTP plugin of that interface (`EO-D3`: where a plugin runs is the shim's business).

## Direction already set

1. **Two pieces, as in `P-C7`.** The host sees only the interface. The program is described by a process binding, a
   YAML file kept with the plugin descriptor (`ES-D6`) in one file per plugin, so that the two cannot drift apart. The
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
7. **Limits.** Each method has a `timeoutSeconds` with a kill of the whole process tree, a `workingDir`, and a cap on
   the size of the captured output.
8. **Health check** is a command and an `ok`, as in `EH-D4` (for example `docker version`).
9. **Portability.** The executable (and any interpreter) is a config entry of the plugin (`{config.python}`), not
   written into the binding, since `python3` and a `.cmd` launcher differ by machine and a program may run in WSL.
10. **Java.** A new module `tengri-java-shim-process` in `java/shims/tengri-java-shim-process` (`JH-D8`), with a proxy
    that implements the Java interface, as `JH-D17` allows. Tests run small real programs (the JDK's own `java` and
    a test helper), with no external tool needed.

## Scope

- New subsystems in `README.md`: one in layer `E` for the process binding (next to `http-binding/`) and one in layer
  `J` for the Java process shim. Their prefixes are chosen when the change is accepted.
- The binding format, with a documented shape, and a manual page.
- The Java shim, its module and its tests.
- A small example binding, used by the tests.

## Not in this change

- Sandboxing beyond what the command itself does: the shim only runs the process, and `docker run` in the command
  array already covers the container case.
- Long-lived or interactive processes with a stdin/stdout protocol (a persistent worker), which is another shim.
- Streaming stdout line by line; the capabilities leave room for it later.
- Shims of other languages.

## Questions to settle when accepted

1. *(todo)* Which subsystem prefixes and folders? A proposal: `EX-` for the process binding (layer `E`, folder
   `process-binding/`) and `JX-` for the Java process shim (layer `J`, folder `java-process-shim/`), and the
   module name `tengri-java-shim-process`.
2. *(todo)* Does the shim only run the process, or offer optional wrappers (docker, firejail)? A proposal: it only
   runs the process.
3. *(todo)* Are persistent, interactive processes in scope? A proposal: no.
4. *(todo)* Is `error-if-nonempty` on stderr off by default? A proposal: yes, `ignore` is the default, since many tools
   print warnings to stderr and still succeed.
5. *(todo)* Does the child get a minimal environment by default, or the host's environment? A proposal: a minimal one,
   plus the mapped entries, with an explicit way to inherit.
6. *(todo)* How are the details written: how a group of arguments is left out for an absent optional parameter, the
   `file` result, and the stderr patterns? This needs a worked example (a Python script and a `docker run`) before
   the format is fixed.
