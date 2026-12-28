<!-- covers: EX-I1, EX-D1, EX-D2, EX-D3, EX-D4, EX-D5, EX-D6, EX-D7, EX-D8, EX-D9, JX-D1, JX-D2, JX-D3, JX-D4, JX-D5, JX-D6, JX-D7, JX-D8 -->
# Writing a plugin as a local program (the process binding)

A plugin can be a program that runs on the host, such as a Python script, a `docker run` or a container that serves a web
page. The plugin is one YAML file, `<pluginId>.yaml`, in a folder that the process shim (`tengri-java-shim-process`)
reads. The file holds the descriptor of the plugin and the binding, which says what command each method of the interface
runs and how the output of the program becomes the result or an error. A `service` binding describes one program that
keeps running for the life of the instance. The file is declarative: it is data, not a script, and the shim only runs the
process. It has no wrappers (no `docker` or `firejail` of its own): a `docker run` is just the command list.

The shim is configured with one entry, `folders`: one folder on each line. It reads the `*.yaml` files of each folder, not
those of its sub-folders. When two files have one plugin id, the first by the order of `folders` and then by file name
wins. A file that breaks a rule of this page is not a plugin: the shim skips it with a logged warning.

## The plugin file

| Key | Meaning |
|---|---|
| `pluginId` | required: the plugin id (letters, digits, `.`, `_` and `-`) |
| `interfaceId` | required: the id of the YAML interface that the plugin implements |
| `capabilities` | optional: a map of names to a boolean, a whole number, a text or a list of texts |
| `defaults` | optional: default values of config entries (a text, a whole number or a boolean) |
| `binding` | required: a map with `program`, optional `health`, and either `methods` or `service` |
| `javaInterface` | optional, for the Java shim only: the fully qualified name of the Java interface |
| `adapter` | optional, for the Java shim only: the fully qualified name of an adapter class |

A `binding` that has both `methods` and `service`, or neither, is skipped. The Java interface is compiled with
`-parameters`, because the placeholders and groups name the parameters of a method by their Java names. A method plugin that
names neither `javaInterface` nor `adapter` has no Java object. A service plugin must name `javaInterface`: the `Service`
class that the host generated from `tengri-interfaces`.

## The program and its resolution

```yaml
binding:
  program: {name: python, config: python}
```

`program.config` names the config entry that holds the program. The command of a method is then `args`, a list that does
not hold the program, so a binding cannot name another executable. The shim resolves the program once, when an instance
starts, in this order:

1. an absolute path in the config entry;
2. a bare name, searched in the folders of the entry `programSearchPath` (one folder on each line);
3. a bare name, searched in the `PATH` of the host, only when the entry `inheritPath` is `true` (it is `false` unless set).

On Windows the search tries the extensions of `PATHEXT`, but a `.cmd` or `.bat` file is refused, so that nothing goes
through `cmd.exe`. A program that is not found, or is refused, is a config error of the program entry when the instance
starts. A command is always a list of arguments that are launched directly, never a shell string.

## The config entries of a plugin

`describe` lists these entries:

| Entry | Meaning |
|---|---|
| the one that `program.config` names | required text: the program |
| `workDir` | optional text: the working directory of the program, which must be a folder |
| `programSearchPath` | optional: the folders searched for a bare program name |
| `inheritPath` | optional flag, `false`: whether the `PATH` of the host is searched |
| `shared` | a service plugin only, optional flag, `true`: see below |
| each `{config.name}` that the binding uses | required text; secret when it is used only in the value of an `env` entry |

The `defaults` of the file give the default of any entry. A name in `defaults` that is no entry is ignored with a logged
warning, as is a config entry that is given and is not an entry.

When an instance starts, a binding with a `health` runs it: `health` is a map with `args` (with the placeholders of
`{config.name}`, `{tempDir}` and `{instanceId}`), `ok` (a list of whole numbers, `[0]` when absent) and `timeoutSeconds`
(10 when absent), and the shim runs it with the resolved program. A health command that does not end well makes the start
fail. A binding with no `health` only needs the program to resolve.

## The placeholders and the groups of `args`

An argument is a text, or a group. **A number in `args` must be quoted** (`"3"`, not `3`), because an item is a text or a
group, and a file with an unquoted number is skipped. Write a port or a count as `"8080"`.

A placeholder is `{name}` and is filled inside one argument. It never splits the argument, so a value that holds spaces,
quotes or `--` stays one argument. A name starts with a letter, so `{{.Server.Version}}` of a `docker --format` is not a
placeholder.

| Placeholder | Value |
|---|---|
| `{name}` | the parameter `name` of the method |
| `{config.name}` | the config entry `name` |
| `{tempDir}` | the temporary directory of the call (see `cwd`) |
| `{callId}` | an id of the call, in lowercase letters, digits and `-` |
| `{instanceId}` | the id of the instance, in the same characters |
| `{port}`, `{port.name}` | a service only |

A file parameter passes as its path; a relative path resolves against the working directory.

A group is `{when: <parameter>, args: [...]}` or `{unless: <parameter>, args: [...]}`. A `when` group is kept when the
parameter is present (not null, and for a flag, true), and left out whole otherwise. `unless` is the opposite. A
placeholder of an optional parameter outside a group of it is an error found when the shim loads the file, so a method never
runs with a lone `--language`. In the Java shim, a parameter is optional when it is a `Long`, `Double` or `Boolean`, or when a
group names it. When the Java interface of the file is known, a placeholder that is no parameter of the method is also an
error.

## `env`, `cwd` and the temporary directory

`env` is a map of names to values with placeholders. A value may come from a parameter, but a name may not. The child gets a
minimal environment (on Windows `SystemRoot`, `SystemDrive`, `TEMP` and `TMP`; the `PATH` only with `inheritPath`) plus
these entries, never the environment of the host. An entry whose value uses an absent parameter is left out.

The working directory is the `cwd` of the method, else the `workDir` entry of the instance, else a fresh temporary
directory of the call, which is `{tempDir}` and is deleted after the call. The working directory of the host is never
inherited. A `cwd` must be an absolute folder after its placeholders are filled. A `cwd` may name a parameter only when the
method sets `cwdFromParameter: true`; a file without it, whose `cwd` names a parameter, is skipped.

## `stdin`

`stdin` has an `encoding`:

- `none` (the default): nothing is written;
- `bytes`: the parameter `param`, a byte array, sent as it is;
- `text`: the parameter `param`, a text, sent in UTF-8;
- `json`: either `param` (the value of the parameter as JSON) or `fields`, a map whose text values may use placeholders. A
  text that is exactly one placeholder of a parameter keeps the type of the parameter, and its field is left out when the
  parameter is absent.

The shim writes stdin in a thread of its own and closes the stream. A bytes or text parameter that is absent sends nothing.

## The result

`result` has an `encoding`. The output is read only when the exit code is in `ok`.

| Encoding | The result |
|---|---|
| `text` | stdout as a text (UTF-8); the method returns a text |
| `bytes` | stdout as it is; the method returns a byte array |
| `json` | stdout as a JSON document, or the part at the dotted `path` (`result` or `a.b`); the type of the method's return value |
| `none` | no result; the method returns nothing or null |
| `file` | the file `path` that the program wrote, read `as` `bytes`, `text` or `json` |

A `file` path may use placeholders. It must resolve inside `{tempDir}` or the working directory, and a `..` or a link that
leaves them is a failure of the shim. The shim reads the file before it deletes `{tempDir}`. A missing file is a failure of
the shim that names the path and holds the tail of stderr.

## Limits

`timeoutSeconds` and `maxOutputBytes` (the bytes of stdout and stderr together) are whole numbers above zero; with none, a
call has no limit. A call that passes either is ended with its whole process tree and is a failure of the shim.
`timeoutStop` is an optional command, run with the resolved program before the kill, for a program that does not stop with
its client, such as `docker stop`.

## The failures

`exitCodes` has `ok`, a list (`[0]` when absent), and `errors`, a map from an exit code to an error that the method
declares. `stderr` has a `policy`:

- `ignore` (the default): stderr is not an error;
- `error-if-nonempty`: a stderr that is not empty after a success raises the error named in `error`, which is required for
  this policy and not allowed with another;
- `patterns`: a list of `{match: <regex>, error: <declared error>}`. A `match` is a search in stderr, and the first match
  wins.

The order: after a failure (an exit code not in `ok`), the patterns are checked first and win over `errors`; after a
success, `error-if-nonempty` is checked. A `match` must be a valid regex in the portable subset of Java, Python and Rust
`regex`: a look-behind, a back-reference, an atomic group or a possessive quantifier skips the file.

A declared error reaches the caller as the class `<package of the interface><name>Exception` of the Java interface,
with each of its fields null or zero. Its cause is a `ProcessShimFailureException` with the exit code and stderr as its
message. A class that cannot be made, or that the method does not declare, is a `ProcessShimFailureException`.

A failure that nothing maps is a `ProcessShimFailureException` of the shim itself, with the exit code (if any) and the tail
of stderr: a non-zero exit, a launch failure, a timeout, a passed limit and a missing file.

## A method example

This file runs the JDK `java` launcher on a small helper class of the tests. It shows the groups, a quoted number, `env`,
`cwdFromParameter`, the results `text`, `json` with a `path` and `file`, an exit code that maps to an error and a stderr
pattern. The tests of the module load it.

```yaml
pluginId: tool-example
interfaceId: Tool
javaInterface: com.diamondq.tengri.shim.process.ToolApi
binding:
  program: {name: java, config: java}
  health:
    args: [-version]
    ok: [0]
  methods:
    run:
      args:
        - -cp
        - "{config.cp}"
        - com.diamondq.tengri.shim.process.ToolHelper
        - args
        - "{first}"
        - "--second={second}"
        - {when: flag, args: [--flag, "{second}"]}
        - {unless: flag, args: [--noflag]}
        - {when: number, args: [--number, "{number}"]}
        - "3"
      timeoutSeconds: 60
      maxOutputBytes: 65536
      result: {encoding: text}
    env:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, env]
      env:
        TOOL_LABEL: "{config.label}"
        TOOL_PARAM: "{param}"
      result: {encoding: text}
    inFolder:
      cwd: "{folder}"
      cwdFromParameter: true
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, cwd]
      result: {encoding: text}
    text:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, cat]
      stdin: {encoding: text, param: text}
      result: {encoding: text}
    count:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, json]
      result: {encoding: json, path: count}
    fileText:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, write, "{tempDir}/out.txt", hello]
      result: {encoding: file, path: "{tempDir}/out.txt", as: text}
    failing:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, fail, "7", "the input was bad"]
      exitCodes:
        ok: [0]
        errors: {7: BadInput}
    detailed:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, fail, "1", "unknown detail"]
      stderr:
        policy: patterns
        patterns:
          - {match: "unknown (detail|field)", error: Detailed}
```

## Example: a Python script

A script that reads audio on stdin and prints JSON. `language` and `timestamps` are optional, so each is in a group. The
config entries are `python`, `script`, `workDir` and `modelDir`; `modelDir` is secret, since it is used only in an `env`
value. Exit code 2 is the declared error `UnsupportedLanguage`. The tests load this file and check its config entries; they do
not run Python.

```yaml
pluginId: py-transcriber
interfaceId: Transcriber
binding:
  program: {name: python, config: python}
  health:
    args: [--version]
    ok: [0]
  methods:
    transcribe:
      cwd: "{config.workDir}"
      args:
        - "{config.script}"
        - {when: language, args: [--language, "{language}"]}
        - {when: timestamps, args: [--timestamps]}
      env:
        MODEL_DIR: "{config.modelDir}"
      stdin: {encoding: bytes, param: audio}
      timeoutSeconds: 120
      maxOutputBytes: 1048576
      exitCodes:
        ok: [0]
        errors: {2: UnsupportedLanguage}
      stderr: {policy: ignore}
      result: {encoding: json, path: result}
```

## Example: `docker run`

A one-shot container that reads text on stdin and writes a WAV file into a mounted directory. The result is that file, read
as bytes from `{tempDir}`. Killing the `docker` client does not stop the container, so `timeoutStop` runs `docker stop` with
the id of the call. A stderr that matches `unknown voice` is the declared error `UnknownVoice`, and exit code 64 is
`InvalidText`. The tests load this file and check its config entries; they do not run Docker.

```yaml
pluginId: docker-tts
interfaceId: TextToSpeech
binding:
  program: {name: docker, config: docker}
  health: {args: [version, --format, "{{.Server.Version}}"], ok: [0]}
  methods:
    synthesize:
      args:
        - run
        - --rm
        - -i
        - --name
        - "tengri-{callId}"
        - --network
        - none
        - -v
        - "{tempDir}:/out"
        - {when: voice, args: [-e, "VOICE={voice}"]}
        - "{config.image}"
        - --output
        - /out/speech.wav
      stdin: {encoding: text, param: text}
      timeoutSeconds: 300
      timeoutStop: [stop, "tengri-{callId}"]
      exitCodes:
        ok: [0]
        errors: {64: InvalidText}
      stderr:
        policy: patterns
        patterns:
          - {match: "unknown voice", error: UnknownVoice}
      result: {encoding: file, path: "{tempDir}/speech.wav", as: bytes}
```

## The service binding

A binding with `service` in place of `methods` describes one program that runs for the life of the instance. It uses the
program resolution of a method and the rules of its `args`, `env` and `cwd`, but a service has no parameters. A service
plugin implements the `Service` interface of `tengri-interfaces`, which has one method, `endpoints()`, that returns a map of
text to text.

| Key | Meaning |
|---|---|
| `ports` | optional: a list of names, which gives `{port.<name>}`; `{port}` is the first name, or the one port when there is no list |
| `launch` | required: `args` (required), `env` and `cwd` |
| `ready` | what to wait for before the start returns (below) |
| `stop` | optional: `args`, a command run with the resolved program, and `graceSeconds` (10) |
| `exports` | a map of text to text with placeholders: what `endpoints()` returns |
| `restartPolicy` | `never` (the default) or `on-failure` |

The placeholders of a service are `{config.name}`, `{tempDir}`, `{instanceId}`, `{port}` and `{port.<name>}` of a name in
`ports`. The shim picks the free local ports when it launches the process. There is a small race between the pick and the
launch, which the `ready` check shows as a failure.

### `ready`

`ready` has exactly one of these keys, with `timeoutSeconds` (60) and `intervalMillis` (250) next to it:

| Key | Ready when |
|---|---|
| `health` | the command `{args, ok, timeoutSeconds}` ends with a code in `ok` (`[0]` when absent) |
| `tcp` | `{port: "{port}"}`: a connection to `127.0.0.1` on that port is accepted |
| `http` | `{url, ok}`: a request to the URL gets a status in `ok` (`[200]` when absent) |
| `stdout` | `{pattern: <regex>}`: a line of stdout or stderr matches the regex (the portable subset) |

A service with no `ready` is started without a wait. The `http` check is plain HTTP: a `url` must start with `http://`, and a service that needs TLS uses `health` or `tcp`. A
check that does not succeed in `timeoutSeconds`, or a process that exits first, makes `start` fail with the tail of the output
of the process. The shim keeps the last 200 lines of stdout and stderr for that.

### Stop, restart and shared processes

`stop` runs its command, then the shim waits `graceSeconds`, then it ends the whole process tree, gently and then
forcibly. With no `stop` it goes straight to the process tree. A start that fails leaves no process behind, and a shutdown
hook of the JVM ends the processes that the shim started.

With `restartPolicy: never`, a process that exits while the instance runs fails the next call of `endpoints()` with the tail
of its output. With `on-failure`, a process that exited with a code other than 0 is launched again by that call (with new
ports); one that exited with 0 fails the call.

The config entry `shared` (`true` by default) says whether other instances may use the process. Instances of one plugin
whose config is equal (`shared` apart) and whose `shared` is `true` use one process, which the shim starts for the first and
ends when the last of them is stopped. An instance with `shared: false` has its own process. `{instanceId}` in a shared
process is the id of the first instance.

## Example: a docker image that is a web server

The container exposes an HTTP server on port 8880. The shim picks the port on the host, and the file maps it. `ready` waits
for `/health`; `stop` runs `docker stop` with the instance id; `exports` gives the base URL to a host that asks for
`endpoints()`. The tests load this file and check its config entries; they do not run Docker.

```yaml
pluginId: docker-kokoro-service
interfaceId: Service
binding:
  program: {name: docker, config: docker}
  service:
    launch:
      args:
        - run
        - --rm
        - --name
        - "tengri-{instanceId}"
        - -p
        - "127.0.0.1:{port}:8880"
        - "{config.image}"
    ready:
      http: {url: "http://127.0.0.1:{port}/health", ok: [200]}
      timeoutSeconds: 120
      intervalMillis: 500
    stop:
      args: [stop, "tengri-{instanceId}"]
      graceSeconds: 10
    exports:
      baseUrl: "http://127.0.0.1:{port}"
    restartPolicy: on-failure
```

## A service example that runs

The same shape with a small web server that the tests start, so the tests run it, share it between two instances and stop
it. It names its port with `ports`.

```yaml
pluginId: web-example
interfaceId: Service
javaInterface: com.diamondq.tengri.shim.process.ServiceApi
binding:
  program: {name: java, config: java}
  service:
    ports: [http]
    launch:
      args:
        - -cp
        - "{config.cp}"
        - com.diamondq.tengri.shim.process.ToolHelper
        - serve
        - "{port.http}"
    ready:
      http: {url: "http://127.0.0.1:{port.http}/health", ok: [200]}
      timeoutSeconds: 30
      intervalMillis: 100
    exports:
      baseUrl: "http://127.0.0.1:{port.http}"
    restartPolicy: on-failure
```
