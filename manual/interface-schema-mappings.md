<!-- covers: JH-I12, JH-I16, JH-I20, ES-D10, ES-D13, EO-D14, EO-D15, EO-D16, EO-D17, JH-I21, JH-I22, JH-D15, JH-D20, JH-I34, JH-D26, JH-I37, ES-D19, JH-D30, JH-I38, ES-D21, ES-D22, JH-D33, JH-I32, ES-D15, JH-D25, JH-I41, ES-D18, JH-D29, JH-I40, ES-D23, JH-D32, JH-I42, ES-D24, EO-D25, JH-I44, ES-D20, EO-D26, JH-D31, JH-I36, ES-D16, ES-D17, JH-D28, JH-I45, JH-D34, JH-I46, JH-D35, JH-I23, ES-D14, JH-I49, ES-D25, ES-D26, JH-I56, JH-D41, JH-D42 -->
# How the first interfaces map to OpenAPI and to Protobuf

The first version of the interface schema is proved by the plugin shim interface (EO-D10, ES-D10). It is written in the
schema, in `tengri-interfaces/src/main/resources/schemas/` (the module `tengri-interfaces`, JH-D15), and the generator
makes compiling Java from it, reading it from the class path (`FirstVersionProofTest`, `es_d10_*`). The `TengriProvider`
is not here: it is a host API that each language implements in its own way, with the Java interface as the reference
(EO-D16). This page shows on paper that the plugin shim interface also maps to OpenAPI (for a shim that talks
HTTP) and to Protobuf (for a shim that talks to a distributed plugin). The mappings are derived from the schema and do
not define it, and no generator for them exists yet. The wire form of a shim is that shim's own choice (EO-D12).

## Java

The generator makes one Java interface for the schema, with a method for each declared method. It writes the annotation
`@TengriInterface` of the core API (`com.diamondq.tengri`) on that interface, and the annotation holds the interface id
(ES-D6) of the schema, such as `@TengriInterface("PluginShim")`. The id does not depend on the Java name or package of
the interface. The annotation is kept at run time, and the host matches the interface id of a plugin to it (JH-D20).

### The Java type of an optional value

The generator writes an optional value `T?` in one of two ways, chosen by the option `--optional` (JH-D26, JH-I34).

| Place | `--optional=null` (the default) | `--optional=optional` |
|---|---|---|
| component of a record, field of an error, result of a method | the boxed type of `T`, which may be null (`int?` is `java.lang.Long`) | `java.util.Optional<T>` with `T` boxed (`int?` is `java.util.Optional<java.lang.Long>`) |
| optional element of a list or map | the boxed type of `T` (`[int?]` is `java.util.List<java.lang.Long>`) | an `Optional` too (`[int?]` is `java.util.List<java.util.Optional<java.lang.Long>>`) |
| optional parameter of a method (`optional: true`, or `T?`) | the boxed type of `T`, null when absent (ES-D7) | the same: the parameter stays nullable and is never an `Optional` |

The Javadoc of every optional component, field and parameter says "may be null" (`null` mode, and a parameter in both
modes) or "empty when absent" (`optional` mode).

### Overloads: `as:` and `@TengriMethod`

A method may have `as: name`, the name that a language with overloads gives the call (ES-D19). A method with no `as:`
presents its own name. The `as:` follows the naming rule (ES-D3), a method name that is also the `as:` of another method
is refused, and methods that share an `as:` must differ in the types of their parameters, not only in their names. The
schema name stays the identity of the method in a binding, an OpenAPI operation, a Protobuf `rpc` and the unknown-method
error, so the mappings below ignore `as:`.

The generated Java method is named by its `as:`, so two methods may share a Java name (JH-D30, JH-I37), and every
generated method carries `@TengriMethod("<schema name>")` of the core API, kept at run time. A proxy of a remote shim
reads the name from it, and a method with no annotation uses its Java name. The generator refuses two overloads whose
Java signatures are the same after erasure, such as `[A]` and `[B]` (both `java.util.List`).

```yaml
methods:
  renderWithVoice: {as: render, params: [{name: text, type: text}, {name: voice, type: text}], returns: bytes}
  renderRequest: {as: render, params: [{name: request, type: Request}], returns: bytes}
```

This gives `@TengriMethod("renderWithVoice") byte[] render(String text, String voice)` and
`@TengriMethod("renderRequest") byte[] render(Request request)`.

### Errors with a family, a message and a cause

An error may extend another error of the same schema with `extends:` (ES-D16, JH-I36). The base is itself an error that
can be raised. Inheritance is single, has no cycle and has no limit of depth.

```yaml
errors:
  SpeechEngine: {checked: true, message: The speech engine failed, fields: {engine: text}}
  VoiceNotFound: {extends: SpeechEngine, message: The voice was not found, fields: {voice: text}}
```

- A derived error has the `checked` of its base. It may leave `checked:` out; if it states it, it must match the base,
  or the schema is refused.
- A derived error has the fields of its base before its own, and does not repeat them. Its `message:` is its own and
  replaces the message of the base.
- A method that lists an error may raise that error or any error that extends it, so `errors: [SpeechEngine]` lets the
  method throw a `VoiceNotFound`. A binding maps the concrete error: the wire carries its name and all its fields.
- A field of an error may not be named `message` (ES-D17) or `cause` (JH-D28), nor like a method of `Throwable` or
  `Object`.

The `message:` is the default. Whoever raises the error may give another message for that occurrence, and a cause.

In Java (JH-D28) the class of an error extends the class of its base (an error with no base extends `Exception` or
`RuntimeException`, as its `checked` says), and it is `final` unless another error extends it. `SpeechEngineException`
has these members (shown with `--optional=null`; the nullness annotations are `@Nullable` from JSpecify):

| Member | Meaning |
|---|---|
| `public SpeechEngineException(String engine)` | the fields, with the declared message and no cause |
| `public SpeechEngineException(String engine, @Nullable String message, @Nullable Throwable cause)` | the fields of the base first, then its own; a null message is the declared one, a null cause is none |
| `protected SpeechEngineException(@Nullable Throwable cause, String message, String engine)` | passes the message and the cause up to the base, for the class that extends it |
| `public static final String MESSAGE` | the declared message, for translation and for tools |

The cause is set safely: the root class calls `super(message)` and then `initCause(cause)` only when the cause is not
null, because `super(message, null)` counts as a cause and a later `initCause` would fail. A caller matches an error by
its class and its fields, and never by its message (ES-D17 point 1). A shim that makes an error from the wire uses the
constructor whose last parameter is a `Throwable`; no field can be one.

## Rules

These rules are the rules of the mapping, and a later interface follows them too.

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
| `{Name: T}`, `Name` an enum (ES-D22) | `object` with `additionalProperties` of `T` and `propertyNames` of the schema of `Name` (`type: string` with the `enum` list); a 3.0 document has no `propertyNames`, so the description says that the keys are the values of `Name` | `map<string, T>`, the key is the name of the value; the receiver checks the key, as proto3 has no enum key of this kind |
| `any` (ES-D23) | the schema `Any`, an object with the required properties `type` (`string`, the type in the schema notation) and `value` (any JSON value, encoded as that type is); `any?` is not in `required`; a list or a map of `any` is an `array` or an object of `Any` | the message `Any` with `string type = 1` and the field `value = 2`, the JSON text of the value encoded as that type is (`google.protobuf.Value` where the file imports it); a list or a map of `any` is `repeated Any` or `map<string, Any>` |
| `plugin(Name)` and `plugin(Name)?`, as the result of a method only (ES-D20) | an opaque `handle`, a `string`; the property `result` is not in `required` for `plugin(Name)?`, as for any `T?` | an opaque `handle`, a `string`; `optional string` for `plugin(Name)?` |
| `T?` | the property is not in `required`, and is `null` or absent when absent | `optional T`, so that absence is told from the default |
| error | a response with status 409 for a declared error, and the schema `Error` with `name`, `message` and the fields of the error; `x-tengri-checked` holds the checked flag of ES-D4 | a `message` named for the error, sent in the `details` of a `google.rpc.Status` with the code `FAILED_PRECONDITION`; the checked flag is an option on the message |
| the built-in error for an invalid call or an unknown method (ES-D4) | status 400 for an invalid call and 404 for an unknown method, with the schema `Error` named `InvalidCall` | the code `INVALID_ARGUMENT` for an invalid call and `UNIMPLEMENTED` for an unknown method |
| a failure to authenticate (EO-D12) | status 401 | the code `UNAUTHENTICATED` |
| capability | not part of the API: it is in the descriptor file (ES-D6), and an OpenAPI document may list the types of the capabilities in `x-tengri-capabilities`; the type of a capability may be an enum or a list of an enum (ES-D21), listed there as that schema or an `array` of it; an optional capability (`text?`, ES-D26) is not in `required` of that list, and the rules of `capabilityRules` (ES-D25) are in `x-tengri-capability-rules`, a list of `{name, expression}` | not part of the API: the same descriptor, and the types may be listed in a file option; the rules of `capabilityRules` may be listed in a file option as the `x-cel` list of a record |

## Enums as capabilities and as map keys

Two forms use an enum that the schema declares (JH-I38). In both, a value is the name of a value of the enum, written as
text.

- A capability may have the type of an enum, `grade: Grade`, or of a list of one, `grades: "[Grade]"` (ES-D21). The
  descriptor (ES-D6) holds the name, or a list of names, as text, and a name that the enum does not have is refused when
  the descriptor is checked. On the wire it is the `text` (or `texts`) of a `CapabilityValue` (ES-D13, ES-D24). The
  generated typed form of the capabilities (a record named for the interface with the suffix `Capabilities`) has the
  generated enum for an enum capability and an unmodifiable `java.util.List<Grade>` for a list. There is no set type: a
  list of an enum is a list, and a language turns it into a set. The mappings to OpenAPI and Protobuf are those of the
  rules table: the descriptor is not part of the API, and a list of an enum is an `array` of the enum schema (OpenAPI)
  or `repeated` of its names as `string` (Protobuf).
- A map may be keyed by an enum, `{Grade: int}` (ES-D22). Not every value of the enum has to be a key. In Java it is
  `java.util.Map<Grade, java.lang.Long>` (JH-D33), and `{text: T}` stays `java.util.Map<java.lang.String, T>`. A key that
  is not an enum (a record, an undeclared name, `int`) is refused when the schema is read. In JSON the keys are the
  names. In OpenAPI 3.1 the keys are `propertyNames` with the `enum` list, as the rules table says, and in Protobuf the
  map is `map<string, T>` with the name as the key; the receiver checks the key in both, and a key that is not a value
  of the enum is the invalid-call error on read.

## The any type

A value of the type `any` is one of the allowed types, tagged so that every language and every binding can carry which
type it is (ES-D23, JH-I40). It may be written `any`, `any?`, `[any]` or `{text: any}` (and be the value of a map keyed
by an enum, `{Grade: [any]}`), but not as a capability type and not as a map key, and a declared type cannot be named
`any`. It is not a union (ES-D2): it names no alternatives to branch on.

- **Java (JH-D32).** `any` is `java.lang.Object`, `any?` is `@Nullable Object` (`java.util.Optional<Object>` with the
  optional style). `com.diamondq.tengri.TengriAny` gives the tag of a Java value: `Long` is `int`, `Double` is `float`,
  `Boolean` is `bool`, `String` is `text`, `byte[]` is `bytes`, `Path` is `file`, a `List` is `[any]`, a `Map` (with
  `String` keys) is `{text: any}`, and a generated record or enum is its name. Any other class (`Integer`, `Float`, a
  `Set`, a record that the interface does not declare, `null`, an `Optional`) is refused with
  `TengriInvalidCallException`. `TengriAny.check(tag, value, declaredClasses)` checks a tag against a value, and a typed
  tag such as `[text]` or `{Grade: int}` is accepted too.
- **The record.** A generated record with an `any` component (also inside a list, a map or an optional) has a compact
  constructor that checks it, so a wrong class is refused wherever the record is made, also by a binding that reads it.
- **The error (JH-D35).** A generated error class checks its own `any` fields in its constructor in the same way (a
  base checks the fields it declares), with no rules, so a wrong class raises `TengriInvalidCallException` there too.
- **The call (JH-D35).** `com.diamondq.tengri.AnyCallCheck.arguments(method, args)` and `result(method, result)` check
  the `any` parameters and result of a call from the declared types of the Java method (an `Object` is an `any`; a
  list, a map, an optional and a record are walked into). A shim runs them so that a plugin refuses a wrong class
  wherever it runs. A record or enum is one that the interface declares when it is in the package of the interface.
- **The wire (ES-D23 point 3).** The envelope is `{"type": "int", "value": 5}` in every binding, and a list or a map of
  `any` has an envelope for each element. See the rules table for OpenAPI and Protobuf. A writer that has only a list or
  map writes the tag `[any]` or `{text: any}`.
- **In a rule.** An `any` is the pair `{type, value}`, so `v.type == 'int' && v.value > 3` is a rule on a field `v: any`
  (the next section). In the rules of an outer record, the `any` fields of a nested record are pairs too, so
  `inner.v.type == 'int'` works for a field `inner` of a record that has `v: any`.

## A method that returns a plugin

The result of a method may be a plugin of the interface itself, written `plugin(Name)` or `plugin(Name)?` (ES-D20,
JH-I44), as in medialy, where `withModel` returns a speech engine bound to one model:

```yaml
interface: Speech
methods:
  withModel:
    params:
      - {name: model, type: text}
    returns: "plugin(Speech)"
```

- **Where it may be written.** Only as the result of a method, plain or optional. A parameter, a field, a capability, a
  list or a map cannot hold a plugin, and `Name` must be the interface that the schema itself declares. Anything else is
  refused when the schema is read.
- **OpenAPI and Protobuf (ES-D20 point 3).** The result is an opaque `handle` of type text. How a remote shim carries it
  is the business of that binding.
- **Java (JH-D31).** The generated method returns the interface itself (`Speech withModel(String model)`), and
  `java.util.Optional<Speech>` with the optional style and `plugin(Name)?` (a `@Nullable Speech` with the null style).
  The generated interface carries `@com.diamondq.tengri.TengriReturnsPlugin`, which marks it for the proxy of the core
  API.
- **What the host does (EO-D25, EO-D26, JH-D31).** The in-JVM shims put `TengriProxy` around the plugin object of a
  marked interface (`PluginChildren.wrap` does it). Every plugin interface gets the proxy, marked or not (JH-D41): an unmarked interface no
longer gets the real object, and its proxy only holds the swappable target. A plugin
  that a marked method returns becomes a child instance: it has its own instance id, the plugin id
  `<parentPluginId>/<method>` with the schema name of the method, the interface of its parent, the capability values that
  its parent has, and `parentInstanceId`. It is private: `running()` of the shim lists it, but `find` and `get` of the
  provider skip it. `Tengri.instanceOf(Object)` gives the instance of a plugin object that the host knows, which is how
  a caller finds the instance of a child to stop. A plugin that returns itself, or an instance that it got from the
  provider, makes no child: the caller gets that instance, which is still owned by whoever started it. The caller owns a
  child, and it ends with its parent: `Tengri.stop` stops the children of an instance first, and a shim stops them when
  it closes. A call on an object whose instance has stopped raises `IllegalStateException`, and `restart` and
  `reconfigure` of a child raise `NotRestartable` (the host wraps it in a `TengriException`).
- **The close of the host (JH-D34, JH-I45).** `Tengri` implements `AutoCloseable`. `close()` stops every running instance
  of every shim, the children of an instance before it, and then closes each shim that is `AutoCloseable`. An instance
  that fails to stop does not prevent the others from stopping: the failures are collected and raised at the end as one
  `TengriException` (the first is its cause, the others are suppressed). A second `close()` does nothing. A call on an
  object whose instance has stopped raises `IllegalStateException`, the Java error for an instance that is gone.
  `Tengri.knownInstance(Object)` is public, next to `instanceOf`: it gives the instance and the plugin object that the
  host hands out for it, which the shims in other modules use to give a caller a known instance (EO-D26).

## Rules on a record

A record may have a `rules:` list (ES-D15, JH-D25, JH-I32). A rule is a name and an expression in CEL, the Common
Expression Language. The expression is over the names of the fields, written bare, and is true for a valid record. A
rule name is used once in a record, and only a record has rules (not an enum, an error or a method).

```yaml
types:
  Emotion:
    record:
      value: float
      label: "text?"
    rules:
      - inRange: "value >= 0.0 && value <= 1.0"
      - labelNotEmpty: "!has(label) || label != ''"
```

- **Checked when the schema is read.** Each expression is type-checked against the field types. A rule that names an
  unknown field, does not parse, or has a result that is not `bool` is refused with the position of the expression. A
  field that is optional is tested with `has(field)`, which is false for an absent value, whichever way Java writes
  it (a null or an empty `java.util.Optional`). A rule that uses an optional field without `has` fails when the field
  is absent.
- **A field as a CEL value.** `bool` is a bool, `int` an int, `float` a double, `text` and `file` a string, `bytes` bytes,
  `[T]` a list, `{text: T}` and `{Name: T}` a map, an enum its name (a string, so `color == 'red'`), and a record a map
  of its fields, with an absent optional field left out (so `has(inner.note)` works).
- **In Java.** The generated record has a compact constructor that hands its components to the `RecordRules` checker of
  the core API, which compiles each expression once per record type (when the class is loaded) and evaluates them in
  the order written. A record that breaks a rule is not made: the constructor raises `TengriInvalidCallException`, whose
  message names the rule, the record and the expression. The rule holds wherever the record is made, also when a
  binding reads it by calling the constructor. A rule that cannot be evaluated (such as one on an absent value with no
  `has`) is the same error.
- **OpenAPI.** The rule is carried as the extension `x-cel` of the schema of the record, a list of
  `{name, expression}` entries, for a reader of the document. The receiver enforces the rule whether the document
  carries it or not.
- **Protobuf.** The rule is carried as a protovalidate rule on the `message`, `option (buf.validate.message).cel = {id:
  "inRange", expression: "this.value >= 0.0 && this.value <= 1.0"}`. protovalidate writes the fields as `this.value`,
  so the mapping adds the prefix `this.` to each field name; the receiver enforces the rule whether the file carries it
  or not. These two mappings are on paper, as the others of this page.

## The capabilities of an instance

An interface that declares `capabilities:` may say that an instance has values of its own (ES-D18, JH-D29, JH-I41), with
the key `instanceCapabilities: true` beside `capabilities:`. The flag is refused on an interface with no capabilities.

```yaml
capabilities:
  repeatable: Repeatability
  secure: bool
instanceCapabilities: true
```

- **The method.** The interface then has the method `capabilities(described)`. The parameter is the typed record of the
  described values and the result is the typed record of the instance's own values, or absent, which means that the
  described values stand. It is not written in `methods:`, and the name `capabilities` is reserved: no method may have
  it or use it as its `as:` (with the flag or without), and it has no overload.
- **In Java.** The method is a `default` method of the generated interface with `@TengriMethod("capabilities")`. It
  returns null (an empty `java.util.Optional` with `--optional=optional`), so a plugin that has only static values
  implements nothing, and one that has values of its own overrides it.
- **The typed record.** `<Interface>Capabilities` has `toValues()`, the `{text: CapabilityValue}` of the wire (ES-D13): a
  `bool` is `flag`, an `int` is `number`, `text` is `text`, `[text]` is `texts`, an enum is the `text` of its name and a
  list of an enum is `texts` of the names. The static `fromValues(map)` is the reverse. It raises
  `TengriInvalidCallException` for a capability that is missing, a value of the wrong type (or with more than one field
  set) and a name that the enum does not have (the name is case sensitive); a name in the map that the interface does
  not declare, such as `pluginId`, is ignored. `TYPES` is a constant `Map<String, String>` from the name of a capability
  to its type as the schema writes it (`bool`, `int`, `text`, `[text]`, an enum name or `[Enum]`), which the provider
  gives the filter (JH-D33).
- **OpenAPI and Protobuf.** The method is an ordinary method of the interface, `capabilities` with the described
  values as the body and the answer as the result, and a binding that leaves it unmapped means "no answer". These
  mappings are on paper, as the others of this page.

Streaming (ES-D9) is not in the first version, so no method maps to a streaming `rpc` or an event stream, and a model
that adds streaming later adds a stream marker to the method, which maps to `stream` in Protobuf.

## Rules and optional values of the capabilities

The capabilities of an interface may have rules and optional values (ES-D25, ES-D26, JH-I49).

```yaml
capabilities:
  minAge: int
  maxAge: int
  pronunciationType: "PronunciationType?"
  note: "text?"
capabilityRules:
  - ordered: "minAge <= maxAge"
  - typeNeedsNote: "!has(pronunciationType) || has(note)"
```

- **The key.** `capabilityRules:` is beside `capabilities:` and is a list of rules in the form of the rules of a record
  (ES-D15): a name and a CEL expression over the names of the capabilities, written bare, true for valid values. It is
  refused when the interface declares no capabilities. The reader checks each expression against the capability types
  (a `bool`, an `int`, text, an enum as its name, and a list of text or of an enum names as a list of text). An unknown
  name or a result that is not boolean is refused, with the position of the expression.
- **The optional type.** A capability type with `?` is optional: `bool?`, `int?`, `text?` or an enum with `?`. A list is
  not optional (an absent list is an empty one), so `[text]?` and `[Enum]?` are refused. An absent value is a name left
  out of the descriptor (ES-D6) and out of the values of an instance. An empty text is a value. A rule tests an optional
  capability with `has(name)`.
- **In Java.** In `<Interface>Capabilities` an optional component is the boxed type, marked `@Nullable`
  (`java.util.Optional<...>` with `--optional=optional`): `Boolean`, `Long`, `String` or the enum. `toValues()` leaves an
  absent value out, `fromValues` reads a name that is not in the map as absent, and a value that is not optional and not
  in the map is still `TengriInvalidCallException`. `TYPES` keeps the `?`, such as `"text?"`.
- **The rules in the record.** The compact constructor of the record checks every rule, so a rule holds wherever the record
  is made, in `fromValues` as well. A value set that breaks one is `TengriInvalidCallException`, whose message names
  the rule. A descriptor that is checked with the schema is refused in the same way, with the rule named.
- **OpenAPI and Protobuf.** A rule and an optional capability are not part of the API, as a capability is not. The
  rules may be listed, for a reader of the document, as the extension named in the rules table, and the receiver
  enforces them whether the document lists them or not. These mappings are on paper, as the others of this page.

## PluginShim

Schema: `PluginShim.yaml` (EO-D14, EO-D15, ES-D13). Its types are `ConfigEntryKind`, `PluginRef`, `PluginInstance`,
`PluginConfig`, `PluginShimConfig`, `ConfigEntryDescription`, `PluginShimConfigDescription`, `CapabilityValue`,
`PluginDescription` and `DiscoverResult`. Its errors are `PluginNotFound`, `PluginInstanceNotFound`, `NotRestartable`,
`PluginFailed`, `AuthenticationFailed`, `ShimNotConfigured` and `ConfigInvalid`. It has no capabilities (EO-D15), and its methods are
`describeShim`, `configShim`, `discover`, `describe`, `start`, `stop`, `restart`, `reconfigure` and `running`.

### Types

The rules above apply to each: a record is an OpenAPI object schema in `components/schemas` and a Protobuf `message`,
and a field of the form `T?` is not in `required` in OpenAPI and is `optional` in Protobuf.

| Type | OpenAPI | Protobuf |
|---|---|---|
| `ConfigEntryKind` | `type: string` with the `enum` `flag`, `number`, `text`, `texts` | `enum ConfigEntryKind { CONFIG_ENTRY_KIND_UNSPECIFIED = 0; flag = 1; number = 2; text = 3; texts = 4; }` |
| `PluginRef` (`pluginId`, `interfaceId`, both `text`) | object, both properties `string` and required | `message PluginRef { string pluginId = 1; string interfaceId = 2; }` |
| `PluginInstance` (`instanceId` `text`, `plugin` `PluginRef`, `capabilities` `{text: CapabilityValue}`, EO-D17; `parentInstanceId` `text?`, EO-D25) | object, `instanceId` a `string`, `plugin` a `$ref` to `PluginRef` and `capabilities` an object with `additionalProperties` a `$ref` to `CapabilityValue`, all required; `capabilities` holds the values of that instance, which can differ from the values of its plugin; `parentInstanceId` a `string`, not required, set only for a child instance | `message PluginInstance { string instanceId = 1; PluginRef plugin = 2; map<string, CapabilityValue> capabilities = 3; optional string parentInstanceId = 4; }` |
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
| `restart` | `POST /PluginShim/restart`, body `{instance}`, response `204`, or `NotRestartable` for a child instance | `rpc Restart(RestartRequest) returns (RestartResponse)`, the request is `PluginInstance instance = 1;`, the response is empty |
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
| `NotRestartable` | yes | `restart`, `reconfigure` of a child instance (EO-D25) | status 409, `Error` with the field `instanceId` | `message NotRestartable { string instanceId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `PluginFailed` | yes | `start`, `stop`, `restart`, `reconfigure` | status 409, `Error` with the fields `pluginId` and `reason` | `message PluginFailed { string pluginId = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `AuthenticationFailed` | no | every method but `describeShim` and `configShim` | status 401, `Error` with the field `pluginId` | `message AuthenticationFailed { string pluginId = 1; }` in the `details` of a `Status` with `UNAUTHENTICATED` |
| `ShimNotConfigured` | no | every method but `describeShim` and `configShim` | status 409, `Error` with no field | `message ShimNotConfigured {}` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `ConfigInvalid` | yes | `configShim`, `start`, `reconfigure` | status 409, `Error` with the fields `entry` (the name of the config entry) and `reason` | `message ConfigInvalid { string entry = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |

### Capabilities

The interface has none (EO-D15). The capability values of a plugin are data, in the `capabilities` map of
`PluginDescription` (ES-D13), and are mapped as that type above; the names and types of those capabilities are declared
by the interface of the plugin and are written in its descriptor (ES-D6), not in this interface.

## Configuration

Schema: `Configuration.yaml` (ES-D14, P-C8): a store that a host queries for the values of config entries (EO-D15). It is
a plugin interface like any other and not a host API (EO-D16). Its types are `RequesterKind`, `Requester`,
`ConfigEntryKind` and `ConfigEntryDescription`; `ConfigEntryKind` and `ConfigEntryDescription` have the shape of the
types of the same name in `PluginShim` and are mapped as there. It has no errors: an entry that the store does not know
is absent from the answer, which is not an error (ES-D14 point 3). Its one capability is `priority`, and its one method
is `lookup`. The Java package of the interface is `com.diamondq.tengri.configuration`.

### Types

| Type | OpenAPI | Protobuf |
|---|---|---|
| `RequesterKind` | `type: string` with the `enum` `shim`, `plugin` | `enum RequesterKind { REQUESTER_KIND_UNSPECIFIED = 0; shim = 1; plugin = 2; }` |
| `Requester` (`kind` `RequesterKind`, `id` `text`) | object, `kind` a `$ref` to `RequesterKind` and `id` a `string`, both required | `message Requester { RequesterKind kind = 1; string id = 2; }` |
| `ConfigEntryKind` | `type: string` with the `enum` `flag`, `number`, `text`, `texts` | `enum ConfigEntryKind { CONFIG_ENTRY_KIND_UNSPECIFIED = 0; flag = 1; number = 2; text = 3; texts = 4; }` |
| `ConfigEntryDescription` (`name`, `description`, `kind`, `required`, `secret`, `defaultValue` `text?`) | object, `name` and `description` a `string`, `kind` a `$ref` to `ConfigEntryKind`, `required` and `secret` a `boolean`, all required, and `defaultValue` a `string` that is not required | `message ConfigEntryDescription { string name = 1; string description = 2; ConfigEntryKind kind = 3; bool required = 4; bool secret = 5; optional string defaultValue = 6; }` |

### Methods

| Method | OpenAPI | Protobuf |
|---|---|---|
| `lookup` | `POST /Configuration/lookup`, body `{requester, entries}` a `$ref` to `Requester` and an `array` of `$ref` `ConfigEntryDescription`, both required, response `200` with `{result}` an object with `additionalProperties` of `string`, the values found by entry name | `rpc Lookup(LookupRequest) returns (LookupResponse)`, the request is `Requester requester = 1; repeated ConfigEntryDescription entries = 2;`, the response is `map<string, string> result = 1;` |

A store makes its key from the requester (ES-D14 point 2): `<pluginId>.<entry>` when `kind` is `plugin`, and
`shim.<shimId>.<entry>` when `kind` is `shim`. A secret entry is answered as any other.

### Errors

The interface has none. A built-in error of an invalid call or an unknown method (ES-D4) is carried as for any
interface.

### Capabilities

| Capability | Type | OpenAPI | Protobuf |
|---|---|---|---|
| `priority` | `int` | a value in the `capabilities` map of the descriptor and of the instance (ES-D13), with the `integer` property `number` of `CapabilityValue` set | `CapabilityValue.number`, an `optional int64` |

An implementation with no value for `priority` has priority 0 (ES-D14 point 4), which the host applies when it reads the
descriptor.
