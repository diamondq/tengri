<!-- covers: JH-I12, JH-I16, ES-D10, ES-D13, EO-D14, EO-D15, JH-D15 -->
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

Schema: `PluginShim.yaml` (EO-D14, EO-D15, ES-D13). Its types are `ConfigEntryKind`, `PluginRef`, `PluginInstance`,
`PluginConfig`, `PluginShimConfig`, `ConfigEntryDescription`, `PluginShimConfigDescription`, `CapabilityValue`,
`PluginDescription` and `DiscoverResult`. Its errors are `PluginNotFound`, `PluginInstanceNotFound`, `PluginFailed`,
`AuthenticationFailed`, `ShimNotConfigured` and `ConfigInvalid`. It has no capabilities (EO-D15), and its methods are
`describeShim`, `configShim`, `discover`, `describe`, `start`, `stop`, `restart`, `reconfigure` and `running`.

### Types

The rules above apply to each: a record is an OpenAPI object schema in `components/schemas` and a Protobuf `message`,
and a field of the form `T?` is not in `required` in OpenAPI and is `optional` in Protobuf.

| Type | OpenAPI | Protobuf |
|---|---|---|
| `ConfigEntryKind` | `type: string` with the `enum` `flag`, `number`, `text`, `texts` | `enum ConfigEntryKind { CONFIG_ENTRY_KIND_UNSPECIFIED = 0; flag = 1; number = 2; text = 3; texts = 4; }` |
| `PluginRef` (`pluginId`, `interfaceId`, both `text`) | object, both properties `string` and required | `message PluginRef { string pluginId = 1; string interfaceId = 2; }` |
| `PluginInstance` (`instanceId` `text`, `plugin` `PluginRef`) | object, `instanceId` a `string` and `plugin` a `$ref` to `PluginRef`, both required | `message PluginInstance { string instanceId = 1; PluginRef plugin = 2; }` |
| `PluginConfig` (`settings`, `{text: text}`) | object, `settings` an object with `additionalProperties` of `string`, required | `message PluginConfig { map<string, string> settings = 1; }` |
| `PluginShimConfig` (`settings`, `{text: text}`) | the same as `PluginConfig` | `message PluginShimConfig { map<string, string> settings = 1; }` |
| `ConfigEntryDescription` (`name`, `description`, `kind`, `required`, `secret`, `defaultValue`) | object, `kind` a `$ref` to `ConfigEntryKind`, `required` and `secret` a `boolean`, `defaultValue` a `string` that is not required | `message ConfigEntryDescription { string name = 1; string description = 2; ConfigEntryKind kind = 3; bool required = 4; bool secret = 5; optional string defaultValue = 6; }` |
| `PluginShimConfigDescription` (`entries`, `[ConfigEntryDescription]`) | object, `entries` an `array` of `$ref` `ConfigEntryDescription`, required | `message PluginShimConfigDescription { repeated ConfigEntryDescription entries = 1; }` |
| `CapabilityValue` (`flag`, `number`, `text`, `texts`, all optional, exactly one set, ES-D13) | object with four properties (`boolean`, `integer`, `string`, `array` of `string`), none required, and `minProperties: 1`, `maxProperties: 1` to state that one is set | `message CapabilityValue { optional bool flag = 1; optional int64 number = 2; optional string text = 3; optional TextList texts = 4; }` with `message TextList { repeated string values = 1; }`, because an `optional` list is not possible in proto3; a `oneof` is not used so that the wire form stays the same as the schema |
| `PluginDescription` (`plugin`, `entries`, `capabilities`) | object, `plugin` a `$ref` to `PluginRef`, `entries` an `array` of `$ref` `ConfigEntryDescription`, `capabilities` an object with `additionalProperties` a `$ref` to `CapabilityValue`, all required | `message PluginDescription { PluginRef plugin = 1; repeated ConfigEntryDescription entries = 2; map<string, CapabilityValue> capabilities = 3; }` |
| `DiscoverResult` (`seed`, `plugins`, `removed`, `full`) | object, `seed` a `string`, `plugins` and `removed` an `array` of `$ref` `PluginRef`, `full` a `boolean`, all required | `message DiscoverResult { string seed = 1; repeated PluginRef plugins = 2; repeated PluginRef removed = 3; bool full = 4; }` |

### Methods

| Method | OpenAPI | Protobuf |
|---|---|---|
| `describeShim` | `POST /PluginShim/describeShim`, no body properties, response `200` with `{result}` a `$ref` to `PluginShimConfigDescription` | `rpc DescribeShim(DescribeShimRequest) returns (DescribeShimResponse)`, the request is empty, the response is `PluginShimConfigDescription result = 1;` |
| `configShim` | `POST /PluginShim/configShim`, body `{config}` a `PluginShimConfig`, response `204` | `rpc ConfigShim(ConfigShimRequest) returns (ConfigShimResponse)`, the request is `PluginShimConfig config = 1;`, the response is empty |
| `discover` | `POST /PluginShim/discover`, body `{seed}` a `string` that is not required, response `200` with `{result}` a `DiscoverResult` | `rpc Discover(DiscoverRequest) returns (DiscoverResponse)`, the request is `optional string seed = 1;`, the response is `DiscoverResult result = 1;` |
| `describe` | `POST /PluginShim/describe`, body `{plugin}` a `PluginRef`, response `200` with `{result}` a `PluginDescription` | `rpc Describe(DescribeRequest) returns (DescribeResponse)`, the request is `PluginRef plugin = 1;`, the response is `PluginDescription result = 1;` |
| `start` | `POST /PluginShim/start`, body `{plugin, config}` a `PluginRef` and a `PluginConfig`, both required, response `200` with `{result}` a `PluginInstance` | `rpc Start(StartRequest) returns (StartResponse)`, the request is `PluginRef plugin = 1; PluginConfig config = 2;`, the response is `PluginInstance result = 1;` |
| `stop` | `POST /PluginShim/stop`, body `{instance}` a `PluginInstance`, response `204`, also for an instance that is gone | `rpc Stop(StopRequest) returns (StopResponse)`, the request is `PluginInstance instance = 1;`, the response is empty |
| `restart` | `POST /PluginShim/restart`, body `{instance}`, response `204` | `rpc Restart(RestartRequest) returns (RestartResponse)`, the request is `PluginInstance instance = 1;`, the response is empty |
| `reconfigure` | `POST /PluginShim/reconfigure`, body `{instance, config}`, response `204` | `rpc Reconfigure(ReconfigureRequest) returns (ReconfigureResponse)`, the request is `PluginInstance instance = 1; PluginConfig config = 2;`, the response is empty |
| `running` | `POST /PluginShim/running`, no body properties, response `200` with `{result}` an `array` of `$ref` `PluginInstance` | `rpc Running(RunningRequest) returns (RunningResponse)`, the request is empty, the response is `repeated PluginInstance result = 1;` |

The calls that need the shim to be configured raise `ShimNotConfigured` until `configShim` has been called (EO-D15), and
a transport carries that error like any other. `start` and `restart` answer only when the instance is usable, so the
HTTP request or the `rpc` stays open until then (EO-D14); asynchronous start is not in this version.

### Errors

| Error | Checked | Raised by | OpenAPI | Protobuf |
|---|---|---|---|---|
| `PluginNotFound` | yes | `describe`, `start` | status 409, `Error` with the field `pluginId` | `message PluginNotFound { string pluginId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `PluginInstanceNotFound` | yes | `restart`, `reconfigure` (not `stop`) | status 409, `Error` with the field `instanceId` | `message PluginInstanceNotFound { string instanceId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `PluginFailed` | yes | `start`, `stop`, `restart`, `reconfigure` | status 409, `Error` with the fields `pluginId` and `reason` | `message PluginFailed { string pluginId = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `AuthenticationFailed` | no | every method but `describeShim` and `configShim` | status 401, `Error` with the field `pluginId` | `message AuthenticationFailed { string pluginId = 1; }` in the `details` of a `Status` with `UNAUTHENTICATED` |
| `ShimNotConfigured` | no | every method but `describeShim` and `configShim` | status 409, `Error` with no field | `message ShimNotConfigured {}` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `ConfigInvalid` | yes | `configShim`, `start`, `reconfigure` | status 409, `Error` with the fields `entry` (the name of the config entry) and `reason` | `message ConfigInvalid { string entry = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |

### Capabilities

The interface has none (EO-D15). The capability values of a plugin are data, in the `capabilities` map of
`PluginDescription` (ES-D13), and are mapped as that type above; the names and types of those capabilities are declared
by the interface of the plugin and are written in its descriptor (ES-D6), not in this interface.

## TengriProvider

Schema: `TengriProvider.yaml`. It has no declared type, its error is `SelectionFailed`, it has no capability, and its
one method is `find`. The schema has no generics (ES-D2), so `find` returns the ids of the matching plugins as
`[text]`, and each language turns them into its own list of instances (EO-D9; in Java `List<T>`, JH-D14), which is a
rule of the language binding and is not in the schema or in either mapping. The schema names the method `find` and the
shim operation `handOver` of the first version, because `select` and `delegate` are reserved words of other languages (ES-D3, ES-D12); the Java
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
