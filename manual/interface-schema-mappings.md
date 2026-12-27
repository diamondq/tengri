<!-- covers: JH-I12, ES-D10, JH-D15 -->
# How the first interfaces map to OpenAPI and to Protobuf

The first version of the interface schema is proved by two interfaces (ES-D10): the plugin shim interface (EO-D10) and
the `TengriProvider` (P-C2). Both are written in the schema, in
`tengri-interfaces/src/main/resources/schemas/` (the module `tengri-interfaces`, JH-D15), and the generator makes
compiling Java from each, reading them from the class path (`FirstVersionProofTest`, `es_d10_*`). This page shows on paper that each also maps to OpenAPI (for a shim that talks
HTTP) and to Protobuf (for a shim that talks to a distributed plugin). The mappings are derived from the schema and do
not define it, and no generator for them exists yet. The wire form of a shim is that shim's own choice (EO-D12).

## Rules

These rules are the same for both interfaces.

| Schema | OpenAPI 3.1 | Protobuf (proto3) |
|---|---|---|
| interface | one tag, and a path for each method | one `service` |
| method | `POST /<Interface>/<method>`, with `operationId` `<method>` | one `rpc <Method>(<Method>Request) returns (<Method>Response)` |
| parameters, in order | the properties of the JSON request body, in the declared order, those not optional listed in `required` | the fields of `<Method>Request`, numbered 1, 2, ... in the declared order |
| result | the `200` response body, a JSON object with one property `result`; a method with no result answers `204` | the one field `result` (number 1) of `<Method>Response`; a method with no result has an empty `<Method>Response` |
| `bool`, `int`, `float`, `text` | `boolean`, `integer` (`int64`), `number` (`double`), `string` | `bool`, `int64`, `double`, `string` |
| `bytes` | `string` with `format: byte` | `bytes` |
| `file` | `string`, the shared path, as the shim translates it (ES-D8) | `string`, the shared path |
| record | a schema in `components/schemas`, an object with its fields as properties | a `message` |
| enum | a schema of `type: string` with an `enum` list | an `enum`, with a first constant `<ENUM>_UNSPECIFIED = 0` added, as proto3 requires |
| `[T]` | `array` of `T` | `repeated T` (a list of a list or of a map is wrapped in a message) |
| `{text: T}` | `object` with `additionalProperties` of `T` | `map<string, T>` (a map of a list or of a map is wrapped in a message) |
| `T?` | the property is not in `required`, and is `null` or absent when absent | `optional T`, so that absence is told from the default |
| error | a response with status 409 for a declared error, and the schema `Error` with `name`, `message` and the fields of the error; `x-tengri-checked` holds the checked flag of ES-D4 | a `message` named for the error, sent in the `details` of a `google.rpc.Status` with the code `FAILED_PRECONDITION`; the checked flag is an option on the message |
| the built-in error for an invalid call or an unknown method (ES-D4) | status 400 for an invalid call and 404 for an unknown method, with the schema `Error` named `InvalidCall` | the code `INVALID_ARGUMENT` for an invalid call and `UNIMPLEMENTED` for an unknown method |
| a failure to authenticate (EO-D12) | status 401 | the code `UNAUTHENTICATED` |
| capability | not part of the API: it is in the descriptor file (ES-D6), and an OpenAPI document may list the types of the capabilities in `x-tengri-capabilities` | not part of the API: the same descriptor, and the types may be listed in a file option |

Streaming (ES-D9) is not in the first version, so no method maps to a streaming `rpc` or an event stream, and a model
that adds streaming later adds a stream marker to the method, which maps to `stream` in Protobuf.

## PluginShim

Schema: `PluginShim.yaml`. Its types are `PluginRef`, its errors are `PluginNotFound`, `PluginFailed` and
`AuthenticationFailed`, its capabilities are `placement` and `scansPlugins`, and its methods are `start`, `stop`,
`isReady`, `restart` and `handOver`.

### Types

- `PluginRef` is a record of `pluginId` (`text`) and `settings` (`{text: text}?`).
  - OpenAPI: the schema `PluginRef`, an object whose property `pluginId` is a `string` and is required, and whose
    property `settings` is an object with `additionalProperties` of `string` and is not required.
  - Protobuf: `message PluginRef { string pluginId = 1; map<string, string> settings = 2; }`. A map cannot be
    `optional` in proto3, so the absence of `settings` is an empty map, and a shim that must tell the two apart wraps
    it in a message of its own.

### Methods

Every method takes `plugin` (a `PluginRef`), and `handOver` also takes `shimId` (`text`).

| Method | OpenAPI | Protobuf |
|---|---|---|
| `start` | `POST /PluginShim/start`, body `{plugin}`, response `204` | `rpc Start(StartRequest) returns (StartResponse)`, the response is empty |
| `stop` | `POST /PluginShim/stop`, body `{plugin}`, response `204` | `rpc Stop(StopRequest) returns (StopResponse)`, the response is empty |
| `isReady` | `POST /PluginShim/isReady`, body `{plugin}`, response `200` with `{result}` a `boolean` | `rpc IsReady(IsReadyRequest) returns (IsReadyResponse)`, the response is `bool result = 1;` |
| `restart` | `POST /PluginShim/restart`, body `{plugin}`, response `204` | `rpc Restart(RestartRequest) returns (RestartResponse)`, the response is empty |
| `handOver` | `POST /PluginShim/handOver`, body `{plugin, shimId}` both required, response `204` | `rpc HandOver(HandOverRequest) returns (HandOverResponse)`, the request has `PluginRef plugin = 1; string shimId = 2;`, the response is empty |

### Errors

| Error | Checked | Raised by | OpenAPI | Protobuf |
|---|---|---|---|---|
| `PluginNotFound` | yes | `start`, `stop`, `isReady`, `restart`, `handOver` | status 409, `Error` with the field `pluginId` | `message PluginNotFound { string pluginId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `PluginFailed` | yes | `start`, `stop`, `restart`, `handOver` | status 409, `Error` with the fields `pluginId` and `reason` | `message PluginFailed { string pluginId = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `AuthenticationFailed` | no | `start`, `stop`, `isReady`, `restart` | status 401, `Error` with the field `pluginId` | `message AuthenticationFailed { string pluginId = 1; }` in the `details` of a `Status` with `UNAUTHENTICATED` |

### Capabilities

- `placement` is a `text` and `scansPlugins` is a `bool` (ES-D5). Neither is a call. Both are written in the descriptor
  of the shim (ES-D6), where the capability filter of ES-D11 reads them without starting the shim. An OpenAPI document
  lists them in `x-tengri-capabilities` as `{placement: string, scansPlugins: boolean}`.

## TengriProvider

Schema: `TengriProvider.yaml`. It has no declared type, its error is `SelectionFailed`, it has no capability, and its
one method is `find`. The schema has no generics (ES-D2), so `find` returns the ids of the matching plugins as
`[text]`, and each language turns them into its own list of instances (EO-D9; in Java `List<T>`, JH-D14), which is a
rule of the language binding and is not in the schema or in either mapping. The schema names the method `find` and the
shim operation `handOver`, because `select` and `delegate` are reserved words of other languages (ES-D3, ES-D12); the Java
`TengriProvider<T>` of JH-D14 has the same method, `List<T> find(String criteria)`.

### Methods

| Method | OpenAPI | Protobuf |
|---|---|---|
| `find` | `POST /TengriProvider/find`, body `{criteria}` (`string`, required, the filter of ES-D11), response `200` with `{result}` an `array` of `string` | `rpc Find(FindRequest) returns (FindResponse)`, the request is `string criteria = 1;`, the response is `repeated string result = 1;` |

### Errors

| Error | Checked | Raised by | OpenAPI | Protobuf |
|---|---|---|---|---|
| `SelectionFailed` | no | `find` | status 409, `Error` with the fields `criteria` and `reason` | `message SelectionFailed { string criteria = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |

A malformed filter is not a declared error: it is the built-in error for an invalid call (see the rules above).
