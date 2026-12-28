# Process Binding

The language-neutral description of how the methods of a plugin interface map to the command line, environment, stdin,
stdout, stderr and exit code of a local executable, and of a `service` that is one process kept for the life of an
instance. It is kept in one file with the descriptor of the plugin. Every language's process shim reads the same file.

*Depends on:* Interface Schema, HTTP Binding.
*Used by:* nothing.

## Decisions

- **EX-D1** *(approved; settles P-C9 questions 2 and 3)* **A binding only runs a process.**
  A plugin that is a local executable is one YAML file, `<pluginId>.yaml`, that holds the descriptor of the plugin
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

- **EX-D4** *(approved; settles P-C9 questions 8 and 9)* **The service binding and the Service interface.**
  1. A binding with `binding.service` in place of `binding.methods` describes one process that runs for the life of
     the instance. It uses the program resolution, `cwd`, `env` and argument rules of a method.
  2. A plugin with a service binding implements the `Service` interface, which tengri defines in `tengri-interfaces`
     (`JH-D15`). It has one method, `endpoints()`, that returns a map of text to text, and nothing else.
  3. When two plugins require the same service, the shim keeps one process and counts its users, and stops it when
     the last releases it; `shared: false` in the requirer gives it its own process.
  4. How an HTTP plugin declares and uses a service (`requires`) is not settled here (`P-C10`).

## Questions

- **EX-Q1** *(blocked; by EX-R1)* **The details of the binding format.**
  How is a group of arguments left out for an absent optional parameter, and how are the `file` result, the stderr
  patterns, and the `ready` checks and `exports` of a service written? It needs the worked examples of `EX-R1`.

## Research

- **EX-R1** *(todo)* **Worked examples of the binding details.**
  Write worked examples for a Python script, a `docker run`, and a docker image that exposes a web server as a
  service, to fix how a group of arguments is left out for an absent optional parameter, the `file` result, the
  stderr patterns, and the `ready` checks and `exports` of a service.
