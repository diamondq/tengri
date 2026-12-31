<!-- covers: JX-I26, JX-D12, EO-D43, JX-I29, EO-D52, JX-I24, JX-I22, EO-D37, EX-D20, EX-I1, EX-D1, EX-D2, EX-D3, EX-D4, EX-D5, EX-D6, EX-D7, EX-D8, EX-D9, EX-D10, EX-D11, EX-D13, EX-D14, JX-I15, JX-I16, JH-D35, EO-D35, JX-I11, JX-I12, JX-I13, EO-D30, JX-I14, ES-D15, EX-I2, JX-D1, JX-D2, JX-D3, JX-D4, JX-D5, JX-D6, JX-D7, JX-D8, EX-I3, EX-D15, JX-I17, EO-D33, EX-D16, EX-D17, JX-I18, JH-I68, JH-D46, ES-D30, EX-D18, JX-I19, JX-I20, EX-D19, EO-D36, JH-D49, JX-I21, JX-I23, EX-D21, EX-D22, JX-I27, JX-D13, EX-D23, EO-D47, JX-I28, ES-D39, JH-I86 -->
# Writing a component as a local program (the process binding)

A component can be a program that runs on the host, such as a Python script, a `docker run` or a container that serves a web
page. The component is one YAML file, `<componentId>.yaml`, in a folder that the process shim (`tengri-java-shim-process`)
reads. The file holds the descriptor of the component and the binding, which says what command each method of the contract
runs and how the output of the program becomes the result or an error. A `service` binding describes one program that
keeps running for the life of the instance. The file is declarative: it is data, not a script, and the shim only runs the
process. It has no wrappers (no `docker` or `firejail` of its own): a `docker run` is just the command list.

The shim is configured with one entry, `folders`: one folder on each line. It is read as a list of texts (`JX-D12`,
`EO-D43`): a line is not trimmed, an empty line is ignored, a newline in a name is written `\n` and a backslash is
doubled. Write a path with a forward slash on every system (`C:/data`); `C:\\data` is the same folder. A single
backslash before a character that is not an escape (`C:\data`) makes `configShim` raise `ConfigInvalid` for `folders`.
The entry `programSearchPath` follows the same rule. The shim reads the `*.yaml` files of each folder, not
those of its sub-folders. When two files have one component id, the first by the order of `folders` and then by file name
wins. A file that breaks a rule of this page is a failing candidate and is not skipped (see "A broken file").

## The component file

| Key | Meaning |
|---|---|
| `componentId` | required: the component id (letters, digits, `.`, `_` and `-`) |
| `contractId` | required: the full id of the YAML contract that the component implements, the namespace and the name (`com.diamondq.tengri.shim.Shim`, `ES-D30`); a file with another form, such as a short name, makes `discover` raise `DiscoverFailed` (see "A broken file") |
| `capabilities` | optional: a map of names to a boolean, a whole number, a text or a list of texts |
| `defaults` | optional: default values of config entries (a text, a whole number or a boolean) |
| `binding` | required: a map with `program`, optional `health` and `report`, and either `methods` or `service` |
| `javaInterface` | optional, for the Java shim only: the fully qualified name of the Java interface |
| `adapter` | optional, for the Java shim only: the fully qualified name of an adapter class |

### A broken file

A broken file is a failing candidate, and the shim no longer skips it with a logged warning (`JX-D13`, `EX-D23`, `EO-D47`):

- A file that gives a component id and a contract id and is broken is still listed by `discover`. `describe` and `start`
  of it raise `ComponentFailed`, and the reason names the file, the component and what is wrong. A file is broken when
  it has no `binding` map with `methods` or `service`, has both of them, has a `cwd` placeholder that names a parameter
  with no `cwdFromParameter: true`, has the placeholder of an optional parameter outside a group, has
  `error-if-nonempty` with no `error`, has a `match` that is not portable, has a nested method with a parameter named
  `handle`, has a `{found.<name>}` outside `exports` or of a name that `values` lacks, has a `report` beside `service`
  (refused, and the reason names the key `report`), has a `defaults` or `capabilities` of the wrong form, has
  `capabilities` that break a rule of the contract (`capabilityRules`, `ES-D25`, `ES-D39`; the reason names the rule), or has a
  component id that another file with another contract id already holds (the first by the order of `folders` and then by
  file name wins).
- A file that gives no component id or no usable contract id, and a `*.yaml` file with no descriptor (a file that is not
  YAML, is not a map, or has none of the keys), make `discover` raise `DiscoverFailed`, and the reason names the file.
  Remove or repair the file.
- A folder or a file that cannot be read now (it may be being copied) is reported to the listener of the host
  (`unreadable`) and read again at the next scan. Nothing raises.

A ref that two or more files define (the same component id and the same contract id) is listed once by `discover`, and
`describe` and `start` of it raise `ComponentFailed`, whose reason names every file that defines it, a broken one too. No
file wins, whatever the order of the folders (`EO-D52`). The same component id with another contract id is a separate ref,
as above.

The Java interface is compiled with
`-parameters`, because the placeholders and groups name the parameters of a method by their Java names. A method component that
names neither `javaInterface` nor `adapter` has no Java object. A service component must name `javaInterface`: the `Service`
class that the host generated from `tengri-schemas`.

### The capabilities of an instance

When the contract has `instanceCapabilities`, the binding may have a `report` entry (EX-D15, EO-D33). It sits under
`binding`, beside `methods` or `service` and not in them, and has the form of a method (`args`, `env`, `cwd`, `stdin`,
`timeoutSeconds`, `exitCodes`, `stderr` and `result`). Its one parameter is `described`, the typed record of the described
values (ES-D28), and its result is the typed record of the contract, in `json` (or none):

```yaml
binding:
  program: {name: python, config: python}
  report:
    args: [caps.py]
    stdin: {encoding: json, param: described}
    result: {encoding: json}
  methods: {}
```

The shim runs the `report` command with the described values after `start` (before it returns), `restart` and
`reconfigure`, and after the start of an instance for a handle, and its answer replaces the capability values of the instance (a null
answer leaves them). The contract has no method for it, so the entry is not listed in `methods`, and a method
`capabilities` in `methods` is an ordinary method and is not asked. A binding with no `report` gives no answer, and the
described values stand. A `report` whose result is not `json`, or one that takes a parameter other than `described`,
makes the file a broken file. A `report` that fails (the program fails, or its answer does not fit the
typed record of the contract) fails the call with `ComponentFailed` (EO-D30). A failed `start` releases the instance it
made. A failed `restart` or `reconfigure` keeps the old config, the old capability values and, for a service, a process
of the old config, so the instance still answers calls; it stops no other instance.

The top-level `capabilities` of the file stay the static values of the descriptor: they are the described values that the
shim sends in `described`, and what a host reads until an answer replaces them. A nested binding of a returned instance
(see below) may have its own `report`, which sits in the `result` of the method that returns the handle, beside
`encoding`, `methods` and `release` (EX-D17), and which the shim asks with the described values of the contract (EO-D36 point 4).

A service binding has no working `report`. A `report` beside `service` is refused: the file is a broken file, and the
reason names the key `report` (EX-D23). How a
service finds values that it only learns at run time, such as a port that the program chooses, is the `discover` command
of the service (EX-D21, see "`discover`" below).

## The program and its resolution

```yaml
binding:
  program: {name: python, config: python}
```

`program.config` names the config entry that holds the program. The command of a method is then `args`, a list that does
not hold the program, so a binding cannot name another executable. The shim resolves the program once, when an instance
starts, in this order:

1. an absolute path in the config entry;
2. a bare name, searched in the folders of the entry `programSearchPath` (one folder on each line, read as in `folders`: a forward slash, or a doubled backslash, in a path);
3. a bare name, searched in the `PATH` of the host, only when the entry `inheritPath` is `true` (it is `false` unless set).

On Windows the search tries the extensions of `PATHEXT`, but a `.cmd` or `.bat` file is refused, so that nothing goes
through `cmd.exe`. A program that is not found, or is refused, is a config error of the program entry when the instance
starts. A command is always a list of arguments that are launched directly, never a shell string.

## The config entries of a component

`describe` lists these entries:

| Entry | Meaning |
|---|---|
| the one that `program.config` names | required text: the program |
| `workDir` | optional text: the working directory of the program, which must be a folder |
| `programSearchPath` | optional: the folders searched for a bare program name |
| `inheritPath` | optional flag, `false`: whether the `PATH` of the host is searched |
| `shared` | a service component only, optional flag, `true`: see below |
| each `{config.name}` that the binding uses | required text; secret when it is used only in the value of an `env` entry |

The `defaults` of the file give the default of any entry. A name in `defaults` that is no entry is ignored with a logged
warning, as is a config entry that is given and is not an entry.

When an instance starts, a binding with a `health` runs it: `health` is a map with `args` (with the placeholders of
`{config.name}`, `{tempDir}` and `{instanceId}`), `ok` (a list of whole numbers, `[0]` when absent) and `timeoutSeconds`
(10 when absent), and the shim runs it with the resolved program. A health command that does not end well makes the start
fail. A binding with no `health` only needs the program to resolve.

## The placeholders and the groups of `args`

An argument is a text, or a group. **A number in `args` must be quoted** (`"3"`, not `3`), because an item is a text or a
group, and a file with an unquoted number is a broken file. Write a port or a count as `"8080"`.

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

`env` is a map of names to values with placeholders. A value may come from a parameter, but a name may not. The program gets a
minimal environment (on Windows `SystemRoot`, `SystemDrive`, `TEMP` and `TMP`; the `PATH` only with `inheritPath`) plus
these entries, never the environment of the host. An entry whose value uses an absent parameter is left out.

The working directory is the `cwd` of the method, else the `workDir` entry of the instance, else a fresh temporary
directory of the call, which is `{tempDir}` and is deleted after the call. The working directory of the host is never
inherited. A `cwd` must be an absolute folder after its placeholders are filled. A `cwd` may name a parameter only when the
method sets `cwdFromParameter: true`; a file without it, whose `cwd` names a parameter, is a broken file.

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

A `json` result is made into the return type of the method. Output that does not fit the type is a
`ProcessShimFailureException`. A record of the result that has a `rules:` list (`ES-D15`) and that the output breaks is
the `TengriInvalidCallException` of the call, and its message names the rule; this holds for the result, a nested record
and a record in a list.

### An any in a call

An `any` of the schema is an `Object` in Java (`JH-D32`). When a method of the contract has an `any` in a parameter or in the result (also inside a list, a map, an optional or a record), the shim checks its tag on each call (`JH-D35` point 2), so that a local program is refused what an embedded component is refused. It checks the arguments before it runs the program, with the tag check of the core API (`AnyCallCheck`): an `Object` that is not a `Long`, a `Double`, a `Boolean`, a `String`, a `byte[]`, a `Path`, a `List`, a `Map` or a record or enum of the contract (and a null where the type is not `@Nullable`) raises a `TengriInvalidCallException` and runs nothing. It checks the result as it reads the envelope `{type, value}`: a value that does not fit its tag, a tag that is not allowed, or a missing `any` that is not nullable raises the same error. A call with no `any` is not checked.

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
  this policy and not allowed with another, and may have a `message` path (only with this policy), as below;
- `patterns`: a list of `{match: <regex>, error: <declared error>}`. A `match` is a search in stderr, and the first match
  wins.

The order: after a failure (an exit code not in `ok`), the patterns are checked first and win over `errors`; after a
success, `error-if-nonempty` is checked. A `match` must be a valid regex in the portable subset of Java, Python and Rust
`regex`: a look-behind, a back-reference, an atomic group or a possessive quantifier makes the file a broken file.

A failure that nothing maps is a `ProcessShimFailureException` of the shim itself, with the exit code (if any) and the tail
of stderr: a non-zero exit, a launch failure, a timeout, a passed limit and a missing file.

### The errors of a method

An entry of `exitCodes.errors` is the name of an error, or an object `{error: Name, message: path}`. A pattern of `stderr`
may have the same `message` key (`{match: <regex>, error: Name, message: path}`). The `stderr` entry of the policy
`error-if-nonempty` takes `error` and may have the same `message` (the text at that path of the JSON on stderr is the
message; with no `message`, or when the path does not lead to text, the message is stderr or the declared one, as below);
no other policy allows `message`. An entry with a key other than `error` and `message`, with no
`error`, or with a `message` that is not a dotted path of plain names (`text`, `info.reason`), makes the file a broken file.

```yaml
exitCodes:
  errors:
    7: Detailed                              # the bare form
    8: {error: Detailed, message: text}      # the object form
    9: {error: SubDetailed, message: info.reason}
stderr:
  policy: patterns
  patterns:
    - {match: "silent", error: Detailed, message: text}
```

A name in `exitCodes.errors` and in a pattern of `stderr` is bare (`BadInput`) for an error that the contract declares or
imports with a list (`EX-D18`). Any other error of an imported contract, such as a member of a family that the method does
not list, is written by its full id (`EX-D19`, `ES-D30`): `com.acme.lib.Boom`, the id of the contract's package and the
name. The `Contract.Name` form (`Lib.Boom`) is not read. The shim resolves the name against the contract and not against
the file: for a bare name the class is `<Name>Exception` among the exception types that the method lists (otherwise in the
package of the contract), and for a full id it is `<id>Exception`, which the shim loads from the id and does not search
for. A name that matches no class is a `ProcessShimFailureException` that says the error cannot be made. The `contractId` of the file is the full id
of the contract (`ES-D30`), as in `com.diamondq.tengri.test.Tool`; a file with a short id makes `discover` raise `DiscoverFailed`.

A declared error reaches the caller as the generated class `<Name>Exception` of the contract that declares it. The
shim makes it with the public constructor that the schema generator writes: its fields, then a message and a cause. A
class that has no such constructor, that does not exist, or that the method does not declare, is a
`ProcessShimFailureException` (with the exit code) that says the error cannot be made.

- The fields of the error are read by name from stderr when stderr is a JSON object, and are null or zero otherwise.
- The message is stderr as text with the bare form, or with no `message`.
- With `message`, the message is the text at that dotted path of the JSON on stderr (`text`, or `info.reason` for a
  nested field).
- With `message` when the path does not lead to text (stderr is not JSON, the path is missing, or the value there is an
  object, a list or a number), the message is the declared one of the error, and not the raw stderr. The fields are still
  read when stderr is JSON.
- The cause is a `ProcessShimFailureException` with the exit code and the whole stderr as its message.

The error must be one that the method declares, and a member of the family of a listed error counts: an entry may name
an error that extends an error that the method lists (`{error: SubDetailed, message: text}` for a method that declares
`Detailed`, when `SubDetailedException` extends `DetailedException`), and a runtime exception is always allowed. The
tests of the shim (`ProcessShimErrorTest`, `ex_d10_*` and `jx_d10_*`) read these entries with a stderr of
`{"detail": "d1", "code": 5, "text": "The clip is silent", "info": {"reason": "too quiet", "n": 3}}`: with
`{error: Detailed, message: text}` the message is `The clip is silent` and the field `detail` is `d1`; with
`message: info.n` or `message: nothing.here` the message is the declared one, and `detail` is still `d1`.

## A method that returns an instance

A method of a contract marked `@ReturnsInstance` may return an instance of the same contract, such as a `withModel`
that gives a program-side object. The program names the thing with a handle in its output, and the binding says where. The
`result` has `encoding: handle` and, beside it, the nested `methods` of the instance and an optional `release`:

```yaml
withModel:
  args: [-cp, "{config.cp}", Tool, create, "{model}"]
  result:
    encoding: handle
    path: data.id
    release:
      args: [-cp, "{config.cp}", Tool, drop, "{handle}"]
    methods:
      name:
        args: [-cp, "{config.cp}", Tool, name, "{handle}"]
        result: {encoding: text}
```

- `encoding: handle` takes the handle from stdout. With no `path` the handle is the trimmed stdout text. With a `path`, a
  dotted path into the JSON on stdout (`data.id`), the handle is the text there, or a number or a boolean taken as its text.
  The output is read only when the exit code is in `ok`, as for any result. Output that is not JSON when a `path` is given,
  or a path that leaves the JSON objects, is a `ProcessShimFailureException`; so is an empty handle, but a method that
  returns `Optional` gets an empty one when the handle is empty or the value at the path is null. The return type must be the
  interface itself (or an `Optional` of it).
- `methods`, in the `result` and not in the method, are the methods of the instance that is made for the handle, keyed by
  the schema names of the methods (the `@ContractMethod` name, as for the component). That instance does not reuse the
  methods of the component that returned it: a method that it can call is written there, and a method it does not write
  fails with a `TengriException`. An instance with no `methods` has no callable method. A method that returns an instance
  may do it again.
- `{handle}` is a placeholder in the `args`, the `env` and the `stdin` of the methods of the instance and of its `release`
  (a `stdin` of `{encoding: text, param: handle}` sends it), and stands for the handle text. Like any placeholder it fills
  one argument and never splits it. The methods of the instance have the parameters of the method of the contract and the
  `{config.name}` of the instance that made it, with the same resolved program, so every other rule of this page holds
  there: the groups, `exitCodes`, `stderr`, the limits and the results.
- A parameter named `handle` is refused: a method of the nested `methods`, at any depth, whose method in the contract has
  a parameter named `handle` makes the file a broken file, so that `{handle}` never shadows a value
  (EX-D14). A method of the component itself may have such a parameter.
- `release` is optional, and is shaped like a method, with `args`, `env`, `cwd`, `stdin`, `timeoutSeconds` and `exitCodes`.
  It frees the handle when the instance stops. It runs once, when the instance is stopped (by its `stop`, or by the close
  of the host or of the shim). A `release` with no `timeoutSeconds` is ended after 10 seconds. Its output is not
  read, and an exit code that is not in its `exitCodes.ok` (`[0]` when absent), a timeout or a failure to launch is logged
  and is no error for the caller. With no `release`, nothing runs.
- A program that gives the same handle twice makes two instances, and each runs its own `release`; the program keeps the
  thing alive until both are released.
- The instance for a handle is an ordinary, independent instance (EO-D35, EO-D36 point 3): it has its own instance id and
  component reference (the id of the component, a `/` and the name of the method, such as `handles/withModel`), it is
  listed by `running()`, and the host finds it by `find` and `acquire` and knows its proxy. It has no parent.
  Its commands run with the `{config.name}` values of the instance that made it, taken when it was made.
- A new instance for a handle is asked through its own `report`, when it has one, with the described values of the
  contract and not the values that its creator reported (EO-D36 point 4). With no `report` the described values stand.
  When the call fails, the handle is released, which runs its `release`, and the call that returned it fails.
- The instance is stopped by whoever received its proxy, through the finder (`stop` of the finder, EO-D35 point 3). The
  stop, `restart` and `reconfigure` of the component that returned it stop no instance and release no handle. A call on a
  stopped instance raises `IllegalStateException`, and the caller makes a new instance by calling the method again.
- An instance for a handle is restarted and reconfigured as any other (EO-D37): a restart or a reconfigure that succeeds keeps the
  handle and runs no `release`, and one that fails leaves the old config. The health command of the binding of its
  component runs first, with the config (the new one for `reconfigure`) and the id of the handle instance as
  `{instanceId}`, then the instance is asked for its capabilities through its `report`. A failure of either fails the call
  with `ComponentFailed`, and the instance keeps its old config and capability values. A new instance for a handle runs no
  health command; only a `restart` or a `reconfigure` does.
- `{instanceId}` in the nested `methods` and in the `release` of a handle is the id of the instance made for that handle
  (EX-D20), and not the id of the instance whose method returned the handle. `{handle}` stays the handle.
- A `service` binding maps no methods, so it has no handle and returns no component. The shim that uses the service serves
  a component that the service gives.

### Example: a program with a `withModel`

A contract whose methods return an instance of the contract itself (marked `@ReturnsInstance`, with `name`,
`withModel` and `maybeModel`, and the contract `instanceCapabilities`), and the helper program of the tests, which prints its arguments (`args`),
prints stdin (`cat`) and writes stdin to a file (`capture`). This is the binding that the tests of the shim read (`HEAD`
and `HANDLES` in `ProcessShimHandleTest`, with the contract `HandleApi` of its tests, to which the tests add the
`componentId`, `contractId` and `javaInterface` lines; here `Tool` stands for the helper class
`com.diamondq.tengri.shim.process.ToolHelper`, and the `config.*` entries name the files that the tests read back):

```yaml
componentId: models
contractId: com.diamondq.tengri.test.HandleApi
javaInterface: com.diamondq.tengri.shim.process.HandleApi
capabilities: {streaming: false, limit: 1}
binding:
  program: {name: java, config: java}
  report:
    args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, capture, "{config.seen}", "{config.reply}"]
    stdin: {encoding: json, param: described}
    result: {encoding: json}
  methods:
    name:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, args, parent]
      result: {encoding: text}
    withModel:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, args, "h-{model}"]
      result:
        encoding: handle
        release:
          args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, capture, "{config.rel}", "{config.relreply}"]
          stdin: {encoding: text, param: handle}
        report:
          args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, capture, "{config.cseen}", "{config.creply}"]
          stdin: {encoding: json, param: described}
          result: {encoding: json}
        methods:
          name:
            args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, args, "name-{handle}"]
            result: {encoding: text}
          withModel:
            args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, args, "i-{model}"]
            result:
              encoding: handle
              release:
                args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, capture, "{config.rel}", "{config.relreply}"]
                stdin: {encoding: text, param: handle}
              methods:
                name:
                  args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, args, "name-{handle}"]
                  result: {encoding: text}
    maybeModel:
      args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, cat]
      result: {encoding: handle}
```

A call `withModel("big")` runs the helper with `h-big`, which prints that text, so the handle is `h-big` and the result is a
new instance whose `name()` runs the helper with `name-h-big`. When that instance stops, its `release` runs and writes
`h-big` (its stdin) to the file of `config.rel`. It has its own `report`, which runs with the described values. Its own
`withModel("x")` makes another instance, which is independent of it and has no `report`, so its described values stand.
`maybeModel` has no nested `methods` and no `release`: it prints nothing here, so it returns an empty `Optional`, and an
instance that it made would have no callable method and free nothing.

A program with a handle in JSON (`ProcessShimHandleTest`, `JSON`) takes it from a `path`. The helper `json` prints
`{"name":"x","count":3,"a":{"b":5},"extra":true}`, so the handle is `5` and `name()` of the new instance runs with `name-5`:

```yaml
withModel:
  args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, json]
  result:
    encoding: handle
    path: a.b
    methods:
      name:
        args: [-cp, "{config.cp}", com.diamondq.tengri.shim.process.ToolHelper, args, "name-{handle}"]
        result: {encoding: text}
```

## A method example

This file runs the JDK `java` launcher on a small helper class of the tests. It shows the groups, a quoted number, `env`,
`cwdFromParameter`, the results `text`, `json` with a `path` and `file`, an exit code that maps to an error and a stderr
pattern. The tests of the module load it.

```yaml
componentId: tool-example
contractId: com.diamondq.tengri.test.Tool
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
componentId: py-transcriber
contractId: com.diamondq.tengri.test.Transcriber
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
componentId: docker-tts
contractId: com.diamondq.tengri.test.TextToSpeech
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
component implements the `Service` contract of `tengri-schemas`, which has one method, `endpoints()`, that returns a map of
text to text.

| Key | Meaning |
|---|---|
| `ports` | optional: a list of names, which gives `{port.<name>}`; `{port}` is the first name, or the one port when there is no list |
| `launch` | required: `args` (required), `env` and `cwd` |
| `ready` | what to wait for before the start returns (below) |
| `stop` | optional: `args`, a command run with the resolved program, and `graceSeconds` (10) |
| `discover` | optional: a command that finds values at run time, run after `ready` (below) |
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

### `discover`

A service may know a value only when it runs: a port that the program chooses, an address. `discover` is a command of the
resolved program that the shim runs after the `ready` check passes and before `start` returns (EX-D21). It has `args`
(required), `env` and `cwd` as in a launch (the `cwd` is that of the launch when absent), `timeoutSeconds` (10) and
`values` (required), a map from a name to exactly one of:

| Form | The value is |
|---|---|
| `{match: <regex>}` | the first capture group of the first match in stdout (the portable subset; the regex needs a group) |
| `{path: <dotted path>}` | the text, number or boolean at that path of the JSON on stdout |

```yaml
service:
  launch: {args: [run, --name, "{instanceId}", -P]}
  ready: {tcp: {port: "{port}"}}
  discover:
    args: [port, "{instanceId}", "8080/tcp"]
    values:
      hostPort: {match: ":(\\d+)$"}
  exports:
    baseUrl: "http://127.0.0.1:{found.hostPort}"
```

**Quote a name that YAML reads as a boolean.** A bare `on`, `off`, `yes`, `no`, `y` or `n` as a name in `values` is a
boolean to the YAML parser, not text, so the file is a broken file, and the reason says to write the name in quotes
(`"on": {path: state}`).

A value is the placeholder `{found.<name>}`, allowed in `exports` only; `discover` itself may use `{port}`, `{instanceId}`
and `{config.name}`. A `{found.<name>}` anywhere else, or a name that `values` lacks, makes the file a
broken file. A non-zero exit, a timeout, or a value that is not found fails `start` with the tail of the output of the
command, as a failed `ready` does. The shim runs it again after each launch, including the launch of a restart and of an
`on-failure` restart, and `endpoints()` gives the values of the last run; a value that changes while the process runs is
not seen. The values are shown through `endpoints()` only, and are no capabilities. A `report` beside `service` is
refused (EX-D23).

### Stop, restart and shared processes

`stop` runs its command, then the shim waits `graceSeconds`, then it ends the whole process tree, gently and then
forcibly. With no `stop` it goes straight to the process tree. A start that fails leaves no process behind, and a shutdown
hook of the JVM ends the processes that the shim started.

With `restartPolicy: never`, a process that exits while the instance runs fails the next call of `endpoints()` with the tail
of its output. With `on-failure`, a process that exited with a code other than 0 is launched again by that call (with new
ports); one that exited with 0 fails the call.

The config entry `shared` (`true` by default) says whether other instances may use the process. Instances of one component
whose config is equal (`shared` apart) and whose `shared` is `true` use one process, which the shim starts for the first and
ends when the last of them is stopped. An instance with `shared: false` has its own process. `{instanceId}` in a shared
process is the id of the first instance.

## Example: a docker image that is a web server

The container exposes an HTTP server on port 8880. The shim picks the port on the host, and the file maps it. `ready` waits
for `/health`; `stop` runs `docker stop` with the instance id; `exports` gives the base URL to a host that asks for
`endpoints()`. The tests load this file and check its config entries; they do not run Docker.

```yaml
componentId: docker-kokoro-service
contractId: com.diamondq.tengri.service.Service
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
componentId: web-example
contractId: com.diamondq.tengri.service.Service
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
