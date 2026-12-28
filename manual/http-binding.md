<!-- covers: EH-I1, JP-I5, EH-D1, EH-D2, EH-D3, EH-D4, EH-D5, EH-D6, JP-D7, JP-D8, JP-D9, JP-D10, JP-D11, JP-D12, JP-D13, JP-D14, JP-I6 -->
# Writing a plugin as a server (the HTTP binding)

A plugin can be a server that a host reaches over HTTP(S), such as a text-to-speech server. The plugin is one YAML file,
`<pluginId>.yaml`, in a folder that the HTTP shim reads. The file holds the descriptor of the plugin and the binding,
which says what request each method of the interface makes and how the response becomes the result or an error. The
file is declarative: it is data, not a script. A server that it cannot describe is served by an adapter class (below).

## The plugin file

| Key | Meaning |
|---|---|
| `pluginId` | required: the plugin id (letters, digits, `.`, `_` and `-`) |
| `interfaceId` | required: the id of the YAML interface that the plugin implements |
| `capabilities` | optional: a map of names to a boolean, a whole number, a text or a list of texts |
| `defaults` | optional: default values of config entries (a text, a whole number or a boolean) |
| `requires` | optional: the services that the server needs, see "A server that a service starts" |
| `binding` | required, and a map (it may be empty): the binding of the interface |
| `javaInterface` | optional, for the Java shim only: the fully qualified name of the Java interface |
| `adapter` | optional, for the Java shim only: the fully qualified name of an adapter class |

A file with no `binding` key, or with a `binding` that is not a map, is not a plugin: the shim skips it with a logged
warning. A file does not hold the base URL or a credential; those are config entries of the plugin.

The Java shim needs the Java interface to make an object. With `javaInterface`, it loads that interface (which must carry
`@TengriInterface` with the `interfaceId` of the file) and makes a proxy that makes the calls. With `adapter` (and no
`javaInterface`), it makes the adapter class, which has a public constructor with one `PluginConfig` parameter and
implements the interface. A file with neither names no Java object, and the host gets an error when it asks for one. The
Java interface must be compiled with `-parameters`, because a parameter is named by its Java name.

## Config entries

An instance is started with a config. The entries are `baseUrl` (required: an absolute http or https URL),
`trustStore` (optional: the path of a trust store file for TLS), `trustStorePassword` (optional, secret: the password of
the trust store file; with none, the store is read with none), `timeoutSeconds` (a positive whole number, 30 by default)
and each name that the binding writes as `{config.name}`. An entry that only appears in the headers of requests is
secret. A name in `defaults` that is no entry is ignored with a warning. A trust store that the password does not open,
or that holds no certificate (such as a PKCS12 store of `keytool` read with no password), is a `ConfigInvalid` for
`trustStore` when the instance starts or is reconfigured.

## A server that a service starts

A server that a local program runs (a plugin of the process shim with a `service` binding) is named in `requires`. The
Java shim needs the `Service` class that the host generated, so each entry names it:

```yaml
requires:
  - plugin: kokoro-process          # the plugin id of the service
    javaInterface: com.example.gen.Service   # the host's generated Service interface
    shared: false                   # optional, true by default
```

When the instance starts, the shim starts the service, reads `endpoints()` and uses the value of the key `baseUrl` as
the base URL, so `baseUrl` is not a required entry. A `baseUrl` in the config of the instance, or in `defaults`, wins,
and the service is still started. With no `baseUrl` from either, the start fails with `ConfigInvalid` for `baseUrl` and
the service is stopped. `shared: false` gives the instance its own process of the service; otherwise instances whose
service has the same config use one process, which ends with the last of them. The service stops when the instance
stops or the shim is closed, and `restart` starts it again if it no longer runs. The shim needs the Tengri object
(`TengriAware`), which the host gives it; a file with a `javaInterface` that is not found, or not a `Service` interface,
is skipped as malformed.

## The methods

Under `binding`, `methods` maps the name of each method of the interface to a `request` and a `response`. `health` is an
optional `request` and `ok` that the shim makes when an instance starts or restarts, with no parameters; without it the
shim only connects to the base URL. A status of 401 or 403 on the `health` request that `ok` does not name is an
`AuthenticationFailed` with the plugin id; any other status that is not in `ok` is a `PluginFailed`.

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
- `text`: the body as a `String`.
- `bytes`: the body as `byte[]`.
- `none`: no result (a `void` method).

An `errors` status makes the declared error `<Name>Exception` of the interface's package, with the fields of a JSON body
and an `HttpFailureException` as its cause that holds the status and the body. A status in neither `ok` nor `errors` is
an error of the shim, not of the interface: a 401 or 403 is `AuthenticationFailedException`, any other is
`HttpFailureException` (with `status()` and `body()`). A connection that fails or times out is
`HttpShimUnavailableException`.

## Example

A text-to-speech interface and a Kokoro-like server. This is the file that the tests of the shim read
(`src/test/resources/kokoro-tts.yaml` of `tengri-java-shim-http`):

```yaml
pluginId: kokoro-tts
interfaceId: TextToSpeech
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
