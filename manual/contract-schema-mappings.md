<!-- covers: JH-I12, JH-I16, JH-I20, ES-D10, ES-D13, EO-D14, EO-D15, EO-D16, EO-D17, JH-I21, JH-I22, JH-D15, JH-D20, JH-I34, JH-D26, JH-I37, ES-D19, JH-D30, JH-I38, ES-D21, ES-D22, JH-D33, JH-I32, ES-D15, JH-D25, JH-I41, ES-D18, JH-D29, JH-I60, ES-D28, JH-D43, JH-I40, ES-D23, JH-D32, JH-I42, ES-D24, EO-D35, JH-I44, ES-D20, EO-D26, JH-D31, JH-I36, ES-D16, ES-D17, JH-D28, JH-I45, JH-D34, JH-I46, JH-D35, JH-I23, ES-D14, JH-I49, ES-D25, ES-D26, JH-I56, JH-D41, JH-D42, JH-I62, ES-D30, JH-I63, ES-D29, ES-D31, JH-D45, JH-I64, ES-D32, ES-D33, JH-I65, ES-D34, JH-D47, JH-I66, ES-D35, JH-D48, JH-I70, JH-I73, EO-D34, EO-D36, ES-D36, JH-D49, JH-I77, EO-D42, ES-D37, ES-D38, EO-D43, JH-I83 -->
# How the first contracts map to OpenAPI and to Protobuf

The first version of the contract schema is proved by the shim contract (EO-D10, ES-D10). It is written in the
schema, in `tengri-schemas/src/main/resources/schemas/` (the module `tengri-schemas`, JH-D15), and the generator
makes compiling Java from it, reading it from the class path (`FirstVersionProofTest`, `es_d10_*`). The `ComponentFinder`
is not here: it is a host API that each language implements in its own way, with the Java interface as the reference
(EO-D16). This page shows on paper that the shim contract also maps to OpenAPI (for a shim that talks
HTTP) and to Protobuf (for a shim that talks to a distributed component). The mappings are derived from the schema and do
not define it, and no generator for them exists yet. The wire form of a shim is that shim's own choice (EO-D12).

## The namespace and the id

A schema starts with two keys, in this order, and the reader refuses a schema that leaves out the first or turns them
round (ES-D30, JH-I62):

```yaml
namespace: com.diamondq.tengri
contract: Shim
```

The namespace is required, with no default. It is dotted, in lower-case ASCII letters and digits, with a period between
segments (`com.acme`, `org.example.speech2`). It is the one name that may have periods: a period in the name of a type, an
error, a field or a method is still refused (ES-D3).

The id of a declaration, a type, an error or the contract itself, is the namespace, a period, the contract name in lower
case, a period and the name:

| Declaration | Id |
|---|---|
| the contract `Shim` | `com.diamondq.tengri.shim.Shim` |
| the type `ConfigEntryKind` of `Shim` | `com.diamondq.tengri.shim.ConfigEntryKind` |
| the error `NotFound` of `Shim` | `com.diamondq.tengri.shim.NotFound` |

The id does not change when the generator is given another Java package. The id of the contract is the id that a
descriptor, `ComponentRef.contractId` and the key of an import carry.

The file of a schema, in a folder or in a zip, is at the id with its periods as folders and `.yaml`:
`com/diamondq/tengri/shim/Shim.yaml`. The reader checks that the path and the two lines agree. When the generator is
given one file, the path of the file ends with that path. Two contracts of one namespace whose names differ only in
case (`Store` and `STORE`) are refused, because they have one id form.

## Imports and the search path

A schema takes the types and errors of other contracts with a top-level `imports:` (ES-D29, ES-D31, JH-D45, JH-I63). It
is a map from the id of a contract to a list of names, to `{as: Alias, names: [...]}`, or to nothing:

```yaml
namespace: com.acme
contract: Store
imports:
  com.acme.common.Common: [Color, Point]
  com.acme.geo.Geo: {as: G, names: [Point]}
  com.acme.audit.Audit:
```

A contract appears once: a repeated key is an error. A contract may have only `types:` and `errors:`, with no `methods:`
and no `capabilities:`; it is imported, and it cannot be the `contractId` of a component.

The generator finds an imported contract by its id on a search path. The command line takes the path as the repeatable
option `--import-path=<folder or .zip>`, and the entries are searched in the order given:

```
java -jar tengri-java-schema-generator-cli.jar --import-path=schemas --import-path=lib/common.zip \
  schemas/com/acme/store/Store.yaml out com.acme.store
```

- A contract is the file at its id with the periods as folders and `.yaml`, such as
  `com/acme/common/Common.yaml`, in a folder or in a zip.
- A zip is read in memory. A zip with an entry whose path is absolute or has `..` is refused.
- The same contract id on two entries is fine if the files are identical, and an error if they differ.
- An imported contract is only read to check and link the schema. It is never generated again: its classes come from
  the JAR of its library.
- A contract that is not on the path, or a listed name that the contract does not declare, is an error that names both.
- Types and errors are used by value, so a cycle of imports through them is an error. A cycle that goes only through
  `instance(...)` results (an import with no names, used only there) is allowed. All declarations are loaded before
  they are linked.

### Writing an imported name: bare, qualified, aliased

A listed name is written bare. Any name of an imported contract is written `Contract.Name`, where `Contract` is its
short name (the contract name, the part of the id after the last period) or its alias, so the key alone is enough for
that (ES-D29, JH-I64). A type name has at most one period.

```yaml
namespace: com.acme
contract: Store
imports:
  com.acme.common.Common: [Color]                 # Color is bare; Common.Point is qualified
  com.other.common.Common: {as: OtherCommon}      # a second Common, so it needs an alias
types:
  Pen: {record: {color: Color, same: Common.Color, at: Common.Point, theirs: OtherCommon.Money}}
errors:
  Lost: {extends: Common.Missing, message: lost}  # an imported error may be a base
methods:
  draw: {errors: [Common.Gone]}                   # and may be raised
```

- `OtherCommon.Money` and `Common.Money` are two different types, because the id of each is its own namespace, the
  contract name in lower case and the name. The alias is the qualifier in this schema only and renames nothing in the
  other contract.
- Two bare names that clash (two imports that list one name, or an import that lists a name that the schema declares)
  and two imports with one short name and no alias are an error at the import line. An alias that is the short name of
  another import is the same clash.
- A qualified name of a contract that is not imported is an error that names the missing import. Imports are not
  transitive: a schema imports each name that it writes.
- The key of a map may be an imported enum (`{Common.Color: int}`), and the type of a capability may be an imported enum
  or a list of one (ES-D33); the value is checked against the values of that enum.
- `instance(Name)` may name the contract of the schema, or an imported contract by its short name or alias (ES-D32). It
  is still a method result only. An imported contract that has no methods cannot be returned.
- A method may list an imported error in `errors`, and an error may `extends` an imported error. Its fields may not
  repeat a field of the imported family, and a `checked:` that it states must be the one of the root of that family
  (ES-D16).

## Java

The generator makes one Java interface for the schema, with a method for each declared method. It writes the annotation
`@Contract` of the core API (`com.diamondq.tengri`) on that contract, and the annotation holds the full contract id
(ES-D6, ES-D30), such as `@Contract("com.diamondq.tengri.shim.Shim")`. The id does not depend on the Java name or package
of the contract. The annotation is kept at run time, and the host matches the contract id of a component to it (JH-D20).
A contract with no `methods:` gets its types and errors and no interface (ES-D31 point 3, JH-I65).

### The Java package and the classes of an imported contract

The Java package of a contract is its namespace, a period and the contract name in lower case (ES-D30, JH-D45 point 3,
JH-I65): `com.diamondq.tengri.shim` for `Shim`, and `com.acme.common` for the `Common` of namespace `com.acme`. The
generated files go in the folders of that package. The id of the contract does not change with the package.

- The command line option `--package=<contract id>=<package>` maps one contract id to a package, and it is repeatable.
  It sets the package of the contract that is generated, and it gives the package in which the classes of an imported
  contract are found, so a project that imports a contract that was built with such an option gives the same option.
  The third argument `<package>` of the command line stays and is the same as `--package=<id of the schema>=<package>`;
  both for one id is an error, and with neither the package is the default one.
- A type or an error of an imported contract is written as the class of the contract that declares it, in the package
  of that contract, such as `com.acme.common.Color`, and no class is written for it (JH-D45 point 4). The class of an
  error is `<package of the contract that declares it>.<name>Exception`, in a record, an error field, a parameter, a
  result, a `throws` clause, the `extends` of an error and the enum of a capability. `instance(Common)` of an imported
  contract is the interface of that contract in its package.
- The generated source of a contract that imports `Common` compiles against the classes of `Common` only: the JAR of
  the library of `Common` is on the class path, and the contract that imports it writes none of its classes.

### The Java type of an optional value

The generator writes an optional value `T?` in one of two ways, chosen by the option `--optional` (JH-D26, JH-I34).

| Place | `--optional=null` (the default) | `--optional=optional` |
|---|---|---|
| component of a record, field of an error, result of a method | the boxed type of `T`, which may be null (`int?` is `java.lang.Long`) | `java.util.Optional<T>` with `T` boxed (`int?` is `java.util.Optional<java.lang.Long>`) |
| optional element of a list or map | the boxed type of `T` (`[int?]` is `java.util.List<java.lang.Long>`) | an `Optional` too (`[int?]` is `java.util.List<java.util.Optional<java.lang.Long>>`) |
| optional parameter of a method (`optional: true`, or `T?`) | the boxed type of `T`, null when absent (ES-D7) | the same: the parameter stays nullable and is never an `Optional` |

The Javadoc of every optional component, field and parameter says "may be null" (`null` mode, and a parameter in both
modes) or "empty when absent" (`optional` mode).

### Overloads: `as:` and `@ContractMethod`

A method may have `as: name`, the name that a language with overloads gives the call (ES-D19). A method with no `as:`
presents its own name. The `as:` follows the naming rule (ES-D3), a method name that is also the `as:` of another method
is refused, and methods that share an `as:` must differ in the types of their parameters, not only in their names. The
schema name stays the identity of the method in a binding, an OpenAPI operation, a Protobuf `rpc` and the unknown-method
error, so the mappings below ignore `as:`.

The generated Java method is named by its `as:`, so two methods may share a Java name (JH-D30, JH-I37), and every
generated method carries `@ContractMethod("<schema name>")` of the core API, kept at run time. A proxy of a remote shim
reads the name from it, and a method with no annotation uses its Java name. The generator refuses two overloads whose
Java signatures are the same after erasure, such as `[A]` and `[B]` (both `java.util.List`).

```yaml
methods:
  renderWithVoice: {as: render, params: [{name: text, type: text}, {name: voice, type: text}], returns: bytes}
  renderRequest: {as: render, params: [{name: request, type: Request}], returns: bytes}
```

This gives `@ContractMethod("renderWithVoice") byte[] render(String text, String voice)` and
`@ContractMethod("renderRequest") byte[] render(Request request)`.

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
  method throw a `VoiceNotFound`. A binding maps the concrete error: the wire carries its full id (see "Imported types
  and the id of an error" below, ES-D35) and all its fields.
- A field of an error may not be named `message` (ES-D17) or `cause` (JH-D28), nor like a method of `Throwable` or
  `Object`.

The `message:` is the default. Whoever raises the error may give another message for that occurrence, and a cause.

In Java (JH-D28) the class of an error extends the class of its base (an error with no base extends `Exception` or
`RuntimeException`, as its `checked` says), and it is never `final` (JH-D47), so that another contract may extend it. `SpeechEngineException`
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

These rules are the rules of the mapping, and a later contract follows them too.

| Schema | OpenAPI 3.1 | Protobuf (proto3) |
|---|---|---|
| contract | one tag, and a path for each method | one `service` |
| method | `POST /<Contract>/<method>`, with `operationId` `<method>` | one `rpc <Method>(<Method>Request) returns (<Method>Response)` |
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
| `instance(Name)` and `instance(Name)?`, as the result of a method only (ES-D20) | an opaque `handle`, a `string`; the property `result` is not in `required` for `instance(Name)?`, as for any `T?` | an opaque `handle`, a `string`; `optional string` for `instance(Name)?` |
| `T?` | the property is not in `required`, and is `null` or absent when absent | `optional T`, so that absence is told from the default |
| error | a response with status 409 for a declared error, and the schema `Error` with `name` (the full id of the error, ES-D35), `message` and the fields of the error; `x-tengri-checked` holds the checked flag of ES-D4 | a `message` named for the error (its full id on the wire, ES-D35), sent in the `details` of a `google.rpc.Status` with the code `FAILED_PRECONDITION`; the checked flag is an option on the message |
| the built-in error for an invalid call or an unknown method (ES-D4) | status 400 for an invalid call and 404 for an unknown method, with the schema `Error` named `InvalidCall` | the code `INVALID_ARGUMENT` for an invalid call and `UNIMPLEMENTED` for an unknown method |
| a failure to authenticate (EO-D12) | status 401 | the code `UNAUTHENTICATED` |
| capability | not part of the API: it is in the descriptor file (ES-D6), and an OpenAPI document may list the types of the capabilities in `x-tengri-capabilities`; the type of a capability may be an enum or a list of an enum (ES-D21), listed there as that schema or an `array` of it; an optional capability (`text?`, ES-D26) is not in `required` of that list, and the rules of `capabilityRules` (ES-D25) are in `x-tengri-capability-rules`, a list of `{name, expression}` | not part of the API: the same descriptor, and the types may be listed in a file option; the rules of `capabilityRules` may be listed in a file option as the `x-cel` list of a record |

## Enums as capabilities and as map keys

Two forms use an enum that the schema declares (JH-I38). In both, a value is the name of a value of the enum, written as
text.

- A capability may have the type of an enum, `grade: Grade`, or of a list of one, `grades: "[Grade]"` (ES-D21). The
  descriptor (ES-D6) holds the name, or a list of names, as text, and a name that the enum does not have is refused when
  the descriptor is checked. On the wire it is the `text` (or `texts`) of a `CapabilityValue` (ES-D13, ES-D24). The
  generated typed form of the capabilities (a record named for the contract with the suffix `Capabilities`) has the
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

An unknown name is always the invalid-call error (ES-D34, JH-D45 point 5, JH-I65). Every generated Java enum has the
static reader `fromName(String)`, which returns the value of that name (the name is case sensitive) and otherwise raises
`TengriInvalidCallException` with a message that names the enum and the name, such as `The name 'blue' is not a value of
the enum 'Color'`. The reader of a capability (`fromValues`) does the same for an enum capability, and for an imported
enum too. Neither uses `valueOf` of the language, whose message is the language's own.

## The any type

A value of the type `any` is one of the allowed types, tagged so that every language and every binding can carry which
type it is (ES-D23, JH-I40). It may be written `any`, `any?`, `[any]` or `{text: any}` (and be the value of a map keyed
by an enum, `{Grade: [any]}`), but not as a capability type and not as a map key, and a declared type cannot be named
`any`. It is not a union (ES-D2): it names no alternatives to branch on.

- **Java (JH-D32).** `any` is `java.lang.Object`, `any?` is `@Nullable Object` (`java.util.Optional<Object>` with the
  optional style). `com.diamondq.tengri.TengriAny` gives the tag of a Java value: `Long` is `int`, `Double` is `float`,
  `Boolean` is `bool`, `String` is `text`, `byte[]` is `bytes`, `Path` is `file`, a `List` is `[any]`, a `Map` (with
  `String` keys) is `{text: any}`, and a generated record or enum is its name. Any other class (`Integer`, `Float`, a
  `Set`, a record that the contract does not declare, `null`, an `Optional`) is refused with
  `TengriInvalidCallException`. `TengriAny.check(tag, value, declaredClasses)` checks a tag against a value, and a typed
  tag such as `[text]` or `{Grade: int}` is accepted too.
- **The record.** A generated record with an `any` component (also inside a list, a map or an optional) has a compact
  constructor that checks it, so a wrong class is refused wherever the record is made, also by a binding that reads it.
- **The error (JH-D35).** A generated error class checks its own `any` fields in its constructor in the same way (a
  base checks the fields it declares), with no rules, so a wrong class raises `TengriInvalidCallException` there too.
- **The call (JH-D35).** `com.diamondq.tengri.AnyCallCheck.arguments(method, args)` and `result(method, result)` check
  the `any` parameters and result of a call from the declared types of the Java method (an `Object` is an `any`; a
  list, a map, an optional and a record are walked into). A shim runs them so that a component refuses a wrong class
  wherever it runs. A record or enum is one that the contract declares when it is in the package of the contract.
- **The wire (ES-D23 point 3).** The envelope is `{"type": "int", "value": 5}` in every binding, and a list or a map of
  `any` has an envelope for each element. See the rules table for OpenAPI and Protobuf. A writer that has only a list or
  map writes the tag `[any]` or `{text: any}`.
- **In a rule.** An `any` is the pair `{type, value}`, so `v.type == 'int' && v.value > 3` is a rule on a field `v: any`
  (the next section). In the rules of an outer record, the `any` fields of a nested record are pairs too, so
  `inner.v.type == 'int'` works for a field `inner` of a record that has `v: any`.

## A method that returns an instance

The result of a method may be a component of the contract itself, written `instance(Name)` or `instance(Name)?` (ES-D20,
JH-I44), as in medialy, where `withModel` returns a speech engine bound to one model:

```yaml
contract: Speech
methods:
  withModel:
    params:
      - {name: model, type: text}
    returns: "instance(Speech)"
```

- **Where it may be written.** Only as the result of a method, plain or optional. A parameter, a field, a capability, a
  list or a map cannot hold a component, and `Name` must be the contract that the schema itself declares. Anything else is
  refused when the schema is read.
- **OpenAPI and Protobuf (ES-D20 point 3).** The result is an opaque `handle` of type text. How a remote shim carries it
  is the business of that binding.
- **Java (JH-D31).** The generated method returns the contract itself (`Speech withModel(String model)`), and
  `java.util.Optional<Speech>` with the optional style and `instance(Name)?` (a `@Nullable Speech` with the null style).
  The generated interface carries `@com.diamondq.tengri.ReturnsInstance`, which marks it for the proxy of the core
  API.
- **What the host does (EO-D34, EO-D35, EO-D36, JH-D49).** The in-JVM shims put `TengriProxy` around the instance of every
  contract, marked or not (JH-D41): a caller holds the proxy, never the real object, and one instance has one proxy.
  At each call the proxy converts an argument or a result of a component type (a contract that carries `@Contract`, or
  an `Optional` of one as a result) that the host knows (`Tengri.knownInstance`) into the proxy of its instance,
  `this` included. A result of a component type that the host does not know raises `ComponentFailed`, and no shim
  makes an instance of it: a method returns data, or a component that the host already runs. A component that another
  component made, by asking the finder for it (`acquire` with `StartPolicy.ALWAYS`), is an ordinary instance: its own
  instance id and `ComponentRef`, listed by `running()`, found by `find` and `acquire`, and restarted and reconfigured
  from its config. Its creator owns it and stops it with `ComponentFinder.stop`; the stop, `restart` and `reconfigure`
  of the creator do not stop it, and there is no reference counting. `Tengri.instanceOf(Object)` gives the instance of
  an object that the host knows. A call on an object whose instance has stopped raises `IllegalStateException`.
- **A config entry that is a component (ES-D36, EO-D34).** A config entry of kind `instance` takes the instance id of a
  running instance, as text, and gives the contract of that instance in its `contractId` (an entry of this kind with no
  `contractId` is `ConfigInvalid`). Before it calls a shim, the host checks that the value, or the default of the
  entry, names a running instance of that contract (JH-D18), and raises `ConfigInvalid` that names the entry when it
  does not. The shim then hands the component the proxy of the instance, which it gets with `Tengri.instanceById`.
  The reference is not counted: when the instance stops, the config that names it stays as it is, and the next call
  through the proxy raises `IllegalStateException`. A capability value cannot be a component reference, so the filter
  stays on data.
- **A declared dependency (EO-D42, ES-D37).** An entry of kind `instance` may also give a `filter`, a capability filter
  (ES-D11; the id of a component is the filter `(componentId=<id>)`), and a `shared` flag, which is true when it is
  absent; only an entry of kind `instance` may give either. When the caller, a store and the default give no value, the
  host acquires an instance of the contract that matches the filter before it starts the component (`IF_NONE` with
  `shared` true, `ALWAYS` with `shared` false), so a provider starts before its consumer, and gives its instance id as
  the value, which the shim turns into the proxy. A value of the caller wins. A provider that is missing is
  `ConfigInvalid` that names the entry. A provider that fails to start fails the start with the failures of the finder
  (EO-D39), and a dependency that makes a cycle is refused as a cycle of the finder (EO-D40). The host records the
  dependency as an edge from the component to its provider, for the order of the close (JH-D53). An entry with no
  `filter` stays as above. `describe` may raise `ComponentFailed` for a component that is broken, and `discover` may
  raise the checked error `DiscoverFailed` (`reason`) for a fault that leaves no component to attach to (ES-D37).
- **The close of the host (JH-D34, JH-I45).** `Tengri` implements `AutoCloseable`. `close()` stops every running instance
  of every shim, and then closes each shim that is `AutoCloseable`. A consumer stops before the providers that it
  acquired through its handle (also one that already ran) or was given in config (JH-D53); the reverse of the start,
  across all shims, breaks ties and cycles. A `close()` of a component that throws is `ComponentFailed` from `stop`, and
  the instance is gone all the same. An instance
  that fails to stop does not prevent the others from stopping: the failures are collected and raised at the end as one
  `TengriException` (the first is its cause, the others are suppressed). A second `close()` does nothing. A call on an
  object whose instance has stopped raises `IllegalStateException`, the Java error for an instance that is gone.
  `Tengri.knownInstance(Object)` is public, next to `instanceOf`: it gives the instance and the instance that the
  host hands out for it, which the shims in other modules use to hand over the proxy of a known instance (EO-D34).
  `Tengri.instanceById(String)` gives a running instance by the instance id of the host.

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

A contract that declares `capabilities:` has a typed record of them (ES-D28, JH-D43, JH-I60), for the described values and
for the values that an instance reports. The schema says nothing more about an instance that reports its own values: the
flag that made a contract report its own values and the method `capabilities(described)` are gone, a schema that has the
old key is refused as an unknown key (with no alias), and the name `capabilities` is not reserved for a method. Whether an instance reports its
values is decided by its language or its binding (EO-D33), and not by the schema.

- **The typed record.** `<Contract>Capabilities` has `toValues()`, the `{text: CapabilityValue}` of the wire (ES-D13): a
  `bool` is `flag`, an `int` is `number`, `text` is `text`, `[text]` is `texts`, an enum is the `text` of its name and a
  list of an enum is `texts` of the names. The static `fromValues(map)` is the reverse. It raises
  `TengriInvalidCallException` for a capability that is missing, a value of the wrong type (or with more than one field
  set) and a name that the enum does not have (the name is case sensitive); a name in the map that the contract does
  not declare, such as `componentId`, is ignored. `TYPES` is a constant `Map<String, String>` from the name of a capability
  to its type as the schema writes it (`bool`, `int`, `text`, `[text]`, an enum name or `[Enum]`), which the finder
  gives the filter (JH-D33).
- **The record stays.** The record is written for every contract that declares capabilities, with or without methods, and
  its rules (ES-D25) hold wherever it is made.

Streaming (ES-D9) is not in the first version, so no method maps to a streaming `rpc` or an event stream, and a model
that adds streaming later adds a stream marker to the method, which maps to `stream` in Protobuf.

## Rules and optional values of the capabilities

The capabilities of a contract may have rules and optional values (ES-D25, ES-D26, JH-I49).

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
  refused when the contract declares no capabilities. The reader checks each expression against the capability types
  (a `bool`, an `int`, text, an enum as its name, and a list of text or of an enum names as a list of text). An unknown
  name or a result that is not boolean is refused, with the position of the expression.
- **The optional type.** A capability type with `?` is optional: `bool?`, `int?`, `text?` or an enum with `?`. A list is
  not optional (an absent list is an empty one), so `[text]?` and `[Enum]?` are refused. An absent value is a name left
  out of the descriptor (ES-D6) and out of the values of an instance. An empty text is a value. A rule tests an optional
  capability with `has(name)`.
- **In Java.** In `<Contract>Capabilities` an optional component is the boxed type, marked `@Nullable`
  (`java.util.Optional<...>` with `--optional=optional`): `Boolean`, `Long`, `String` or the enum. `toValues()` leaves an
  absent value out, `fromValues` reads a name that is not in the map as absent, and a value that is not optional and not
  in the map is still `TengriInvalidCallException`. `TYPES` keeps the `?`, such as `"text?"`.
- **The rules in the record.** The compact constructor of the record checks every rule, so a rule holds wherever the record
  is made, in `fromValues` as well. A value set that breaks one is `TengriInvalidCallException`, whose message names
  the rule. A descriptor that is checked with the schema is refused in the same way, with the rule named.
- **OpenAPI and Protobuf.** A rule and an optional capability are not part of the API, as a capability is not. The
  rules may be listed, for a reader of the document, as the extension named in the rules table, and the receiver
  enforces them whether the document lists them or not. These mappings are on paper, as the others of this page.

## Imported types and the id of an error

Two rules of ES-D35 apply to every contract that imports from another (ES-D29, JH-I63).

**An error has its full id on the wire.** An error is named by its full id (ES-D30 point 2), the namespace, the
lower-case contract name and the name, and a reader matches the full id. This replaces the bare name that ES-D4 and
point 5 of ES-D16 spoke of. The `name` property of the OpenAPI schema `Error` and the name of the Protobuf message that is
sent in the `details` of a `Status` hold it, so `ComponentNotFound` of `Shim` is
`com.diamondq.tengri.shim.ComponentNotFound` on the wire. The built-in error of ES-D4 is `InvalidCall`, as before. An
error that a contract imports keeps the id of the contract that declares it, so two contracts that use one imported error
send one id. A tool and a reader still show the short name to people.

**An imported type is written into each document.** In OpenAPI and in Protobuf a type that a contract imports is
written into the document of each contract that uses it, with no reference across documents: an OpenAPI `$ref` points to
`components/schemas` of the same document and a Protobuf type is in the same `.proto` file, so no `import` of another
file is needed. The Java type is still one (JH-D45), the class of the contract that declares it, and the wire format does
not change: a type has the same fields and numbers in each document that holds it.

The Protobuf package is the namespace and the lower-case contract name, the same words as the Java package of a contract
(`JH-I65`), so `ConfigSource` is `package com.diamondq.tengri.configsource;`. It is the package of the types that the
document declares and of the copies of the imported ones.

Example. `ConfigSource` imports `ConfigEntryDescription` from `Common` (`com.diamondq.tengri.common.Common`):

```yaml
namespace: com.diamondq.tengri
contract: ConfigSource
imports:
  com.diamondq.tengri.common.Common: [ConfigEntryDescription]
```

| Where | What it holds |
|---|---|
| OpenAPI document of `ConfigSource` | `components/schemas` has `RequesterKind`, `Requester`, and the copies of `ConfigEntryDescription` and of its `ConfigEntryKind`, each written in full; `lookup` refers to them with `#/components/schemas/ConfigEntryDescription` |
| Protobuf file of `ConfigSource` | `package com.diamondq.tengri.configsource;` with `enum RequesterKind`, `message Requester`, `message ConfigEntryDescription` and `enum ConfigEntryKind`, and no `import` of a file of `Common` |
| OpenAPI and Protobuf of `Shim` | the same copies of `ConfigEntryDescription` and `ConfigEntryKind`, in `package com.diamondq.tengri.shim;`, with the same fields and numbers |
| Java | one class `com.diamondq.tengri.common.ConfigEntryDescription` (the package of `Common`) that both `Shim` and `ConfigSource` use |

`Common` has types and no methods (ES-D31 point 3), so it has no service, no `rpc` and no path of its own: it has no
document, and its types appear only in the documents of the contracts that import them.

## The kinds of a config value and the list encoding

The settings of a config are text, and the `ConfigEntryKind` of an entry says how the host reads it (EO-D43, ES-D38).
The host checks every value of a `ComponentConfig` against its kind for every shim, and a value that does not read is
`ConfigInvalid`, which names the entry:

| Kind | The value |
|---|---|
| `flag` | `true` or `false` |
| `number` | a whole number |
| `decimal` | a decimal number: digits with an optional sign and an optional decimal point, with no locale, no thousands separator and no exponent; `NaN` and `Infinity` are not decimals. The host reads it as a `BigDecimal` |
| `text` | the text itself |
| `texts` | a list, one item on each line, as below |
| `instance` | the `instanceId` of a running instance (ES-D36) |

A `texts` value has one item on each line. A newline in an item is `\n`, a carriage return is `\r` and a backslash is
`\\`; a backslash before any other character is an error. An item ends with a newline when it is written, so the empty
list is the empty text and a list of one empty item is a single newline. A reader accepts `\r\n` and `\r` as a line end
and a last item with no newline, and a final newline is not an extra empty item. A path in a `texts` entry may use a
forward slash on every system, and a backslash in a path is written doubled. In Java, `ConfigTexts.encode(List<String>)`
and `ConfigTexts.decode(String)` of `tengri-java-api` write and read it, and `decode` raises
`TengriInvalidCallException` for a bad escape (JH-D66 point 1).

## Shim

Schema: `Shim.yaml` (EO-D14, EO-D15, ES-D13). Its types are `ComponentRef`, `InstanceRef`, `ComponentConfig`,
`ShimConfig`, `ShimConfigDescription`, `CapabilityValue`, `ComponentDescription` and `DiscoverResult`; it imports
`ConfigEntryDescription` (with its `ConfigEntryKind`) from `Common`, which is written into its documents as above. Its errors are `ComponentNotFound`, `InstanceNotFound`, `NotRestartable`,
`ComponentFailed`, `DiscoverFailed`, `AuthenticationFailed`, `ShimNotConfigured` and `ConfigInvalid`. It has no capabilities (EO-D15), and its methods are
`describeShim`, `configShim`, `discover`, `describe`, `start`, `stop`, `restart`, `reconfigure` and `running`.

### Types

The rules above apply to each: a record is an OpenAPI object schema in `components/schemas` and a Protobuf `message`,
and a field of the form `T?` is not in `required` in OpenAPI and is `optional` in Protobuf.

| Type | OpenAPI | Protobuf |
|---|---|---|
| `ConfigEntryKind` | `type: string` with the `enum` `flag`, `number`, `text`, `texts`, `instance`, `decimal` | `enum ConfigEntryKind { CONFIG_ENTRY_KIND_UNSPECIFIED = 0; flag = 1; number = 2; text = 3; texts = 4; instance = 5; decimal = 6; }` |
| `ComponentRef` (`componentId`, `contractId`, both `text`) | object, both properties `string` and required | `message ComponentRef { string componentId = 1; string contractId = 2; }` |
| `InstanceRef` (`instanceId` `text`, `component` `ComponentRef`, `capabilities` `{text: CapabilityValue}`, EO-D17) | object, `instanceId` a `string`, `component` a `$ref` to `ComponentRef` and `capabilities` an object with `additionalProperties` a `$ref` to `CapabilityValue`, all required; `capabilities` holds the values of that instance, which can differ from the values of its component | `message InstanceRef { string instanceId = 1; ComponentRef component = 2; map<string, CapabilityValue> capabilities = 3; }` |
| `ComponentConfig` (`settings`, `{text: text}`) | object, `settings` an object with `additionalProperties` of `string`, required | `message ComponentConfig { map<string, string> settings = 1; }` |
| `ShimConfig` (`settings`, `{text: text}`) | the same as `ComponentConfig` | `message ShimConfig { map<string, string> settings = 1; }` |
| `ConfigEntryDescription` (`name`, `description`, `kind`, `required`, `secret`, `defaultValue`, `contractId`, `filter`, `shared`) | object, `kind` a `$ref` to `ConfigEntryKind`, `required` and `secret` a `boolean`, `defaultValue`, `contractId` and `filter` a `string` and `shared` a `boolean`, none of the four required | `message ConfigEntryDescription { string name = 1; string description = 2; ConfigEntryKind kind = 3; bool required = 4; bool secret = 5; optional string defaultValue = 6; optional string contractId = 7; optional string filter = 8; optional bool shared = 9; }` |
| `ShimConfigDescription` (`entries`, `[ConfigEntryDescription]`) | object, `entries` an `array` of `$ref` `ConfigEntryDescription`, required | `message ShimConfigDescription { repeated ConfigEntryDescription entries = 1; }` |
| `CapabilityValue` (`flag`, `number`, `text`, `texts`, all optional, exactly one set, ES-D13) | object with four properties (`boolean`, `integer`, `string`, `array` of `string`), none required, and `minProperties: 1`, `maxProperties: 1` to state that one is set | `message CapabilityValue { optional bool flag = 1; optional int64 number = 2; optional string text = 3; optional TextList texts = 4; }` with `message TextList { repeated string values = 1; }`, because an `optional` list is not possible in proto3; a `oneof` is not used so that the wire form stays the same as the schema |
| `ComponentDescription` (`component`, `entries`, `capabilities`) | object, `component` a `$ref` to `ComponentRef`, `entries` an `array` of `$ref` `ConfigEntryDescription`, `capabilities` an object with `additionalProperties` a `$ref` to `CapabilityValue`, all required | `message ComponentDescription { ComponentRef component = 1; repeated ConfigEntryDescription entries = 2; map<string, CapabilityValue> capabilities = 3; }` |
| `DiscoverResult` (`seed`, `components`, `removed`, `full`) | object, `seed` a `string`, `components` and `removed` an `array` of `$ref` `ComponentRef`, `full` a `boolean`, all required | `message DiscoverResult { string seed = 1; repeated ComponentRef components = 2; repeated ComponentRef removed = 3; bool full = 4; }` |

### Methods

| Method | OpenAPI | Protobuf |
|---|---|---|
| `describeShim` | `POST /Shim/describeShim`, no body properties, response `200` with `{result}` a `$ref` to `ShimConfigDescription` | `rpc DescribeShim(DescribeShimRequest) returns (DescribeShimResponse)`, the request is empty, the response is `ShimConfigDescription result = 1;` |
| `configShim` | `POST /Shim/configShim`, body `{config}` a `ShimConfig`, response `204` | `rpc ConfigShim(ConfigShimRequest) returns (ConfigShimResponse)`, the request is `ShimConfig config = 1;`, the response is empty |
| `discover` | `POST /Shim/discover`, body `{seed}` a `string` that is not required, response `200` with `{result}` a `DiscoverResult` | `rpc Discover(DiscoverRequest) returns (DiscoverResponse)`, the request is `optional string seed = 1;`, the response is `DiscoverResult result = 1;` |
| `describe` | `POST /Shim/describe`, body `{component}` a `ComponentRef`, response `200` with `{result}` a `ComponentDescription` | `rpc Describe(DescribeRequest) returns (DescribeResponse)`, the request is `ComponentRef component = 1;`, the response is `ComponentDescription result = 1;` |
| `start` | `POST /Shim/start`, body `{component, config}` a `ComponentRef` and a `ComponentConfig`, both required, response `200` with `{result}` an `InstanceRef` | `rpc Start(StartRequest) returns (StartResponse)`, the request is `ComponentRef component = 1; ComponentConfig config = 2;`, the response is `InstanceRef result = 1;` |
| `stop` | `POST /Shim/stop`, body `{instance}` an `InstanceRef`, response `204`, also for an instance that is gone | `rpc Stop(StopRequest) returns (StopResponse)`, the request is `InstanceRef instance = 1;`, the response is empty |
| `restart` | `POST /Shim/restart`, body `{instance}`, response `204`, or `NotRestartable` for an instance that the shim cannot rebuild from a config (EO-D27) | `rpc Restart(RestartRequest) returns (RestartResponse)`, the request is `InstanceRef instance = 1;`, the response is empty |
| `reconfigure` | `POST /Shim/reconfigure`, body `{instance, config}`, response `204` | `rpc Reconfigure(ReconfigureRequest) returns (ReconfigureResponse)`, the request is `InstanceRef instance = 1; ComponentConfig config = 2;`, the response is empty |
| `running` | `POST /Shim/running`, no body properties, response `200` with `{result}` an `array` of `$ref` `InstanceRef` | `rpc Running(RunningRequest) returns (RunningResponse)`, the request is empty, the response is `repeated InstanceRef result = 1;` |

The calls that need the shim to be configured raise `ShimNotConfigured` until `configShim` has been called (EO-D15), and
a transport carries that error like any other. `start` and `restart` answer only when the instance is usable, so the
HTTP request or the `rpc` stays open until then (EO-D14); asynchronous start is not in this version.

### Errors

The name in each row is the short name; on the wire the error has its full id, `com.diamondq.tengri.shim.<name>`
(ES-D35), so `ComponentNotFound` is `com.diamondq.tengri.shim.ComponentNotFound`.

| Error | Checked | Raised by | OpenAPI | Protobuf |
|---|---|---|---|---|
| `ComponentNotFound` | yes | `describe`, `start` | status 409, `Error` with the field `componentId` | `message ComponentNotFound { string componentId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `InstanceNotFound` | yes | `restart`, `reconfigure` (not `stop`) | status 409, `Error` with the field `instanceId` | `message InstanceNotFound { string instanceId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `NotRestartable` | yes | `restart`, `reconfigure` of an instance that the shim cannot rebuild from a config (EO-D27) | status 409, `Error` with the field `instanceId` | `message NotRestartable { string instanceId = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `ComponentFailed` | yes | `describe` (a component that is broken, ES-D37), `start`, `stop`, `restart`, `reconfigure` | status 409, `Error` with the fields `componentId` and `reason` | `message ComponentFailed { string componentId = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `DiscoverFailed` | yes | `discover`, for a fault that leaves no component to attach to (ES-D37) | status 409, `Error` with the field `reason` | `message DiscoverFailed { string reason = 1; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `AuthenticationFailed` | no | every method but `describeShim` and `configShim` | status 401, `Error` with the field `componentId` | `message AuthenticationFailed { string componentId = 1; }` in the `details` of a `Status` with `UNAUTHENTICATED` |
| `ShimNotConfigured` | no | every method but `describeShim` and `configShim` | status 409, `Error` with no field | `message ShimNotConfigured {}` in the `details` of a `Status` with `FAILED_PRECONDITION` |
| `ConfigInvalid` | yes | `configShim`, `start`, `reconfigure` | status 409, `Error` with the fields `entry` (the name of the config entry) and `reason` | `message ConfigInvalid { string entry = 1; string reason = 2; }` in the `details` of a `Status` with `FAILED_PRECONDITION` |

### Capabilities

The contract has none (EO-D15). The capability values of a component are data, in the `capabilities` map of
`ComponentDescription` (ES-D13), and are mapped as that type above; the names and types of those capabilities are declared
by the contract of the component and are written in its descriptor (ES-D6), not in this contract.

## ConfigSource

Schema: `ConfigSource.yaml` (ES-D14, P-C8): a store that a host queries for the values of config entries (EO-D15). It is
a contract like any other and not a host API (EO-D16). Its types are `RequesterKind` and `Requester`. It imports
`ConfigEntryDescription` from `Common`, with its `ConfigEntryKind`, and each document of `ConfigSource` holds them in
full (ES-D35, see "Imported types and the id of an error"); they are mapped as in `Shim`. The Protobuf package is
`com.diamondq.tengri.configsource`. It has no errors: an entry that the store does not know
is absent from the answer, which is not an error (ES-D14 point 3). Its one capability is `priority`, and its one method
is `lookup`. The Java package of the contract is `com.diamondq.tengri.configsource`.

### Types

| Type | OpenAPI | Protobuf |
|---|---|---|
| `RequesterKind` | `type: string` with the `enum` `shim`, `component` | `enum RequesterKind { REQUESTER_KIND_UNSPECIFIED = 0; shim = 1; component = 2; }` |
| `Requester` (`kind` `RequesterKind`, `id` `text`) | object, `kind` a `$ref` to `RequesterKind` and `id` a `string`, both required | `message Requester { RequesterKind kind = 1; string id = 2; }` |
| `ConfigEntryKind` | `type: string` with the `enum` `flag`, `number`, `text`, `texts`, `instance`, `decimal` | `enum ConfigEntryKind { CONFIG_ENTRY_KIND_UNSPECIFIED = 0; flag = 1; number = 2; text = 3; texts = 4; instance = 5; decimal = 6; }` |
| `ConfigEntryDescription` (`name`, `description`, `kind`, `required`, `secret`, `defaultValue` `text?`, `contractId` `text?`, `filter` `text?`, `shared` `bool?`) | object, `name` and `description` a `string`, `kind` a `$ref` to `ConfigEntryKind`, `required` and `secret` a `boolean`, all required, and `defaultValue`, `contractId` and `filter` a `string` and `shared` a `boolean`, none of the four required | `message ConfigEntryDescription { string name = 1; string description = 2; ConfigEntryKind kind = 3; bool required = 4; bool secret = 5; optional string defaultValue = 6; optional string contractId = 7; optional string filter = 8; optional bool shared = 9; }` |

### Methods

| Method | OpenAPI | Protobuf |
|---|---|---|
| `lookup` | `POST /Configuration/lookup`, body `{requester, entries}` a `$ref` to `Requester` and an `array` of `$ref` `ConfigEntryDescription`, both required, response `200` with `{result}` an object with `additionalProperties` of `string`, the values found by entry name | `rpc Lookup(LookupRequest) returns (LookupResponse)`, the request is `Requester requester = 1; repeated ConfigEntryDescription entries = 2;`, the response is `map<string, string> result = 1;` |

A store makes its key from the requester (ES-D14 point 2): `<componentId>.<entry>` when `kind` is `component`, and
`shim.<shimId>.<entry>` when `kind` is `shim`. A secret entry is answered as any other.

### Errors

The contract has none. A built-in error of an invalid call or an unknown method (ES-D4) is carried as for any
contract.

### Capabilities

| Capability | Type | OpenAPI | Protobuf |
|---|---|---|---|
| `priority` | `int` | a value in the `capabilities` map of the descriptor and of the instance (ES-D13), with the `integer` property `number` of `CapabilityValue` set | `CapabilityValue.number`, an `optional int64` |

An implementation with no value for `priority` has priority 0 (ES-D14 point 4), which the host applies when it reads the
descriptor.
