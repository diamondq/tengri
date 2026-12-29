# P-C7 A Java shim for components behind an HTTP(S) server

Summary: P-C7 Status: done Scope: project Desc: Add a language-neutral HTTP binding that maps the methods of a contract to the endpoints of an HTTP(S) server, and a Java shim that reads it, so a host calls a server such as Kokoro TTS through an ordinary contract.

- *Created:* 2026-12-27
- *Spawned:* `EH-D1`, `EH-D2`, `EH-D3`, `EH-D4`, `EH-D5`, `EH-D6`, `JP-D1`, `JP-D2`, `JP-D3`, `JP-D4`, `JP-D5`, `JP-D6`, `JP-D7`, `JP-D8`, `JP-D9`, `JP-D10`, `JP-I1`, `JP-I2`, `JP-I3`, `JP-I4`, `EH-I1`
- *Outcome:* The HTTP binding (`EH-D1` to `EH-D6`) and the Java HTTP shim `tengri-java-shim-http` (`JP-D1` to `JP-D10`) are built and tested against a mock HTTP server and an HTTPS server; the manual page is `manual/http-binding.md`.

Source: the user's request of 2026-12-27 for a shim that communicates with a component over an HTTP(S) connection, and the
user's answers on the design: one change, a declarative binding, and a mock HTTP server for testing.

## Why

The two shims so far (`P-C4`, `P-C6`) run a component in the host's process. `EO-D3` says that where a component runs is the
shim's business, and `EO-D12` says that security belongs to the shim and that its question is reopened when the first
shim for a component on another computer is made. This is that shim. A server such as a Kokoro TTS server exposes HTTP
endpoints, each with a verb, URL parameters, headers (including `Authorization`), an optional body and a response. The
host must see it as one contract (such as a TTS contract), the same as an embedded or JAR component of that contract.

## Direction already set

1. **Two pieces.** The host sees only the contract, written in the contract schema. The server is described by an
   HTTP binding, a YAML file kept with the component descriptor (`ES-D6`). A server type such as Kokoro is its own
   project, as medialy is; this change builds the binding format and the shim, not the Kokoro component.
2. **A declarative binding, with an adapter as the escape hatch.** For each interface method the binding gives the
   request (the verb, a path template with `{parameter}` placeholders, query parameters, headers, and the body
   encoding: JSON, form, multipart or raw bytes) and the response (the mapping of a status and body to a result or to
   a declared error `ES-D4`: a JSON body to a record by field name, a raw body to `bytes`, a header to a field). The
   mapping language is small: no scripting. A server that does not fit is served by a hand-written adapter class that
   the shim hosts. The binding is language-neutral (`EO-D1`), so the shim of another language reads the same file.
3. **Not OpenAPI in the first version.** OpenAPI is the wrong shape to be the binding. A tool may later make a binding
   skeleton from the OpenAPI document of a server.
4. **Security is the shim's (`EO-D12`).** TLS and trust settings and the authentication (bearer, a named header, basic)
   are config entries (`EO-D15`), secret where they hold a credential, and not part of the binding. A 401 or 403 is
   reported as the authentication failure that `EO-D12` requires.
5. **The shim does not own the server.** `start` checks that the server answers (the binding names a health endpoint,
   or the shim uses a method that the binding marks) and makes an instance; `stop` drops the instance and does not
   touch the server; `running()` lists the instances that were started; `discover` does not scan the network. One
   descriptor and one base URL make one instance, so two servers of one type are two instances with their own
   capability values (`EO-D17`).
6. **Errors.** A connection failure or a timeout is reported as an error of the shim. A status that the binding maps
   to a declared error is that error.
7. **Types.** `bytes` is a body. A file reference (`ES-D8`) is a shared path that does not cross HTTP, so the shim
   reads and uploads the file, or refuses it. There is no streaming (`ES-D9`), so a streamed response is read whole.
8. **Java.** A new module `tengri-java-shim-http` under `com.diamondq.tengri.java.shims` (`JH-D8`). The host gets a
   proxy that implements the Java interface, as `JH-D17` allows for a shim that is not in the process.
9. **Tests with a mock server.** The shim is tested against an HTTP mock server that the tests start, which checks the
   requests (path, query, headers, body) and returns the responses of the binding. No real Kokoro server is needed.

## Scope

- New subsystems in `README.md`: one in layer `E` for the binding format (next to the contract schema) and one in
  layer `J` for the Java HTTP shim (next to `JT-` and `JE-`). Their prefixes are chosen when the change is accepted.
- The binding format, with a YAML schema or a documented shape, and a manual page.
- The Java shim, its module and its tests against the mock server.
- A small example binding for a TTS-like contract, used by the tests.

## Not in this change

- The Kokoro component and its TTS contract, which belong to another project.
- Streaming, asynchronous calls and cancellation (`ES-D9`, `EO-D13`).
- Generating a binding from an OpenAPI document.
- Shims of other languages.
- Starting or stopping the server process.

## Questions to settle when accepted

1. *(done; by EH-D1, JP-D1)* Where do the descriptors and bindings live, and how does the shim find them? A proposal: the shim's own config has
   a `folders` entry (kind `texts`, required, as `JT-D4` has a `folder` for the Tengri JAR shim), a list of folders,
   and `discover` reads the files in each of them, not their sub-folders. Each component is one file,
   `<componentId>.yaml`, that holds the descriptor (`ES-D6`: component id, contract id, capabilities) and the binding, so
   that the two cannot drift apart. A change of a file, or a folder added or removed by a later `configShim`, is seen
   by `discover` through its seed, as in the JAR shim. A component id must be unique across all the folders: when two
   files have the same id, the first by the order of the folders and then by file name wins, and the other is skipped
   with a logged warning.
2. *(done; by JP-D2)* Where do the base URL and the credentials come from? A proposal: they are config entries of the component (`describe`
   returns them), given to `start` and changed by `reconfigure`, never kept in the descriptor file. A descriptor may
   give a default base URL, and then the component may be auto started with that default, as `JT-D5` allows.
3. *(done; by EH-D1)* Is the descriptor file the one of `ES-D6` with an added `binding` section, or two files side by side? A proposal: one
   file, as in question 1.
4. *(done; by JP-D2)* What is the health check when a binding has none? A proposal: the shim then only checks that it can connect, and
   `start` succeeds.
5. *(done; by EH-D1, JP-D1)* Which subsystem prefixes? A proposal: `EH-` for the HTTP binding (layer `E`, folder `http-binding/`) and `JP-` for
   the Java HTTP shim (layer `J`, folder `java-http-shim/`).
6. *(done; by EH-D3, EH-D4)* How are the encodings of the body and the mapping of a response written, in detail? This needs a worked example for
   a Kokoro-like endpoint (a JSON body in, audio bytes out) before the format is fixed.
