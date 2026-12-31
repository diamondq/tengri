# Contract Schema

*Depends on:* Overview.
*Used by:* nothing.

## Decisions

- **ES-D1** *(approved; settles P-C3 question 1)* **YAML syntax.**
  A schema is written in YAML with a shape that tengri defines. It is not a text format of tengri's own.

- **ES-D2** *(approved; settles P-C3 question 2; modified by ES-D20, ES-D22, ES-D23)* **Allowed value types.**
  The value types of the first version are:
  1. the primitives, text and bytes;
  2. lists and maps;
  3. optional values;
  4. enums and records, which a contract declares itself from the other types.

  Unions and generics are not allowed.

- **ES-D3** *(approved; settles P-C3 question 3; modified by ES-D30)* **Names.**
  Methods, parameters and fields are written in lower camelCase, and types in UpperCamelCase. A name is ASCII letters
  and digits and starts with a letter, and is not a reserved word of any major language. A call that breaks these rules
  is the error that tengri raises for an invalid call. Each language's generator converts a name to that language's
  style.

- **ES-D4** *(approved; settles P-C3 question 4; modified by ES-D16, ES-D17, ES-D35)* **Errors.**
  An error has a name, a message and optional fields of the allowed value types. A method lists the errors it may
  raise. Tengri has one built-in error, which every language maps, for an invalid call or an unknown method. A declared
  error says whether it is checked or unchecked, as decided in `P-C4` question 6.

- **ES-D5** *(approved; settles P-C3 question 5; modified by ES-D21, ES-D25, ES-D26)* **Capabilities.**
  A capability is a name with a single value, which is a boolean, an integer, text or a list of text. The contract
  fixes the type of each capability name.

- **ES-D6** *(approved; settles P-C3 question 6; modified by ES-D27, ES-D30)* **Descriptor file.**
  The descriptor of a component is a file of its own, kept next to the component. It names the component id, the contract id and
  the capabilities, so that it can be read for a component that is not started. Each shim says how it finds the file.

- **ES-D7** *(approved; settles P-C3 question 7)* **Parameters.**
  A method has named parameters in a fixed order. A parameter may be optional, and is then null when absent. The schema
  has no default values.

- **ES-D8** *(approved; settles P-C3 question 8)* **File reference.**
  A large input that is passed by a shared path has a type of its own, the file reference, alongside bytes.

- **ES-D9** *(approved; settles P-C3 question 9)* **No streaming yet.**
  A method does not stream in the first version. The model must not prevent adding streaming later.

- **ES-D10** *(approved; settles P-C3 question 10; modified by EO-D16, ES-D31)* **Proof of the first version.**
  The shim contract and the `ComponentFinder` of `P-C2` are written in the schema. Each is shown, on paper, to
  map to OpenAPI and to Protobuf.

- **ES-D11** *(approved; settles P-C2 question 3; modified by ES-D12, ES-D21, ES-D26)* **The capability filter.**
  The filter of `select` are a string in the style of an OSGi service filter, such as
  `(&(gpu=true)(version>=2))`, that is parsed in the same way in every language. It compares the capabilities of a
  descriptor (`ES-D5`) with the operators `=`, `>=` and `<=`, and combines them with `&`, `|` and `!`. The filter reads
  only the descriptor, so it does not need the component to be started.

- **ES-D12** *(approved; modifies EO-D9, ES-D11, JH-D14; modified by EO-D14, EO-D16)* **The first contracts avoid reserved words in their names.**
  The rule of `ES-D3` applies to the two contracts of `ES-D10`, and `select` (Go) and `delegate` (C#) are reserved
  words of a major language. This modifies `EO-D9`, `ES-D11` and `JH-D14`: the method of the `ComponentFinder` that
  they call `select` is called `find` everywhere, in the schema and in every language binding including the Java
  `ComponentFinder<T>`, whose method is `List<T> find(String filter)`. The operation of the shim contract
  (`EO-D10`) that delegates to another shim is called `handOver`. The behaviour of the method stays as `EO-D9` and
  `ES-D11` say.

- **ES-D13** *(approved; modified by EO-D17, ES-D24)* **Capability values travel as a record.**
  The contract of a component declares its capability names and types (`ES-D5`), and the shim contract declares
  none (`P-C5`). A shim reports the values of a component, which are those of its descriptor (`ES-D6`), as
  `{text: CapabilityValue}` in the component description of `EO-D15`. A `CapabilityValue` has four optional fields, `flag`,
  `number`, `text` and `texts`, of which exactly one is set, because the schema has no unions (`ES-D2`). The receiver
  checks each value against the contract of the component. The placement of a component stays hidden from the host
  (`EO-D3`).

- **ES-D14** *(approved)* **The ConfigSource contract.**
  `tengri-schemas` holds a second contract, `ConfigSource` (`ConfigSource.yaml`, `P-C8`), a store that a
  host queries for the values of config entries (`EO-D15`). It is a contract like any other, found and started
  by the host, and not a host API (`EO-D16`):
  1. It has one method, `lookup(requester, entries)`. The `requester` says whether the question is for a shim or for a
     component, and gives the shim id or the component id. The `entries` are the config entries of `describeShim` or of
     `describe`. It returns `values`, a `{text: text}` of the values found, by entry name.
  2. The store makes its key from the requester: `<componentId>.<entry>` for a component and `shim.<shimId>.<entry>` for a
     shim. How it finds the value for a key is its own business.
  3. An entry that the store does not know is absent from `values`, which is not an error. A value is text, as the
     `settings` of a config are (`EO-D15`), and a secret entry is answered as any other.
  4. It has one capability, `priority` (a number, `ES-D5`). An implementation with no value has priority 0.

- **ES-D15** *(approved)* **Rules on a record.**
  A record may have a `rules:` list, which says what makes a value of the record valid (`P-C13` request 1):
  1. A rule is a name and an expression in CEL, the Common Expression Language: `inRange: "value >= 0.0 && value <= 1.0"`.
     The expression is over the names of the fields of the record, written bare, and is true for a valid record.
  2. The reader type-checks each expression against the field types, and refuses one that names an unknown field or is
     not boolean. A field that is optional is tested with `has(field)`, and a value of type `any` is the pair
     `{type, value}` (`ES-D23`).
  3. A record that breaks a rule is the invalid-call error of `ES-D4`, whose message names the rule. The rule holds
     wherever the record is made, including when a binding reads it.
  4. Only a record has rules. A rule on one field is a rule that names only that field, and the schema has no other
     field constraints. The schema has no hook for a hand-written validator, which `EO-D1` would forbid.
  5. A binding may carry a rule: Protobuf as protovalidate, which takes CEL, and OpenAPI as the extension `x-cel`. The
     receiver enforces it whether the binding carries it or not.

- **ES-D16** *(approved; modifies ES-D4; modified by ES-D35)* **An error may extend another error.**
  A family of errors has a common base that a caller can catch (`P-C13` request 2):
  1. A declared error may have `extends: Name`, which names another declared error of the same schema. The base is an
     error that can itself be raised. Inheritance is single, has no cycles and has no limit of depth.
  2. A derived error has the `checked` of its base. It may leave it out, and if it states it, it must match the base.
  3. A derived error has the fields of its base before its own, and does not repeat them. Its declared message replaces
     the declared message of the base.
  4. A method that lists an error may raise that error or any error that extends it. A binding maps a concrete error,
     and an error that a method "declares" includes every member of the family of an error that it lists.
  5. The wire carries the name of the concrete error and all its fields, so a binding needs no inheritance.

- **ES-D17** *(approved; modifies ES-D4)* **An error carries a message of its own.**
  The declared message of an error (`ES-D4`) is the default, and whoever raises the error may give another message for
  that occurrence (`P-C13` request 9):
  1. The message is text for people. A caller matches an error by its name and its fields, and never by its message.
  2. A binding that carries an error carries its message: the HTTP binding the body (`EH-D7`), the process binding
     stderr (`EX-D10`).
  3. A field of an error may not be named `message`.

- **ES-D18** *(superseded; by ES-D28)* **An instance may answer for its own capabilities.** Archived: see archive.md.

- **ES-D19** *(approved)* **Methods may share a name in a language.**
  A method name in a schema is unique, and is the identity of the method wherever it crosses a boundary: in a binding,
  an OpenAPI operation, a Protobuf `rpc` and the unknown-method error (`P-C13` request 5):
  1. A method may have `as: name`, the name that a generator for a language with overloads gives the call. A method with
     no `as:` presents its own name.
  2. `as:` follows the naming rule of `ES-D3`. A method name that is also the `as:` of another method is refused.
  3. Methods that share an `as:` must differ in the types of their parameters, and not only in their names.
  4. A language without overloads uses the schema name and treats `as:` as a hint. The bindings stay keyed by the
     schema name.

- **ES-D20** *(approved; modifies ES-D2; modified by ES-D27, ES-D32; revised 2026-12-30)* **A method may return an instance.**
  A method result may be a component of a contract, written `instance(Name)` (`P-C13` request 6):
  1. It is allowed only as the result of a method, plain or optional (`instance(Name)?`). A parameter, a field, a list or a
     map cannot hold a component.
  2. `Name` must be the contract that the schema itself declares. A reference to another contract is not part of the
     first version.
  3. In OpenAPI and Protobuf the result is an opaque `handle` of type text. `EO-D36` says what the host accepts as a
     returned component, and `EH-D8` and `EX-D11` how a remote shim carries it.

- **ES-D21** *(approved; modifies ES-D5, ES-D11; modified by ES-D33)* **An enum may be a capability type.**
  A capability may have the type of an enum that the schema declares, or a list of one (`P-C13` request 7):
  1. The value is the name of the enum value. It is text in the descriptor, in `CapabilityValue.text` and, for a list,
     in `CapabilityValue.texts` (`ES-D13`). The receiver checks it against the enum, and an unknown name is the
     invalid-call error, with no fallback value.
  2. The filter (`ES-D11`) compares an enum by name. `=` works, and `>=` and `<=` are false on an enum value, as on a
     boolean. A list matches when any element has the name. A name that is not in the enum never matches. The values
     of an instance are plain `CapabilityValue`s, so the filter knows that a capability is an enum only when it is
     given the capability types of the contract, which the finder of a contract has. A filter evaluated with no
     interface compares an enum name as any other text.
  3. There is no set type: a list of an enum is a list, and a language turns it into a set.

- **ES-D22** *(approved; modifies ES-D2)* **A map may be keyed by an enum.**
  A map may be written `{Name: T}`, where `Name` is an enum that the schema declares, as well as `{text: T}`
  (`P-C13` request 7):
  1. A key is the name of an enum value. Not every value of the enum has to be present.
  2. In JSON the keys are the names, and a key that is not a value of the enum is the invalid-call error on read.
  3. In OpenAPI 3.1 the keys are `propertyNames` with the `enum` list, and a 3.0 document says it in the description. In
     Protobuf the map is `map<string, T>` with the name as the key. The receiver checks the key in both.

- **ES-D23** *(approved; modifies ES-D2)* **The any type.**
  The type `any` is a value of one of the allowed types of `ES-D2`, tagged so that every language and every binding
  can carry which type it is (`P-C13` request 8):
  1. It may appear wherever a type may, as `any`, `any?`, `[any]` or `{text: any}`, but not as a capability type and
     not as a map key.
  2. It holds a bool, an int, a float, text, bytes, a file reference, a list, a map, or a record or enum that the
     interface itself declares. It does not hold another `any` directly or an optional: absence is `any?`.
  3. The wire form is the envelope `{type, value}`, in every binding. The `type` is the text of the type in the schema
     notation, such as `int`, `[text]` or `Gender`, and `value` is encoded as that type is. A list or a map of `any` has
     an envelope for each element. A writer that has only a Java list or map tags it `[any]` or `{text: any}`, and a
     reader also accepts a typed tag.
  4. The receiver checks the tag: the type must be allowed, the value must fit it, and a record or enum must be one that
     the contract declares, or it is the invalid-call error.
  5. It is not a union, which `ES-D2` still forbids: it is one built-in, its members are all the allowed types, and it
     gives no named alternatives to branch on. In a rule (`ES-D15`) it is the pair `{type, value}`.

- **ES-D24** *(approved; modifies ES-D13)* **A CapabilityValue says in the schema that one field is set.**
  `CapabilityValue` stays a record of four optional fields, `flag`, `number`, `text` and `texts`, and is not rewritten
  as an `any` (`P-C13` request 8). The rule that exactly one is set is a rule of `CapabilityValue` in the contract of the
  shim (`ES-D15`), and not a sentence of `ES-D13`:
  `[has(flag), has(number), has(text), has(texts)].filter(x, x).size() == 1`. An enum value travels as `text`
  (`ES-D21`).

- **ES-D25** *(approved; modifies ES-D5; modified by ES-D28, ES-D39; revised 2026-12-29)* **A contract may have rules on its capabilities.**
  This modifies `ES-D5`: the capabilities of a contract may have rules, as a record does (`ES-D15`; `P-C17`):
  1. The schema has the key `capabilityRules:` beside `capabilities:`, a list of rules in the form of `ES-D15` point 1.
     A rule is a name and a CEL expression over the names of the capabilities, written bare, true for valid values.
     The key is not nested in `capabilities:`, so that no capability name clashes with it.
  2. The reader type-checks each expression against the capability types as `ES-D15` point 2 says: an unknown name or
     a result that is not boolean is refused, and an optional capability (`ES-D26`) is tested with `has(name)`. The
     key needs `capabilities:`, as `instanceCapabilities` does (`ES-D28` point 1).
  3. The rules hold for the typed record of the capabilities, wherever it is made: the values of a descriptor (`ES-D6`)
     and the answer of `capabilities(described)` (`ES-D28`). A value set that breaks a rule is the invalid-call error
     of `ES-D4`, whose message names the rule. A broken rule in the answer of an instance fails the call as `EO-D30`
     says, and a descriptor that breaks one is not offered by its shim.
  4. A rule is not on the wire of the shim contract: `CapabilityValue` (`ES-D13`) stays as it is, and the
     receiver checks the rules with the contract.

- **ES-D26** *(approved; modifies ES-D5, ES-D11)* **A capability may be optional.**
  This modifies `ES-D5` and `ES-D11`: a capability type may be written optional, as `pronunciationType: text?` (`ES-D2` point 3; `P-C17`):
  1. The optional type is the capability type with `?`, for a boolean, an integer, text or an enum (`ES-D21`). A list
     (of text or of an enum) is not optional: an absent list is an empty one.
  2. An absent value is a name left out of the descriptor and out of the answer of an instance, and a field of the
     typed record that is absent. An empty text is a value, not an absence. A value that is not optional must be given.
  3. The filter (`ES-D11`) is false for a comparison (`=`, `>=`, `<=`) on an absent capability, as it is for a name
     the contract does not declare, so `!(pronunciationType=ipa)` is true for it.
  4. The filter has the presence test `(name=*)`, true when the capability has a value. A name that the contract
     does not declare is false. Any other use of `*` in a value is not a wildcard, and `\*` is a literal `*`.

- **ES-D27** *(approved; modifies ES-D6, ES-D20)* **The schema language says contract, component and instance.**
  The words that the schema language itself uses follow `EO-D32` (`P-C27`). This modifies `ES-D6` and `ES-D20`:
  1. A schema file starts with `contract: <Name>`, where it started with `interface: <Name>`.
  2. A descriptor file (`ES-D6`) has `component: <id>` and `contract: <id>`, where it had `component:` and `interface:`.
  3. The result type of a method that returns an instance of its own contract is written `instance(Name)`, where it
     was `instance(Name)` (`ES-D20`); the schema type names, field names, parameter names and enum values that said
     `component` say `component` (`componentId`, `contractId`, `RequesterKind` `shim` and `component`).
  4. The old keys and the old type are not read: there is no alias, because nothing is released (`EO-D22`). The
     structure of a schema, `instanceCapabilities` and every other key stay as they are.

- **ES-D28** *(approved; supersedes ES-D18; modifies ES-D25)* **A contract declares no report of capabilities.**
  This replaces `ES-D18` (`P-C28`). The schema says nothing about an instance that reports its own values:
  1. The key `instanceCapabilities` and the method `capabilities(described)` are gone, and the name `capabilities` is
     not reserved for a method. A schema with `instanceCapabilities` is refused as an unknown key, with no alias
     (`EO-D22`).
  2. A contract declares the names, types and rules of its capabilities (`ES-D5`, `ES-D25`). A language makes one typed
     record from that declaration, for the described values (those of the descriptor, `ES-D6`, as the shim adjusted
     them) and for the reported ones (the answer of an instance). The record is an ordinary record on the wire, and the
     rules hold for it (`ES-D25` point 3).
  3. Whether an instance reports its values is decided by its language or its binding (`EO-D33`), and not by the schema.

- **ES-D29** *(approved)* **A schema imports the types and errors of other contracts.**
  This is the import of `P-C21`:
  1. A top-level `imports:` is a map from the id of a contract (`ES-D30`) to an optional list of the type and error
     names that it takes, or to `{as: Alias, names: [...]}`. A contract appears once, and a repeated key is an error.
  2. A listed name may be written bare. Any name of an imported contract may be written `Contract.Name`, where
     `Contract` is its short name or its alias. The key alone, with no list, is enough for that. A qualified name of a
     contract that is not imported is an error that names the missing import.
  3. Types and errors share one namespace in a contract, so an import needs no section label. Two bare names that
     clash, or two imports with one short name and no alias, are an error at the import line. An alias is the qualifier
     in the schema that writes it, and renames nothing in the other contract.
  4. Imports are not transitive: a schema imports each name that it writes. A declaration imported more than once, by
     any path, is one declaration.
  5. A period is not allowed in a declared name (`ES-D3`), so `Contract.Name` is free syntax.

- **ES-D30** *(approved; modifies ES-D3, ES-D6)* **A contract has a namespace, and every declaration has a full id.**
  This puts a namespace above the contract name, so that contracts of different projects do not collide (`P-C21`):
  1. A schema starts with `namespace:` and `contract:`. The namespace is required, with no default. It is dotted, in
     lower-case ASCII letters and digits, with a period between segments. It is the one name that may have periods.
  2. The id of a declaration (a type, an error or the contract) is the namespace, a period, the contract name in lower
     case, a period and the name: `com.diamondq.tengri.common.ConfigEntryKind`, and for the contract
     `com.diamondq.tengri.shim.Shim`. By default it is the Java fully qualified name. It does not change when the
     generator is given another Java package.
  3. The id of the contract is the id in a descriptor (`ES-D6`), in `ComponentRef.contractId` and in the key of an
     import.
  4. The path of a schema file, in a folder or in a zip, is the contract id with its periods as folders and `.yaml`
     (`com/diamondq/tengri/shim/Shim.yaml`), and the reader checks that the path and the two lines agree.
  5. Two contracts of one namespace whose names differ only in case are refused, because they have one id form.

- **ES-D31** *(approved; modifies ES-D10)* **A schema is read with the files that it imports.**
  This replaces the rule that each schema is read alone (`P-C21`):
  1. The reader finds each imported contract by its id (`ES-D30` point 4). A contract that is missing, or a name that
     it does not declare, is an error that names both.
  2. A cycle of imports through types and errors, which are used by value, is an error. A cycle that goes only through
     `instance(...)` results (`ES-D32`) is allowed. All declarations are loaded before they are linked.
  3. A contract may have only `types:` and `errors:`, with no `methods:` or `capabilities:`. It cannot be the
     `contractId` of a component, and the generator writes no interface for it.

- **ES-D32** *(approved; modifies ES-D20)* **A method may return an instance of an imported contract.**
  This modifies point 2 of `ES-D20`. In `instance(Name)`, `Name` may be the contract that the schema declares or a
  contract that it imports, by its short name or its alias (`ES-D29`). It stays a method result only (`ES-D20`
  point 1). The wire form is the opaque handle of `ES-D20` point 3, and there is no other spelling: a contract name
  alone is not a type.

- **ES-D33** *(approved; modifies ES-D21)* **A capability may have an imported enum.**
  This modifies point 1 of `ES-D21`: the enum of a capability, or the item of a list of one, may be declared by the
  schema or imported by it (`ES-D29`). The value, the check and the filter are as `ES-D21` says.

- **ES-D34** *(approved)* **An unknown enum name is the invalid-call error.**
  A reader that meets a name that an enum does not have, for any enum and in any binding, raises the invalid-call error
  of `ES-D3` with a message that names the enum and the name. It never fails with the message of the language. This
  makes the rule of `ES-D21` point 1 and `ES-D22` point 2 the rule of every enum (`P-C21`).

- **ES-D35** *(approved; modifies ES-D4, ES-D16)* **An error has its full id on the wire.**
  1. An error is named by its full id (`ES-D30` point 2) on the wire, and a reader matches the full id. This modifies
     `ES-D4` and point 5 of `ES-D16`, which say that the wire carries the name of the error.
  2. In OpenAPI and Protobuf a type that a contract imports is written into the document of each contract that uses
     it, with no reference across documents. The Java type is still one, and the wire format does not change. The
     Protobuf package is the namespace and the lower-case contract name.

- **ES-D36** *(approved; modifies EO-D15; modified by EO-D42, ES-D37, ES-D38)* **A config entry may be a component reference.**
  This adds a type of config entry to `EO-D15` point 4 (`P-C26`):
  1. `ConfigEntryKind` has the value `instance`, and `ConfigEntryDescription` has `contractId: text?`, which an entry of
     kind `instance` must give: the contract of the instance that it takes.
  2. The value is the `instanceId` of an instance, as text. The host checks that it names a running instance of that
     contract (`JH-D18`), and the shim hands the component its proxy (`EO-D34`). A value that names none is
     `ConfigInvalid`, which names the entry.
  3. A capability value cannot be a component reference (`ES-D5`), so the filter (`ES-D11`) stays on data.
  4. The reference is not counted. When the instance stops, the config that names it stays as it is, and the next call
     through the proxy raises the error of an instance that is gone (`EO-D34` point 4).

- **ES-D37** *(approved; modifies ES-D36, EO-D10)* **The schema carries a dependency filter and two new errors.**
  This is the schema side of `EO-D42` and `JT-D10` (`P-C23`):
  1. `ConfigEntryDescription` has `filter: text?` and `shared: boolean?`, which only an entry of kind `instance` may
     give. `filter` is a capability filter (`ES-D11`), and `shared` is true when it is absent. The id of a component
     is the filter `(componentId=<id>)`.
  2. `Shim.describe` may raise `ComponentFailed`, for a component that is broken (`JT-D10`).
  3. `Shim.discover` raises a new checked error, `DiscoverFailed` with `reason: text`, for a fault that leaves no
     component to attach to. A fault is an exception (`EO-D38`).

- **ES-D38** *(approved; modifies ES-D36)* **A config entry may be a decimal number.**
  This adds a kind to `ConfigEntryKind` (`P-C18`):
  1. `ConfigEntryKind` has the value `decimal`, written once in `Common.yaml` (`ES-D29`). `number` stays a whole number.
  2. The value of a `decimal` entry is text: digits with an optional sign and an optional decimal point, with no
     locale, no thousands separator and no exponent. `NaN` and `Infinity` are not decimals. How the host checks it is
     `EO-D43`.

- **ES-D39** *(approved; modifies ES-D25)* **A descriptor that breaks a capability rule is a fault, not left out.**
  This replaces the end of `ES-D25` point 3, "a descriptor that is not offered by its shim", under `EO-D38` (`P-C36`):
  1. A descriptor whose capabilities break a rule of the contract is a fault of the component. A shim that reads
     component files or manifests keeps the component listed as a failing candidate, and `describe` and `start` of it
     raise `ComponentFailed`, whose reason names the rule (`EO-D47` point 1, `JT-D10` point 1).
  2. A shim that is given the component in code (the embedded shim) raises the invalid call error at the registration
     (`JE-D8` point 3).

## Questions

- **ES-Q1** *(deferred)* **Versioning of contract libraries.**
  Deferred until `EO-D11` (no versioning in the first version) is reopened. It was discussed in `P-C21`, which keeps
  versions out of scope. The opinion that was reached there, for when the question is taken up:
  1. The unit is the library (the zip of contracts, `P-C21`), not each contract. The contracts of one library change
     together, and a shared type such as `Common` affects every importer anyway, so one library version (semver) is
     simpler than a version for each contract.
  2. The library says its name, its version and the oldest version that it stays compatible with, in a manifest in the
     zip. The Java package needs no manifest, because it comes from the namespace (`P-C21`, agreed point 11).
  3. An import can pin a major version. The map form of `imports:` leaves room: `Common: [x, y]` stays valid, and a
     later form such as `Common: {version: 1, names: [x, y]}` is allowed, so that adding it breaks no file.
  4. The rules of compatibility are written once. Compatible: a new method, a new optional field, a new enum value, a
     new error. Breaking: removing or renaming anything, changing a type, making a field required. The generator can
     then compare two versions of a library and report the kind of change from the manifest and the two sets of YAML.
  5. At run time the contract id can carry the version (`ComponentRef.contractId` with a version), so that a host
     knows which version of a contract a component implements. This is the question that `P-C2` question 10 asked and
     `EO-D11` deferred.
  6. Questions to answer then: where the manifest lives and what it holds, how a contract that is in no library is
     versioned, what a host does with a component of an older or newer version, and whether an old receiver may
     ignore an enum value that it does not know (the rule of `P-C21` that an unknown value is a clear error is the
     first step).
