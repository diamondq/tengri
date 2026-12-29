# EX-R1 Worked examples of the binding details

Question: how are the details of the process binding written (`EX-Q1`, `P-C9` question 11)? This file works three
examples through the shape that `EH-D3` and `EH-D4` set for HTTP, and then lists the rules that the examples need. The
YAML is a proposal, to be turned into decisions after the user reads it. The contract names are made up for the
examples.

## Conventions the examples share

- The descriptor (`componentId`, `contractId`, `capabilities`) is as in `EH-D1`. The binding has `program`, `methods` or
  `service`, and `health`.
- `program` is `{name: <logical name>, config: <config entry>}` (`EX-D3`). The command is then `args`, a list that
  does not hold the program itself, so a binding cannot name another executable, and `{program}` is not a placeholder.
- A placeholder is `{name}` (a parameter), `{config.name}` (a config entry), `{tempDir}`, and the allocated values
  `{callId}` (a method call), `{instanceId}` and `{port}` (a service). A placeholder is substituted inside one
  argument and never splits it (`P-C9` direction 2).

## Example 1: a Python script

Contract `Transcriber`, method `transcribe(audio: bytes, language: text?, timestamps: flag?) -> {text, language}`,
served by `python transcribe.py`:

    componentId: py-transcriber
    contractId: Transcriber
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

### Absent optional parameters

A group is a map `{when: <param>, args: [...]}` in the list `args`. The group is kept when the parameter is present
(for a `flag`, when it is true) and dropped whole when it is absent (null) or a false flag. `when` may also be
`unless`, for the opposite. A plain string argument may use only placeholders of required parameters and config
entries; a placeholder of an optional parameter outside a group is a binding error, found when the shim loads the
file (`JP-D1`: the file is skipped with a warning), so a method never runs with a lone `--language`. This is stricter
than the query rule of `EH-D3`, because dropping one string would leave its option name behind.

### stdin

`stdin` has an `encoding`: `bytes` or `text` (`param`, sent as it is, text in UTF-8), `json` (`fields` or `param`, as
for `EH-D3` point 3), or `none` (the default). The shim writes it and closes the stream, in a thread of its own so
that a program that fills stdout before it reads stdin does not deadlock.

### The result

`result` has an `encoding` as in `EH-D4`: `text`, `json` (the whole document or a dotted `path`), `bytes`, `none`, and
the new `file`. The output is only read when the exit code is in `ok`.

## Example 2: `docker run`

Contract `TextToSpeech`, method `synthesize(text: text, voice: text?) -> bytes`, served by a one-shot container that
reads text on stdin and writes a WAV file into a mounted directory:

    componentId: docker-tts
    contractId: TextToSpeech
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

### The `file` result

`{encoding: file, path: <value>, as: bytes|text|json}`. The path must be inside `{tempDir}` or the `cwd`, after the
shim has resolved it (a `..` that leaves them, or a link that points out, is a shim failure). The shim reads the file
after a successful exit, before it deletes `{tempDir}` (`EX-D2`). A missing file is a shim failure whose message names
the path and keeps the tail of stderr.

### Stderr patterns

`stderr` has a `policy`: `ignore` (the default, `EX-D2`), `error-if-nonempty`, or `patterns`. With `patterns`, each
entry is `{match: <regex>, error: <declared error>}`; the regex is matched as a search anywhere in stderr, with a
portable subset (no look-behind or back-references), so every language's shim reads it the same way. The first match
wins, and the error's message is stderr. The patterns are checked after a failure (an exit code not in `ok`) and not
after a success, so a warning that happens to match is not an error. When a pattern and an `errors` code both match,
the pattern wins, because it is the more specific. A failure that nothing maps is the shim's own failure (`P-C9`
direction 6).

### Killing the container

`timeoutStop` is an optional command, run with the resolved program, that the shim runs when a method times out,
before it kills the process tree: killing the `docker` client does not stop the container. It is the counterpart of the
`stop` of a service.

## Example 3: a docker image that is a web server (a service)

Contract `Service` (`EX-D4`), served by a container that exposes an HTTP server:

    componentId: docker-kokoro-service
    contractId: Service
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

### `ready`

Exactly one of these keys, with a shared `timeoutSeconds` (60 by default) and `intervalMillis` (250):

1. `health`: a command and an `ok`, as in the methods; ready when it exits with a code in `ok`.
2. `tcp`: `{port: "{port}"}`, ready when a connection to `127.0.0.1` on it is accepted.
3. `http`: `{url, ok}`, ready on a status in `ok` (`200` when absent). It uses plain HTTP; a service that needs TLS
   uses `health` or `tcp`, so this check does not take the trust store of `JP-D3`.
4. `stdout`: `{pattern: <regex>}`, ready when a line of stdout or stderr matches (the portable regex above).

A check that does not succeed in `timeoutSeconds`, or a process that exits before it, fails `start` with a shim failure
that holds the tail of stdout and stderr (`P-C9` direction 15).

### `exports` and the allocated values

`exports` is a map of text to text, each value with placeholders; it is what `endpoints()` returns (`EX-D4` point 2).
The shim allocates `{port}` once for the instance by binding a free local port and releasing it just before the launch
(there is a small race, which the `ready` check shows as a failure and the `restartPolicy` can retry). A service that
needs two ports names them: `ports: [http, metrics]`, which gives `{port.http}` and `{port.metrics}`; `{port}` is the
first when the list is absent.

### `stop` and the shutdown

`stop` is a command run with the resolved program. After it, the shim waits `graceSeconds` (10), then ends the process
tree gently, then forcibly (`P-C9` direction 15). A service with no `stop` goes straight to the process-tree kill.

## What the examples fix

Candidate decisions, for the user to approve:

1. **Command shape:** `program` and `args`, with `when` and `unless` groups, and the load-time rule for optional
   placeholders.
2. **Input and output:** `stdin`, `result` including `file` (kept inside `{tempDir}` or `cwd`), `maxOutputBytes`,
   `timeoutSeconds`, and `timeoutStop`.
3. **Failures:** `exitCodes` (`ok`, `errors`), `stderr` (`ignore`, `error-if-nonempty`, `patterns`), and the order in
   which they apply.
4. **Services:** `launch`, `ready` (`health`, `tcp`, `http`, `stdout`), `stop`, `exports`, `ports` and `restartPolicy`.

## Open points that the examples show

- The health check of a method binding uses `args` and `ok` with no `request`; its `timeoutSeconds` is a point to set
  (proposal: 10).
- The regex subset is named here but not listed; a decision should say it is the intersection of Java, Python and
  Rust `regex` (RE2) syntax.
- `{callId}` and `{instanceId}` are allocated by the shim; a binding that uses them for a container name relies on
  the character set being safe (proposal: lowercase letters, digits and `-`).
- Whether `env` values from a parameter are allowed is not shown; the proposal is yes, since `env` is data and not an
  argument, but a name from a parameter is not allowed.
