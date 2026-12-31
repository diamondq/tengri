<!-- covers: JP-I22, JP-D18, EO-D43, JP-I21, EO-D37, JP-I20, EH-I1, JP-I5, EH-D1, EH-D2, EH-D3, EH-D4, EH-D5, EH-D6, JP-D7, JP-D8, JP-D9, JP-D10, JP-D11, JP-D12, JP-D13, JP-D14, JP-I6, EH-I2, EH-D7, EH-D8, JP-I11, EO-D35, JP-I13, EO-D30, JP-I14, ES-D15, JP-I15, EH-D9, JP-I16, JH-D35, EH-I3, EH-D10, JP-I18, EH-D11, JH-D45, JH-I68, JH-D46, ES-D30, JP-I19, EH-D12, EO-D36, JP-I23, JP-D19, EH-D13, EO-D47, JP-I24, ES-D39, EO-D52, JP-I25, JH-I86 -->
# Writing a component as a server (the HTTP binding)

A component can be a server that a host reaches over HTTP(S), such as a text-to-speech server. The component is one YAML file,
`<componentId>.yaml`, in a folder that the HTTP shim reads. The file holds the descriptor of the component and the binding,
which says what request each method of the contract makes and how the response becomes the result or an error. The
file is declarative: it is data, not a script. A server that it cannot describe is served by an adapter class (below).

## The component file

| Key | Meaning |
|---|---|
| `componentId` | required: the component id (letters, digits, `.`, `_` and `-`) |
| `contractId` | required: the full id of the YAML contract that the component implements, the namespace and the name (`com.diamondq.tengri.shim.Shim`, `ES-D30`); a file with another form, such as a short name, makes `discover` raise `DiscoverFailed` (see "A broken file") |
| `capabilities` | optional: a map of names to a boolean, a whole number, a text or a list of texts |
| `defaults` | optional: default values of config entries (a text, a whole number or a boolean) |
| `requires` | optional: the services that the server needs, see "A server that a service starts" |
| `binding` | required, and a map (it may be empty): the binding of the contract |
| `javaInterface` | optional, for the Java shim only: the fully qualified name of the Java interface |
| `adapter` | optional, for the Java shim only: the fully qualified name of an adapter class |

A file with no `binding` key, or with a `binding` that is not a map, is a broken file (see "A broken file"). A file does
not hold the base URL or a credential; those are config entries of the component.

### A broken file

A broken file is a failing candidate, and the shim no longer skips it (`JP-D19`, `EH-D13`, `EO-D47`):

- A file that gives a component id and a contract id and is broken is still listed by `discover`. `describe` and `start`
  of it raise `ComponentFailed`, and the reason names the file, the component and what is wrong. A file is broken when it
  has no `binding` map, has a bare `release`, has a nested method whose method in the interface has a parameter named
  `handle`, has a name in `defaults` that is no config entry (the reason names the name), has a `defaults`,
  `capabilities`, `requires`, `javaInterface` or `adapter` of the wrong form, has `capabilities` that break a rule of the
  contract (`capabilityRules`, ES-D25, ES-D39; the reason names the rule), or has a component id that another file
  with another contract id already holds (the first by the order of `folders` and then by file name wins).
- Two or more files that give the same component id and the same contract id are one ref, listed once (`EO-D52`).
  `describe` and `start` of it raise `ComponentFailed`, and the reason names every file that defines it, a broken one
  too. No file wins, whatever the order of `folders`. The same component id with another contract id is another ref.
  Remove or rename all but one file.
- A file that gives no component id or no usable contract id, a `*.yaml` file with no descriptor (a file that is not
  YAML, is not a map, or has none of the keys), and a file that is not UTF-8 text make `discover` raise `DiscoverFailed`,
  and the reason names the file. Remove or repair the file.
- A folder or a file that cannot be read now (it may be being copied) is reported to the listener of the host
  (`unreadable`) and read again at the next scan. Nothing raises.

The Java shim needs the Java interface to make an object. With `javaInterface`, it loads that contract (which must carry
`@Contract` with the `contractId` of the file) and makes a proxy that makes the calls. With `adapter` (and no
`javaInterface`), it makes the adapter class, which has a public constructor with one `ComponentConfig` parameter and
implements the contract. A file with neither names no Java object, and the host gets an error when it asks for one. The
Java interface must be compiled with `-parameters`, because a parameter is named by its Java name.

## Config entries

The shim itself has one entry, `folders`: the folders whose `*.yaml` files are read, one folder on each line. It is read
as a list of texts (`JP-D18`, `EO-D43`): a line is not trimmed, an empty line is ignored, a newline in a name is written
`\n` and a backslash is doubled. Write a path with a forward slash on every system (`C:/data`); `C:\\data` is the same
folder. A single backslash before a character that is not an escape (`C:\data`) makes `configShim` raise
`ConfigInvalid` for `folders`.

An instance is started with a config. The entries are `baseUrl` (required: an absolute http or https URL),
`trustStore` (optional: the path of a trust store file for TLS), `trustStorePassword` (optional, secret: the password of
the trust store file; with none, the store is read with none), `timeoutSeconds` (a positive whole number, 30 by default)
and each name that the binding writes as `{config.name}`. An entry that only appears in the headers of requests is
secret. A name in `defaults` that is no entry makes the file a broken file. A trust store that the password does not open,
or that holds no certificate (such as a PKCS12 store of `keytool` read with no password), is a `ConfigInvalid` for
`trustStore` when the instance starts or is reconfigured.

## A server that a service starts

A server that a local program runs (a component of the process shim with a `service` binding) is named in `requires`. The
Java shim needs the `Service` class that the host generated, so each entry names it:

```yaml
requires:
  - component: kokoro-process          # the component id of the service
    javaInterface: com.example.gen.Service   # the host's generated Service contract
    shared: false                   # optional, true by default
```

When the instance starts, the shim starts the service, reads `endpoints()` and uses the value of the key `baseUrl` as
the base URL, so `baseUrl` is not a required entry. A `baseUrl` in the config of the instance, or in `defaults`, wins,
and the service is still started. With no `baseUrl` from either, the start fails with `ConfigInvalid` for `baseUrl` and
the service is stopped. `shared: false` gives the instance its own process of the service; otherwise instances whose
service has the same config use one process, which ends with the last of them. The service stops when the instance
stops or the shim is closed, and `restart` starts it again if it no longer runs. The shim needs the Tengri object
(`TengriAware`), which the host gives it; a file with a `javaInterface` that is not found, or not a `Service` contract,
is a broken file.

## The methods

Under `binding`, `methods` maps the name of each method of the contract to a `request` and a `response`. `health` is an
optional `request` and `ok` that the shim makes when an instance starts or restarts, with no parameters; without it the
shim only connects to the base URL. A status of 401 or 403 on the `health` request that `ok` does not name is an
`AuthenticationFailed` with the component id; any other status that is not in `ok` is a `ComponentFailed`.

### An any in a call

An `any` of the schema is an `Object` in Java (JH-D32). When a method of the contract has an `any` in a parameter or in the result (also inside a list, a map, an optional or a record), the shim checks its tag on each call (JH-D35 point 2), so that a remote component refuses what an embedded one refuses. It checks the arguments before it writes the request, with the tag check of the core API (`AnyCallCheck`): an `Object` that is not a `Long`, a `Double`, a `Boolean`, a `String`, a `byte[]`, a `Path`, a `List`, a `Map` or a record or enum of the contract (and a null where the type is not `@Nullable`) raises a `TengriInvalidCallException` and sends nothing. It checks the result as it reads the envelope `{type, value}`: a value that does not fit its tag, a tag that is not allowed, or a missing `any` that is not nullable raises the same error. A call with no `any` is not checked. The test `HttpShimAnyCheckTest` runs these cases.

### Placeholders

A placeholder is `{name}` in a text value. It is the text of the parameter `name`, or `{config.name}` for a config entry.
In a text a parameter may be a text (as it is), a number or a boolean (its text) or an enum (its constant name); a list, a
map, a record, bytes or a file reference is refused with an invalid call. A placeholder in a path or a query is
percent-encoded. An entry whose placeholder is an absent (null) optional parameter is left out: a query entry, a header,
a form field, a JSON field or a multipart part.

### The request

| Key | Meaning |
|---|---|
| `verb` | `GET`, `POST`, `PUT`, `PATCH` or `DELETE` |
| `path` | the path after the base URL |
| `query`, `headers` | maps of text to text |
| `body` | optional, see below |

The `body` has an `encoding`:

- `json`: `fields`, a map from a JSON field to a value, or `param`, the name of a parameter sent as the whole body. A value
  that is exactly one placeholder, such as `"{count}"`, keeps the type of its parameter (a number, a boolean, a text, a
  list as an array, a map or a record as an object, an enum as its name); any other value is text. Nested maps and lists
  are filled the same way.
- `form`: `fields`, as text, sent URL-encoded.
- `multipart`: `parts`, a list of maps with `name` (the form field) and `param` (the parameter). A bytes parameter or a
  file reference is a file part (its `filename` is the `name`, its type `application/octet-stream`); any other parameter
  is a text part.
- `bytes`: `param`, a bytes parameter or a file reference, sent as it is. A file reference is a path of the host: the shim
  reads the file and sends its content, and refuses a path it cannot read with an invalid call.

The shim sets `Content-Type` from the encoding, unless `headers` sets it.

### The response

| Key | Meaning |
|---|---|
| `ok` | the statuses that succeed: a number or a list; `200` when absent |
| `result` | how the body becomes the result |
| `errors` | a map from a status to the name of an error that the method declares |

A `result` has an `encoding`:

- `json`: the body is read into the return type: a record from the fields of the object by name (a missing field is null,
  or the zero of a primitive), `long`, `double`, `boolean`, `String`, an enum by name, `List<T>` and `Map<String, T>`.
  `path` is a dotted path into the body, and `headers` is a map from a field of the record to the name of a response
  header, whose text is that field.
  A body that does not fit the return type is an `HttpFailureException`. A body that fits, but breaks a rule of a record
  (the `rules:` of the schema, ES-D15), is a `TengriInvalidCallException` whose message names the rule, for the result,
  for a record nested in it and for a record in a list.
- `text`: the body as a `String`.
- `bytes`: the body as `byte[]`.
- `none`: no result (a `void` method).
- `handle`: the result is a component, see "A method that returns an instance" below.

### The errors of a method

An entry of `errors` maps a status to an error in one of two forms:

```yaml
errors:
  400: InvalidText                              # a bare error name
  422: {error: ClipSilent, message: detail}     # an object: the name and the path of the message
```

A name is bare for an error that the contract declares or imports with a list (`InvalidText`), as in `EH-D11`. Any other
error of an imported contract, such as a member of a family that the method does not list, is written by its full id
(`EH-D12`, `ES-D30`): `com.acme.lib.Boom`, the id of the contract's package and the name. The `Contract.Name` form
(`Lib.Boom`) is not read. The shim resolves the name against the contract and not against the file: for a bare name the
class is `<Name>Exception` among the exception types that the Java method lists (otherwise in the package of the
contract), and for a full id it is `<id>Exception`, which the shim loads from the id and does not search for. An unknown
name, or one that no class matches, cannot be made (see below).

An `errors` status makes the declared error `<Name>Exception` of the package of the contract that declares it, with the fields of a JSON body
(read by name, as a record is) and an `HttpFailureException` as its cause that holds the status and the body. The
object form needs `error`; an object without it is a malformed binding, which the call refuses with a `TengriException`.

The message of the error is:

- with the bare form, or with no `message`, the body as text;
- with `message`, the text at that dotted path of the JSON body (`detail`, or `err.text` for a nested field);
- with `message` when the path does not lead to text (the body is not JSON, the path is missing, or the value there is an
  object, a list or a number), the declared message of the error, and not the raw body. The raw body stays available as
  the `body()` of the `HttpFailureException` that is the cause.

The error must be one that the method declares, and a member of the family of a listed error counts: `errors` may name an
error that extends an error that the method lists (an `errors: {410: Gone}` for a method that declares `NotFound`, when
`GoneException` extends `NotFoundException`), and a runtime exception is always allowed. A class that is not declared, or
that has no public constructor ending in a message and a cause (the one that the schema generator writes), cannot be made,
and the call gets an `HttpFailureException` with the status and the body.

A status in neither `ok` nor `errors` is an error of the shim, not of the contract: a 401 or 403 is
`AuthenticationFailedException`, any other is `HttpFailureException` (with `status()` and `body()`). A connection that
fails or times out is `HttpShimUnavailableException`.

### The capabilities of an instance

When the contract has `instanceCapabilities`, the binding may have a `report` entry (EH-D10, EO-D33). It sits under
`binding`, beside `methods` and not in it, and has the form of a method entry (a `request` and a `response`, as above).
Its one parameter is `described`, the typed record of the described values (ES-D28), and its result is the typed record
of the contract:

```yaml
binding:
  health: {request: {verb: GET, path: /health}}
  report:
    request: {verb: POST, path: /caps, body: {encoding: json, param: described}}
    response: {result: {encoding: json}}
  methods: {}
```

The shim sends the `report` request with the described values after `start` (before it returns), `restart` and
`reconfigure`, and after the start of an instance for a handle, and the answer replaces the capability values of the instance. The
contract has no method for it, so the entry is not listed in `methods`. A binding with no `report` gives no answer, and
the described values stand. When the call fails (an error status, a failed request, or an answer that does not fit the
typed record of the contract), the call fails with `ComponentFailedException` (EO-D30): `start` releases the instance it
made and returns none, and `restart` and `reconfigure` leave the instance with its old config, transport, capability
values, so it still answers calls. The new transport and the services that the failed call started are
closed.

The top-level `capabilities` of the file stay the static values of the descriptor: they are the described values that the
shim sends in `described`, and what a host reads until an answer replaces them. A nested binding of a returned instance
(see below) may have its own `report`, which the shim asks with the described values of the contract, and not with the
values that the instance that returned the handle reported (EO-D36 point 4).

### A method that returns an instance

A method of a contract marked `@ReturnsInstance` may return an instance of the same contract, such as a `withModel`
that gives a server-side object. The server names the thing with a handle in its answer, and the binding says where:

```yaml
withModel:
  request: {verb: POST, path: /models, body: {encoding: json, fields: {model: "{model}"}}}
  response:
    result: {encoding: handle, path: data.id}
    binding:
      release: {request: {verb: DELETE, path: "/models/{handle}"}}
      methods:
        name: {request: {verb: GET, path: "/models/{handle}/name"}, response: {result: {encoding: text}}}
```

- `result` has `encoding: handle` and `path`, the dotted path into the JSON body of the answer that gives the handle. The
  handle is a text, or a number or a boolean that is taken as its text. A body that is not JSON, or has no value at the
  path, is an `HttpFailureException`; a method that returns `Optional` gets an empty one when the value at the path is
  null. The return type must be the contract itself (or an `Optional` of it).
- `response.binding` is the binding of the instance that the shim makes for the handle. Its `methods` are keyed by the
  schema names of the methods (the `@ContractMethod` name, as for the component), and the instance does not reuse the
  methods of the component that returned the handle: a method that it can call is written there. A method that returns
  an instance may do it again.
- `{handle}` is a placeholder in the path, a query, a header or a body of the methods of the nested binding and of its
  `release`, and stands for the handle text. A method of the nested binding whose method in the contract has a parameter
  named `handle` is refused (the file is a broken file), so that no value is shadowed (EH-D9). It is
  percent-encoded in a path or a query, as any placeholder is. The instance sends its requests to the base URL and
  with the config of the instance that returned the handle, so `{config.name}` works there.
- `release` is optional and is a request that frees the handle when the instance for it stops. The form of the page is
  the same as `health`: `{request: {...}, ok: ...}`. `ok` is a status or a list of statuses; without it any 2xx status
  counts as released. A bare request in place of the pair (`release: {verb: DELETE, path: "/models/{handle}"}`) is not
  allowed: a file with one is a broken file (EH-D9, EH-D13). The request is sent once, when the instance stops,
  to the transport that the instance has then; and a status that is not released, or a failure to send it, is logged and
  is no error for the caller. With no `release`, nothing is sent. A `{config.name}` that only appears in the headers of
  a `release` is secret, as in any request.
- The instance for a handle is an ordinary, independent instance (EO-D35 point 2, EO-D36 point 3): it has its own
  instance id and its own `ComponentRef` (the component id of the component, a slash and the name of the method), it is
  listed by `running()`, found by `find` and `acquire`, and restarted and reconfigured from its config as any other. It
  has its own transport, made from the config of the instance that returned the handle, so the stop, `restart` and
  `reconfigure` of that instance do not touch it: none of them stops it or sends its `release`. Whoever received its
  proxy stops it, with the `stop` of the finder (`EO-D18`), which sends the `release` request; the close of the host
  stops every instance. A call on a stopped instance raises `IllegalStateException`, and the caller gets a new instance by
  calling the method again. Its capability values start from the described values of the contract.
- `restart` and `reconfigure` of an instance for a handle do what they do for any instance of the component (EO-D37): the
  health request of the component's binding is made with the config (the new one for `reconfigure`) before anything is
  swapped, then the instance is asked for its capabilities through `report`. When either fails, the instance keeps its
  old config, transport and capability values, and the call fails. A new instance for a handle makes no health request;
  only a `restart` or a `reconfigure` does.
- A server that gives the same handle twice makes two instances, and each sends its own `release`; the server keeps the
  thing until both are released.
- When the call to `report` of a new instance fails, the handle is released and the call that returned it fails; no
  instance is made.

## Example

A text-to-speech contract and a Kokoro-like server. This is the file that the tests of the shim read
(`src/test/resources/kokoro-tts.yaml` of `tengri-java-shim-http`):

```yaml
componentId: kokoro-tts
contractId: com.diamondq.tengri.test.TextToSpeech
capabilities: {streaming: false}
javaInterface: com.diamondq.tengri.shim.http.TextToSpeech
binding:
  health: {request: {verb: GET, path: /health}}
  methods:
    synthesize:
      request:
        verb: POST
        path: /v1/audio/speech
        headers: {Authorization: "Bearer {config.token}"}
        body:
          encoding: json
          fields: {input: "{text}", voice: "{voice}", response_format: wav}
      response:
        result: {encoding: bytes}
        errors: {400: InvalidText}
```

The instance needs the config entries `baseUrl` and `token`. A call `synthesize("hello", "af")` sends
`POST /v1/audio/speech` with the header `Authorization: Bearer <token>` and the JSON body
`{"input":"hello","voice":"af","response_format":"wav"}`, and returns the bytes of the response; a 400 raises
`InvalidTextException`.

## Example: a server with a `withModel`

A contract whose methods return an instance of the contract itself (marked `@ReturnsInstance`, with `name`,
`withModel` and `maybeModel`, and the contract `instanceCapabilities`), and a server that makes a model on `POST /models` and frees it on
`DELETE /models/{id}`. This is the binding that the tests of the shim read (`HANDLES` in `HttpShimHandleTest` of
`tengri-java-shim-http`, with the contract `HandleApi` of its tests, to which the tests add the `componentId`,
`contractId` and `javaInterface` lines):

```yaml
componentId: models
contractId: com.diamondq.tengri.test.HandleApi
javaInterface: com.example.HandleApi
capabilities: {streaming: false, limit: 1}
binding:
  health: {request: {verb: GET, path: /health}}
  report:
    request: {verb: POST, path: /caps, body: {encoding: json, param: described}}
    response: {result: {encoding: json}}
  methods:
    name: {request: {verb: GET, path: /name}, response: {result: {encoding: text}}}
    withModel:
      request: {verb: POST, path: /models, body: {encoding: json, fields: {model: "{model}"}}}
      response:
        result: {encoding: handle, path: data.id}
        binding:
          release: {request: {verb: DELETE, path: "/models/{handle}"}}
          report:
            request: {verb: POST, path: "/models/{handle}/caps", body: {encoding: json, param: described}}
            response: {result: {encoding: json}}
          methods:
            name: {request: {verb: GET, path: "/models/{handle}/name"}, response: {result: {encoding: text}}}
            withModel:
              request: {verb: POST, path: "/models/{handle}/models", body: {encoding: json, fields: {model: "{model}"}}}
              response:
                result: {encoding: handle, path: data.id}
                binding:
                  release: {request: {verb: DELETE, path: "/inner/{handle}"}}
                  methods:
                    name: {request: {verb: GET, path: "/inner/{handle}/name"}, response: {result: {encoding: text}}}
    maybeModel:
      request: {verb: POST, path: /maybe, body: {encoding: json, fields: {model: "{model}"}}}
      response:
        result: {encoding: handle, path: data.id}
        binding:
          methods:
            name: {request: {verb: GET, path: "/models/{handle}/name"}, response: {result: {encoding: text}}}
```

A call `withModel("m1")` sends `POST /models` with `{"model":"m1"}`; when the server answers `{"data": {"id": "7"}}`, the
result is the proxy of a new instance whose `name()` sends `GET /models/7/name`, and whose stop sends `DELETE /models/7`.
Its own `withModel` makes another instance with `release` at `/inner/{handle}`. The instances for the handles of
`withModel` have their own `report`; those of its inner `withModel` and of `maybeModel` have none, so the described values
stand. `maybeModel` has no `release`, so its instances free nothing, and it returns an empty `Optional` when `data.id`
is null.

A server with an error that has a message, from the tests of the shim (`CLIP_BINDING` in `HttpShimCallTest`):

```yaml
clip:
  request: {verb: GET, path: "/c/{id}"}
  response: {errors: {422: {error: ClipSilent, message: detail}}}
```

With the body `{"clipId": "x", "detail": "The clip is silent"}` a 422 raises `ClipSilentException` with that message,
the field `clipId` of `x`, and an `HttpFailureException` (status 422, the whole body) as its cause. With a body that has
no text at `detail`, the message is the declared one of `ClipSilentException`.
