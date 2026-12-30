# P-C21 Share types between contract schemas with an import

Summary: P-C21 Status: done Scope: project Desc: Let a contract schema import a type that another schema declares, so that a shared type such as ConfigEntryKind and ConfigEntryDescription is written once in the schema and is one type in every generated language.

- *Created:* 2026-12-28
- *Spawned:* `ES-D29`, `ES-D30`, `ES-D31`, `ES-D32`, `ES-D33`, `ES-D34`, `ES-D35`, `JH-D45`, `JH-D46`, `JH-D47`, `EH-D11`, `EX-D18`, `JH-I62`, `JH-I63`, `JH-I64`, `JH-I65`, `JH-I66`, `JH-I67`, `JH-I68`, `JH-I69`, `JP-I18`, `JX-I19`
- *Outcome:* A contract schema has a required namespace and imports types, errors and contracts (for `instance(...)`) from other contracts, found by id on a search path of folders and zips (`JH-I62` to `JH-I64`). The Java generator writes each contract in the package of its namespace and refers to imported classes without writing them, and an unknown enum name is the invalid-call error (`JH-I65`). `tengri-schemas` holds `Shim`, `ConfigSource`, `Service` and the new `Common` under the folders of their ids, and `ConfigEntryKind` and `ConfigEntryDescription` are one type each (`JH-I67`, `JH-I69`). Every contract id is the full id (`JH-I68`), the HTTP and process shims read an error name bare or qualified (`JP-I18`, `JX-I19`), and the mapping page covers the wire (`JH-I66`). `JH-D47` was added during `JH-I65`: a generated error class is never final.

Source: the discussion of `P-C18` question 1 (a decimal kind for config entries), in which the user asked why `shim.ConfigEntryKind` and `configuration.ConfigEntryKind` are two definitions and whether there can be one.

## Why

1. **A type is written twice.** `Shim.yaml` and `ConfigSource.yaml` each declare `ConfigEntryKind` and `ConfigEntryDescription` with the same shape, because a schema file is read alone and has no way to name a type of another schema (`ConfigSource.yaml`, the comment before `ConfigEntryKind`). The Java generator writes one class for each, in the package of its contract: `com.diamondq.tengri.shim.ConfigEntryKind` and `com.diamondq.tengri.configuration.ConfigEntryKind`.
2. **The two copies can drift.** Adding a kind (the decimal kind of `P-C18`) means editing both YAML files by hand. Nothing fails if one is missed, until a value of the new kind reaches the conversion in `Tengri.fillSettings`, which maps one enum to the other with `valueOf(name)` and throws for a name the other lacks.
3. **The host converts between identical types.** The host has code only to copy `shim.ConfigEntryDescription` into `configuration.ConfigEntryDescription`. With one type it has none.
4. **It will happen again.** Any type that two contracts share (an error, a record of a capability, a common result) has the same problem, so the fix is general and not only for the config entry.

## What to look at

1. **The syntax.** How a schema says that it uses a type of another one: an `imports:` list that names a schema file or a contract, a qualified type name (`Shim.ConfigEntryKind`), or a separate schema file of shared types that is not a contract.
2. **Where a shared type lives.** Whether the types of `ConfigEntryKind` and `ConfigEntryDescription` stay in `Shim.yaml` and `ConfigSource.yaml` imports them, or both import a third file. The first makes `ConfigSource` depend on `Shim`. The second makes a file that is not a contract.
3. **The rule of reading a schema alone.** The schema design says each schema is read alone, and that rule is why the types are copied. The decision must say what replaces it: a schema is read with the files it imports, and the generator, the bindings and the `tengri-schemas` module must find them.
4. **The generated code.** One Java type, in one package, used by both contracts. Look at the package of an imported type, and at how a language with no shared package notion (Go, C#, Python) names it. The OpenAPI and Protobuf mappings must write it once and refer to it from each document, or write it into each document (which still gives one Java type).
5. **Versions.** A shared type changes in step with every contract that imports it. `EO-D11` says that the first version of tengri does not version the API of a contract, so this change adds no version (agreed point 9). Look at the compatibility of a new enum value for an old receiver, which agreed point 10 settles. The versioning of libraries is the deferred question `ES-Q1`.
6. **The existing copies.** Move `ConfigEntryKind` and `ConfigEntryDescription` of `Shim.yaml` and `ConfigSource.yaml` to the shared form, remove the conversion in `Tengri.fillSettings`, and keep the wire format as it is.

## Agreed in discussion (2026-12-29)

These are the user's answers, not yet decisions in `design/`. They become decisions when the change is accepted.

1. **Syntax.** A top-level `imports:` map from the id of a contract (its namespace and its name, point 11; the examples write the short name for brevity) to the optional list of names taken from it. A map, not a list, so each contract appears once; the generator reports a repeated key as an error and does not let the second replace the first. A name in the list may be written bare in type expressions (`kind: ConfigEntryKind`, `"[ConfigEntryDescription]"`). A name may also be written qualified, `Contract.Name` (`Common.ConfigEntryKind`), and the key alone, with no list, is enough for that.

   ```yaml
   imports:
     Common: [ConfigEntryKind]   # bare ConfigEntryKind, and Common.<any name of Common>
     Shim:                       # key only: Shim.ComponentRef, instance(Shim), no bare names

   methods:
     find:
       params:
         - {name: kind, type: ConfigEntryKind}
         - {name: other, type: Common.ConfigEntryDescription}
       returns: "instance(Shim)"
   ```
2. **What a name can be, and qualified names.** A name in the list is a type or an error of the imported contract. Types and errors share one namespace in a contract and are unique in it, so the generator needs no section label. A period is not allowed in a declared name (`ES-D3`, which allows ASCII letters and digits), so `Contract.Name` is free syntax; the parser takes at most one period in a type name. Naming a contract as a key of `imports:` is what makes it usable: the qualified form and `instance(Contract)` need the key, and a qualified name of a contract that is not a key is an error that names the missing import. The contract itself is never a name in the list. A clash of two bare names is solved by writing the qualified form, and a clash of two short contract names (from two namespaces) by an alias (point 11 item 4).
3. **Where the shared types live.** In a file of their own, `Common.yaml`, with `contract: Common` and no `methods:` or `capabilities:`, so that `ConfigSource` does not depend on `Shim`. It is an ordinary contract file that has only types and errors, with no second kind of file and no marker.
4. **Finding the file.** By contract id, which is the key of the import. The path of the file is the id with its periods as folders (`com/diamondq/tengri/shim/Shim.yaml` holds `namespace: com.diamondq.tengri` and `contract: Shim`, whose id is `com.diamondq.tengri.shim.Shim`), so the lookup is a direct read. A missing contract, or a name that the contract does not declare, is an error that names both.
5. **Repeats and cycles.** Importing one declaration more than once, directly or through other contracts, is not an error: a declaration is identified by its contract and its name, not by the path it came through. Imports are not transitive: a file imports each name that it writes. A cycle of imports through types and errors, which are used by value, is an error. A cycle that goes only through `instance(...)` results is allowed, because such a result is a handle that is found by name and holds nothing of the other contract (a host contract that returns a callback contract that returns the host). The generator loads all the declarations first and links them after. A clash of two bare names is an error at the import line, and the qualified form avoids it.
6. **The rule of reading a schema alone (`ES-D10`)** becomes: a schema is read together with the files that it imports.
7. **Search path and zips.** The generator takes several schema folders and `.zip` files, in order, to resolve imports from. A project that depends on another project's contracts points the generator at that project's zip (the `schemas` zip of `tengri-schemas` keeps the folders of the namespace, `com/diamondq/tengri/Shim.yaml`, so the YAML of `src/main/resources/schemas` moves into that path). The generator keeps two roles apart: the contracts to generate, and the search path that only resolves imports. An imported contract is never generated again, so that a library's classes come from the library's JAR and there is one Java type. The same contract on two entries of the path is fine if identical and an error if different. A zip is read in memory, and an entry path that is absolute or has `..` is rejected.
8. **A reference to another contract.** `ES-D20` already has the reference: `instance(Name)` is a method result, plain or optional, whose wire form is an opaque `handle` of text (`EO-D25`, `EH-D8`, `EX-D11`), and its point 2 allows only the contract that the schema declares. This change modifies that point: `Name` may also be a contract that the schema imports, written `instance(Contract)`. There is no second spelling, no new wire form, and a bare contract name is not a type. The value is a proxy that implements the contract through its Java interface (see `P-C26`, "Note: every component reference is a proxy"), and in the embedded shim it is the same proxy with no network behind it. It stays a result only (`ES-D20` point 1): a contract as a parameter or field would need the callee to call back into the caller, which no remote shim does, and is left to a later change.

9. **No versions in this change.** `EO-D11` says that tengri does not version the API of a contract in the first version, so an import carries no version and a contract has none. A library is versioned by its build (a Maven artifact), and a build points the generator at one version of each library, so a build never mixes two versions of `Common`. The generator checks only that each imported name exists. A change to a shared type is a change to every contract that imports it, and the build catches it, because all importers are generated against the same library. The long-term design (version the library and not each contract, a manifest, a pin of a major version in an import, the rules of compatibility) is the deferred question `ES-Q1`.
10. **An unknown enum value is a clear error.** A generated reader that meets an enum name that it does not know raises an error that names the enum and the value, and never fails through `valueOf` with a message of the language. This holds for every enum, shared or not, and replaces the conversion of `Tengri.fillSettings`, which fails for a name that the other enum lacks. Adding a value to an enum is safe when sender and receiver are generated from the same library, and an old receiver of a newer sender gets this error.
11. **A namespace above the contract name.** Many projects will write contracts, and a bare contract name (`Common`, `Service`) would collide, in the generator and at run time. So a contract has a namespace:
    1. A schema starts with `namespace: com.diamondq.tengri` and `contract: Shim`. The namespace is required, with no default, so that no contract is without one. It is dotted, written in lower-case ASCII letters and digits, with a period between segments. A period is still not allowed in a declared name (`ES-D3`), so `Contract.Name` stays unambiguous.
    2. The id of a contract is the namespace, a period, the contract name in lower case, a period and the contract name: `com.diamondq.tengri.shim.Shim`. It is the same rule as the id of any declaration (point 13) and is the Java fully qualified name of the interface that the generator writes by default. It is the id in a descriptor, in `ComponentRef.contractId` and in the key of an import, so the collision is solved at run time and not only in the generator. The id does not depend on the option of the generator that sets a Java package: the generator writes it into the `@Contract("...")` annotation of the interface (`JH-D20`), so a different package does not change it.
    3. The path of the file is the id with its periods as folders (`com/diamondq/tengri/shim/Shim.yaml`, point 4), in a folder or in a zip, and the generator checks that the path and the two lines agree.
    4. In a type expression the qualifier is the short contract name (`Common.ConfigEntryKind`). Two imports with the same short name, from two namespaces, are written with an alias, and the value of the import is then a map instead of a list: `com.acme.common.Common: {as: AcmeCommon, names: [Kind]}`. The list stays valid. The map form is the same room that `ES-Q1` keeps for a version pin. For example, a schema of project `com.acme` that uses the `Common` of tengri and its own `Common`:

       ```yaml
       namespace: com.acme.billing
       contract: Invoicing

       imports:
         # No clash: written as Common.ConfigEntryKind, or bare as ConfigEntryKind
         com.diamondq.tengri.common.Common: [ConfigEntryKind]
         # Same short name Common from another namespace, so it needs an alias
         com.acme.common.Common: {as: AcmeCommon, names: [Money]}

       methods:
         price:
           params:
             - {name: kind, type: Common.ConfigEntryKind}   # tengri's Common
             - {name: amount, type: AcmeCommon.Money}       # com.acme's Common, by its alias
             - {name: tax, type: Money}                      # bare, because Money is listed
           returns: AcmeCommon.Money
       ```

       Without the alias the generator reports an error at the import line: two imports are both `Common`. The alias is the qualifier in type expressions of this file only. It does not rename anything in the other contract, and the generated Java type is still `com.acme.common.Money`.
    5. The Java package of a contract is the namespace, a period, and the contract name in lower case (`com.diamondq.tengri.shim`, which is what the generator writes today). The generator computes it for an imported contract, so no manifest says it, and the option of the generator that sets a package overrides the mapping. This settles the question of the package of a shared type.
    6. The contracts of tengri get the namespace `com.diamondq.tengri` (`Shim`, `ConfigSource`, `Service`, and the new `Common`). Their ids change in the descriptors, in the Tengri JAR manifest key (`Tengri-Component-<id>-ContractId`), in the host, the shims and the tests. That is mechanical and costs nothing before a release (`EO-D22`). It is part of this change, and the implementation items of it come when the change is accepted.
    7. This modifies `ES-D3` (a namespace is a name that may have periods), `ES-D6` (the contract id of a descriptor is the full id) and `ES-D10` (the schemas that tengri defines are in the namespace).
12. **An imported type is written into each document.** In OpenAPI and Protobuf, a type that a contract imports is written into the document of each contract that uses it, and is not referred to across documents. The Java type is still one, the wire format does not change, and each document is usable alone. In Protobuf the namespace and the lower-case contract name (the Java package of point 11 item 5) is the package. The other languages (Go, C#, Python) take their package, module or namespace from the same name.
13. **An error has its full id on the wire.** The full id of a declaration (a type, an error or the contract itself) is the namespace, a period, the contract name in lower case, a period and the name: `ComponentNotFound` of `namespace: com.diamondq.tengri` and `contract: Common` is `com.diamondq.tengri.common.ComponentNotFound`, the same as its Java fully qualified name. An error is named by its full id on the wire, and a reader matches the full id, so two contracts that both declare a `NotFound` do not collide. The contract itself has the same form, `com.diamondq.tengri.common.Common` (point 11 item 2), so there is one rule for every id. Two contracts of one namespace whose names differ only in case (`FooBar` and `Foobar`) have the same lower-case name, the same package and the same declaration ids, so the generator refuses them. This modifies `ES-D4` and the HTTP and process bindings that carry the name of an error (`EH-` and `EX-` decisions, to be listed when the decisions are written).
14. **An enum of a capability may be imported.** A capability may have the type of an enum that the schema declares or imports, or a list of one. The value, the check and the filter are as in `ES-D21`, which compares by name. This modifies `ES-D21` point 1 (it says "that the schema declares").
15. **A contract with no methods is not implementable.** A contract that has no `methods:` (such as `Common`) cannot be the `contractId` of a component, and the generator writes no interface for it, only its types and errors.

## Still open

Nothing. The Java package, the last item, is settled by point 11. The decisions that the points modify are `ES-D3`, `ES-D4`, `ES-D6`, `ES-D10`, `ES-D20`, `ES-D21`, `JH-D15` and `JH-D20` (the contract id in `@Contract`) (the layout of `tengri-schemas`), and the decisions of the HTTP and process bindings that carry an error name.

## Not in this change

- A new kind or an encoding for config values. That is `P-C18` question 1, which this change comes before if the decimal kind is to be written once.
- A union, or any change to the types of `ES-D2`, other than the modification of `ES-D20` point 2 of agreed point 8 (an imported contract as the name of `instance(...)`). A contract as a parameter or field is also not in this change.
- A change to the behaviour of any shim or of the host, other than the removal of the conversion and the new contract ids of agreed point 11.

## Questions to settle when accepted

1. *(done; by ES-D29)* Is the syntax an `imports:` list, a qualified name, or a file of shared types? Agreed: an `imports:` map with bare names (agreed points 1 and 2).
2. *(done; by ES-D31)* Do the shared types stay in one contract's file, or move to a file of their own? Agreed: a file of their own, `Common.yaml` (agreed point 3).
3. *(done; by JH-D45)* What is the package of a shared type in the generated Java, and does the generator option for the package change? Agreed: the namespace, a period and the lower-case contract name, with the generator option as an override (agreed point 11, item 5).
4. *(done; by JH-D46)* Does `P-C18` question 1 wait for this change, or does `P-C18` add the decimal kind to both copies and this change removes the copy later? Agreed: this change is done first. The order is a matter for `P-C18`, which says so and not this change.
