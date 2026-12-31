# Host: implementation

*Subsystem `JH` (Host). Design: `design.md`. Implementation item IDs are `JH-I<n>`.*

*Status:* todo

## Items

### JH-I1 The Java build

Summary: JH-I1 Status: done Blocked By: Desc: A DiamondQ multi-module Maven build for Java 21 with a module for each part and the packages under `com.diamondq.tengri`.

- *Covers:* `JH-D1`, `JH-D3`, `JH-D8`, `JH-D37`
- *Deliverables:*
  - Code: the Maven reactor (a master parent, a parent and a bom) with a module for the core API, the Tengri JAR shim, the embedded shim, the schema generator and the test support, made with the `dq-maven-scaffold` skill; Java 21 as the release level; the packages under `com.diamondq.tengri`
  - Unit tests: a check that the core API module has no dependency on a shim module (`jh_d37_*`)
  - Manual: none: the build is described in `CLAUDE.md`
- *Done when:*
  - the reactor builds and its tests pass on Java 21, and the build fails if the core API depends on a shim module
- *Builds On:* `P-C4`
- *Evidence:* the root `pom.xml` and the modules `tengri-masterparent`, `tengri-parent`, `tengri-bom`, `tengri-java-core`, `tengri-java-shim-jar`, `tengri-java-shim-embedded`, `tengri-java-schema-generator` and `tengri-java-test-support`; `./mvnw.cmd -q install` ran with no error on the Java 21 toolchain, the compiled classes are Java 21 (class file version 65), and `CoreApiDependencyTest` in `java/tengri-java-api/src/test/java/com/diamondq/tengri/ApiDependencyTest.java` (`jh_d37_*`, 3 tests) passed; the build is described in `CLAUDE.md`
- *Known gaps:*
  - the modules hold only `package-info.java` files until the items that fill them [accepted: this item is the build, and `JH-I2` and `JT-I1` write the code]

### JH-I2 The Java host API

Summary: JH-I2 Status: done Blocked By: Desc: The builder that makes a Tengri object, the `ComponentFinder` that it gives for a contract, and tengri's own unchecked errors, with no choice of module system.

- *Covers:* `JH-D4`, `JH-D5`, `JH-D6`, `JH-D7`, `JH-D14`, `EO-D3`, `EO-D9`
- *Deliverables:*
  - Code: in the core API module, the builder, the Tengri object that holds no global state, the generic `ComponentFinder<T>` and its `List<T> find(String filter)`, and the `RuntimeException` family for an invalid call and an unknown method; no use of `ServiceLoader` or a scan of the class path in the host part
  - Unit tests: a finder is got from a Tengri object made by a builder, two Tengri objects do not share state, an invalid call and an unknown method raise an unchecked error at once, and the host part names no module system (`jh_d4_*`, `jh_d5_*`, `jh_d6_*`, `jh_d7_*`, `jh_d14_*`, `eo_d3_*`, `eo_d9_*`; the host API has no way to name a placement, and a second `find` call sees a changed list)
  - Manual: none: the guide for a Java component author is made with the shims
- *Done when:*
  - a host builds a Tengri object and asks it for the finder of a contract, with a fake shim that supplies the component
- *Implementation Item Dependencies:* `JH-I1`
- *Builds On:* `P-C4`
- *Evidence:* in `tengri-java-core`, `Tengri` (the builder, `Tengri.builder().source(...).build()`, and `finder(Class)`), `ComponentFinder<T>` with `List<T> find(String filter)`, `TengriComponentSource` (what a shim supplies), and the unchecked `TengriException`, `TengriInvalidCallException` and `TengriUnknownMethodException`; `TengriHostApiTest` (`jh_d4_*`, `jh_d6_*`, `jh_d7_*`, `jh_d14_*`, `eo_d3_*`, `eo_d9_*`, 8 tests, with a fake shim) passed with `./mvnw.cmd -q install`

### JH-I3 The schema reader

Summary: JH-I3 Status: done Blocked By: Desc: The schema generator reads a contract schema written in YAML into a model of its own, and reports a malformed one with its position.

- *Covers:* `ES-D1`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the reader for the YAML shape that tengri defines (contracts, methods, types, errors, capabilities) and the in-memory model it fills, in packages under `com.diamondq.tengri`
  - Unit tests: a valid schema is read into the model, and a schema that is not YAML or breaks the shape is refused with the line of the fault (`es_d1_*`)
  - Manual: none: the guide for a schema author is written when the first version of the schema is finished
- *Done when:*
  - a schema file is read into the model, and a bad one is refused with a clear message
- *Implementation Item Dependencies:* `JH-I1`
- *Builds On:* `P-C3`
- *Evidence:* `SchemaReader` and the model records in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/` (`reader`, `model`), on SnakeYAML 2.6; `SchemaReaderTest` (`es_d1_*`, 6 tests) passed with `./mvnw.cmd -q install`

### JH-I4 The value types

Summary: JH-I4 Status: done Blocked By: Desc: The model and the Java generator support the allowed value types, and refuse a union or a generic.

- *Covers:* `ES-D2`, `JH-D12`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the primitives, text, bytes, lists, maps and optional values; the enums and records that a contract declares, generated as Java enums and records; the refusal of a union or a generic
  - Unit tests: each allowed type is read and generated as the Java type, a declared record or enum is generated, and a union or a generic is refused (`es_d2_*`)
  - Manual: none
- *Done when:*
  - a schema that uses every allowed type generates compiling Java source
- *Implementation Item Dependencies:* `JH-I3`
- *Builds On:* `P-C3`
- *Evidence:* `TypeExpr` in `model`, `TypeParser` and `TypeChecker` in `types`, and `JavaGenerator.generate(Schema, String)` returning `GeneratedFile` (path, content) values, all in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `JavaGeneratorTest` (`es_d2_*`, `jh_d12_*`, 15 tests, which compile the generated source with `javax.tools.JavaCompiler`) passed with `./mvnw.cmd -q install`

### JH-I5 The names

Summary: JH-I5 Status: done Blocked By: Desc: The schema generator checks the names of methods, parameters, fields and types, and converts them to Java style.

- *Covers:* `ES-D3`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the check of the case style, the character set and the list of reserved words of the major languages, and the conversion of a name to Java style
  - Unit tests: a name that breaks a rule is refused with the rule it breaks, a reserved word of any listed language is refused, and a good name is generated in Java style (`es_d3_*`)
  - Manual: none
- *Done when:*
  - a schema with a bad name is refused, and a good one generates Java names
- *Implementation Item Dependencies:* `JH-I3`
- *Builds On:* `P-C3`, `JH-D7`
- *Evidence:* `Names` (check and Java conversion) and `ReservedWords` in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/names/`; `NamesTest` (`es_d3_*`, 27 tests) passed with `./mvnw.cmd -q install`
- *Known gaps:*
  - ES-D3 does not list the major languages; `ReservedWords` lists Java, Python, JavaScript (and so TypeScript), C, C++, C#, Go, Rust, Kotlin and Swift as the implementer's choice [accepted: a language added to the list makes the check stricter]
  - the names of errors, capabilities and enum constants are not checked, as ES-D3 names only methods, parameters, fields and types [accepted: `JH-I6` and `JH-I7` decide them]

### JH-I6 The errors

Summary: JH-I6 Status: done Blocked By: Desc: The schema generator declares errors with fields, lists the errors of each method, and generates them as checked or unchecked Java exceptions.

- *Covers:* `ES-D4`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the error declaration (a name, a message and optional fields), the list of errors of a method, the checked or unchecked attribute, and the generated exceptions, with the built-in tengri error for an invalid call or an unknown method mapped to the unchecked family of `JH-D7`
  - Unit tests: a declared error generates an exception with its fields, the attribute chooses a checked or unchecked exception, a method that lists an unknown error is refused, and a method declares the errors it lists (`es_d4_*`)
  - Manual: none
- *Done when:*
  - a schema with checked and unchecked errors generates compiling exceptions and methods that declare them
- *Implementation Item Dependencies:* `JH-I4`, `JH-I5`
- *Builds On:* `P-C3`, `JH-D7`
- *Evidence:* `Errors` (check, exception generation, `throwsClause`) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/errors/`, called by `JavaGenerator.generate`, which adds one `<Name>Exception.java` per declared error (`Exception` when checked, `RuntimeException` when unchecked); `ErrorsTest` (`es_d4_*`, 10 tests, which compile the generated exceptions and a contract with the `throws` clause) passed with `./mvnw.cmd -q install`
- *Known gaps:*
  - ES-D4 and ES-D3 do not say how an error name is written or how its exception is named; an error name is upper camel case like a type, is declared once, is not `TengriError`, and the class is `<Name>Exception`, which may not be the name of a declared type or of the contract [accepted: a later decision may change the style]
  - ES-D4 does not say what a message may contain; the message is a fixed text with no placeholders for the fields, and a field accessor is named like the field, so a field named like a method of Throwable or Object is refused [accepted: a later decision may add placeholders]
  - the built-in error is named `TengriError` in a schema, needs no declaration, and maps to `java.lang.RuntimeException` until `JH-I2` makes tengri's own unchecked class in the core API module (the generator does not depend on the core API, `JH-D37`) [accepted: `JH-I2` may change the mapped class]
  - `Errors.throwsClause` gives the `throws` clause (the declared errors that a method lists, without the built-in one); `JH-I9` calls it when it generates the Java interface of the methods [accepted: closed by `JH-I9`]

### JH-I7 The capabilities

Summary: JH-I7 Status: done Blocked By: Desc: The schema generator declares capabilities as a name with one typed value, and generates a typed description of them.

- *Covers:* `ES-D5`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the capability declaration (a name with a boolean, an integer, text or a list of text), and the generated typed form that a filter can compare
  - Unit tests: each of the four types is read and generated, and a capability of another type is refused (`es_d5_*`)
  - Manual: none
- *Done when:*
  - a schema that declares capabilities of every allowed type generates their typed form
- *Implementation Item Dependencies:* `JH-I4`
- *Builds On:* `P-C3`
- *Evidence:* `Capabilities` (check and typed form) and `CapabilityType` in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/capabilities/`, called by `JavaGenerator.generate`, which adds `<Contract>Capabilities.java`, a record with one component per capability (`boolean`, `long`, `String`, `List<String>`); `CapabilitiesTest` (`es_d5_*`, 7 tests, which compile the typed form and compare two values) passed with `./mvnw.cmd -q install`
- *Known gaps:*
  - ES-D5 does not say how a capability name is written or how the typed form is named; a name is lower camel case like a field (`ES-D3`) and not a method of Object, and the form is the record `<Contract>Capabilities`, generated only when the contract declares a capability [accepted: a later decision may change the style, and `JH-I8` and `JH-I12` use this form]

### JH-I8 The descriptor

Summary: JH-I8 Status: done Blocked By: Desc: The schema generator reads and writes the descriptor file of a component, which names the component id, the contract id and the capabilities.

- *Covers:* `ES-D6`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the descriptor model and its reader and writer, with the check that its capabilities match the types that the contract declares
  - Unit tests: a descriptor is written and read back, a descriptor with a missing id is refused, and a capability of the wrong type is refused (`es_d6_*`)
  - Manual: none: how a shim finds the file is written with each shim
- *Done when:*
  - a descriptor for a component that is not started is read, checked against its contract and used without loading the component
- *Implementation Item Dependencies:* `JH-I7`
- *Builds On:* `P-C3`
- *Evidence:* `Descriptor` (the record, and `check` against the schema), `DescriptorFile` (`read` and `write` of a YAML file, text or reader) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/descriptor/`; `DescriptorTest` (`es_d6_*`, 11 tests: written and read back, read from a file without the component, a missing or blank id, an unknown key, bad YAML, a capability of the wrong type, an undeclared, a missing and a wrong contract) passed with `./mvnw.cmd -q install` (91 tests in `tengri-java-schema-generator`)
- *Known gaps:*
  - ES-D6 does not fix the format or the name of the file; the descriptor is YAML like the schema (`ES-D1`), with the keys `component`, `interface` and `capabilities`, and each shim says how it finds the file and what it is called [accepted: a later decision may change the format]
  - ES-D6 does not say how the contract id relates to the schema; it is the name of the contract in the schema (`interface:`) [accepted: a later decision may name the contract by another id]
  - the check refuses a descriptor that leaves out a capability that the contract declares, because the typed form has one component per capability [accepted: ES-D5 does not say whether a value may be absent]

### JH-I9 The parameters

Summary: JH-I9 Status: done Blocked By: Desc: The schema generator declares named parameters in a fixed order, with optional ones and no defaults.

- *Covers:* `ES-D7`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the parameters of a method in order, the optional parameter (null when absent), the refusal of a default value, and the generated Java method signature
  - Unit tests: the order is kept, an optional parameter is generated as optional, and a default value is refused (`es_d7_*`)
  - Manual: none
- *Done when:*
  - a schema with required and optional parameters generates the method signatures in the declared order
- *Implementation Item Dependencies:* `JH-I4`, `JH-I5`
- *Builds On:* `P-C3`
- *Evidence:* `Parameters` (check, `signature`, and the generation of the Java interface) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/parameters/`, called by `JavaGenerator.generate`, which adds `<Contract>.java` with one method per declared method (parameters in the declared order, an optional parameter with the boxed type so it is null when absent, `void` or the output type, and `Errors.throwsClause`); `SchemaReader` refuses a `default` key on a parameter with a message that cites `ES-D7`; `ParametersTest` (`es_d7_*`, 8 tests, one of which compiles the generated interface and reflects on the boxed types) and the adjusted `ErrorsTest` passed with `./mvnw.cmd -q install` (80 tests in `tengri-java-schema-generator`)
- *Known gaps:*
  - ES-D7 does not say how a method is generated or named in Java; the contract is named like the schema contract, is generated only when it declares a method, and a method named like a method of Object, a repeated parameter name, or a declared type named like the contract is refused [accepted: a later decision may change the style, and `JH-I12` uses this contract]
  - an optional parameter is the boxed Java type, so a parameter written `int?` without `optional: true` has the same Java type as an optional `int`; the two are not told apart in Java [accepted: ES-D7 gives no other meaning to `T?` on a parameter]

### JH-I10 The file reference

Summary: JH-I10 Status: done Blocked By: Desc: The schema generator supports the file reference type, for a large input passed by a shared path, alongside bytes.

- *Covers:* `ES-D8`, `JH-D13`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the file reference type in the model and its generated Java form, distinct from bytes
  - Unit tests: a file reference is read, generated as its own type and kept distinct from bytes (`es_d8_*`)
  - Manual: none
- *Done when:*
  - a schema that uses a file reference parameter generates a compiling method
- *Implementation Item Dependencies:* `JH-I4`
- *Builds On:* `P-C3`
- *Evidence:* the kind `FILE` (`file`) in `TypeExpr.Kind`, mapped to `java.nio.file.Path` by `JavaGenerator` (list, map value and optional use the same type) and refused as a declared type name by `TypeChecker`, in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `JavaGeneratorTest` (`es_d8_*`, `jh_d13_*`, 5 new tests of its 20, one of which compiles a record and a method with `file`, `[file]`, `file?` and `bytes`) and `CapabilitiesTest` (`es_d5_*`, which refuses a `file` capability) passed with `./mvnw.cmd -q install`

### JH-I11 No streaming

Summary: JH-I11 Status: done Blocked By: Desc: The schema generator refuses a streaming method, and its model leaves room to add streaming later.

- *Covers:* `ES-D9`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the refusal of a method that declares a stream, with a message that says streaming is not in this version, and a model of a method that does not assume a single result in its public shape
  - Unit tests: a streaming method is refused with that message, and a plain method is read as before (`es_d9_*`)
  - Manual: none
- *Done when:*
  - a schema with a streaming method is refused with a clear message
- *Implementation Item Dependencies:* `JH-I3`
- *Builds On:* `P-C3`
- *Evidence:* `SchemaReader` refuses the method key `stream` with the position of the key, and `MethodDecl` holds a sealed `MethodOutput` (`NoOutput`, `SingleOutput`) in place of `returns()`, in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/` (`reader`, `model`); `SchemaReaderTest` (`es_d9_*`, 2 tests, and the updated `es_d1_*`) passed with `./mvnw.cmd -q install`

### JH-I12 The proof of the first version

Summary: JH-I12 Status: done Blocked By: Desc: The shim contract and the ComponentFinder are written in the schema, generated in Java, and shown on paper to map to OpenAPI and Protobuf.

- *Covers:* `ES-D10`, `ES-D12`, `JH-D15`
- *Deliverables:*
  - Code: the new module `tengri-schemas` at the root (added to the reactor and to the bom, a jar with no code), with the two schema files (the shim contract and the `ComponentFinder`) as YAML in its `src/main/resources`; and, in `tengri-java-schema-generator`, a test-scope dependency on it and a test that reads the two files from the class path and generates them
  - Unit tests: both schemas are read and generate compiling Java (`es_d10_*`), and the module holds the two files and no code (`jh_d15_*`)
  - Manual: `manual/contract-schema-mappings.md`, for each of the two contracts, on how it maps to OpenAPI and to Protobuf
- *Done when:*
  - both contracts are generated from the files of `tengri-schemas`, and the written mappings to OpenAPI and Protobuf cover every method, type and error of both
- *Implementation Item Dependencies:* `JH-I6`, `JH-I8`, `JH-I9`, `JH-I10`, `JH-I11`
- *Builds On:* `P-C3`
- *Evidence:* the module `tengri-schemas` (`tengri-schemas/pom.xml`, in the root `pom.xml` and in `tengri-bom`) with `src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml` and `ComponentFinder.yaml`; `SchemasModuleTest` (`jh_d15_*`, 2 tests) and `FirstVersionProofTest` in `tengri-java-schema-generator` (`es_d10_*`, 4 tests, which generate both files from the class path and compile the Java, and check that the page covers every method, type, error and capability) passed with `./mvnw.cmd -q install`; the page `manual/contract-schema-mappings.md`; `FirstVersionProofTest` also has `es_d12_*` (1 test: no method is named `select` or `delegate`), and the schema names `find` and `handOver` follow the approved `ES-D12`

### JH-I13 The schema generator command line

Summary: JH-I13 Status: done Blocked By: Desc: A command line that reads a contract schema and writes the generated Java source under a root folder, in a package.

- *Covers:* `JH-D11`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, a main class that takes the schema file, the root folder and the package name, runs the generator and writes the source under the root in the package's folders; the module builds a JAR that can be run with `java -jar`
  - Unit tests: a schema is generated into a temporary root under the right package folders, a missing argument or an unknown file is refused with a usage message, and a refused schema gives a non-zero exit code and a message that names the fault (`jh_d11_*`)
  - Manual: manual/schema-generator-cli.md (the arguments and an example)
- *Done when:*
  - the command, run on a schema file, writes compiling Java source under the root folder
- *Implementation Item Dependencies:* `JH-I3`, `JH-I4`
- *Builds On:* `P-C3`
- *Evidence:* `Main` (`run(String[], PrintStream, PrintStream)` and `main`; exit codes 0 written, 1 schema refused or output not writable, 2 wrong arguments) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/cli/`, and the shaded JAR `tengri-java-schema-generator-1.0.0-cli.jar` (`maven-shade-component` 3.6.2, attached with the classifier `cli`, `Main-Class` set); `MainTest` (`jh_d11_*`, 7 tests) and the module (98 tests) passed with `./mvnw.cmd -q install`; `java -jar` on a sample schema wrote `Color.java` and `Point.java` under the package folders, and `javac` compiled them; the page is `manual/schema-generator-cli.md`

### JH-I14 The capability filter

Summary: JH-I14 Status: done Blocked By: Desc: The parser and evaluator of the OSGi-style filter string, in the core API, which compares the capabilities of a descriptor.

- *Covers:* `ES-D11`
- *Deliverables:*
  - Code: in the core API module, a parser for the filter string (`=`, `>=`, `<=`, `&`, `|`, `!`, and nesting) that refuses a malformed filter with the position of the fault, and an evaluator that compares it with the capabilities of a descriptor (boolean, integer, text, list of text) and needs no started component
  - Unit tests: each operator and each capability type, nesting, a malformed filter, a filter on an unknown capability name, and the same results for the same string in every call (`es_d11_*`)
  - Manual: manual/capability-filter.md (the syntax and examples)
- *Done when:*
  - a filter string selects the right descriptors from a list of descriptors of every capability type
- *Implementation Item Dependencies:* `JH-I1`, `JH-I7`
- *Builds On:* `P-C4`
- *Evidence:* `CapabilityFilter` (`parse` and `matches(Map<String, ?>)`) and `CapabilityFilterException` (a `TengriInvalidCallException` with `getPosition()`) in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `CapabilityFilterTest` (`es_d11_*`, 10 tests) passed with `./mvnw.cmd -q install`; the page is `manual/capability-filter.md`
- *Known gaps:*
  - ES-D11 does not say how a comparison behaves for an unknown name, a value of the wrong type, a list, or a boolean with `>=`; a comparison is false for an unknown name or a value that cannot be read as the capability's type, true for a list when true for any element, and false for `>=` or `<=` on a boolean, as an OSGi filter does; there is no `*` wildcard and a backslash escapes a character [accepted: a later decision may change these rules]
  - the filter compares a map of capability values, and not yet the generated `<Contract>Capabilities` record of `JH-I7`, which belongs to the schema generator and not to the core API; a caller builds the map from the record [accepted: the items that read descriptors (`JH-I8`, `JH-I12`) join the two]

### JH-I15 The Java shim contract

Summary: JH-I15 Status: done Blocked By: Desc: The Java form of the shim contract (start, stop, ready, restart, handOver), and the error for a failed authentication, in the core API.

- *Covers:* `EO-D10`, `EO-D12`
- *Deliverables:*
  - Code: in the core API module, the Java shim contract generated from the schema of `JH-I12` (start a component, stop a component, report whether it is ready, restart it, hand over to another shim), and an error that a shim raises for a failure to authenticate; no leasing
  - Unit tests: a fake shim implements the contract and a host starts, checks, restarts and stops a component through it, a shim delegates to another shim, and an authentication failure is raised as that error (`eo_d10_*`, `eo_d12_*`)
  - Manual: none: the guide for a Java component author is made with the shims
- *Done when:*
  - a fake shim that implements the contract runs a fake component through all five operations, and reports an authentication failure
- *Implementation Item Dependencies:* `JH-I2`, `JH-I12`
- *Builds On:* `P-C4`
- *Evidence:* the package `com.diamondq.tengri.shim` of `tengri-java-core` (`Shim`, `ComponentRef`, `ShimCapabilities`, `ComponentNotFoundException`, `ComponentFailedException`, `AuthenticationFailedException`), generated from `Shim.yaml` with the generator CLI and committed, so the core API does not depend on the generator; `ShimTest` (`eo_d10_*`, 4 tests, and `eo_d12_*`, 1 test) passed with `./mvnw.cmd -q install`

### JH-I16 The reworked shim schema

Summary: JH-I16 Status: done Blocked By: Desc: The schema of the shim contract rewritten for instances, discovery and configuration, with its proof and its written mappings.

- *Covers:* `EO-D14`, `EO-D15`, `ES-D13`
- *Deliverables:*
  - Code: `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml` rewritten with the methods `describeShim`, `configShim`, `discover`, `describe`, `start`, `stop`, `restart`, `reconfigure` and `running`, no capabilities and no `handOver` or `isReady`; the types `ComponentRef`, `InstanceRef`, `ComponentConfig`, `ShimConfig`, `ConfigEntryDescription`, `ShimConfigDescription`, `ComponentDescription`, `CapabilityValue` and `DiscoverResult`; the errors `ComponentNotFound`, `InstanceNotFound`, `ComponentFailed`, `AuthenticationFailed`, `ShimNotConfigured` and `ConfigInvalid`
  - Unit tests: the schema is read and generates compiling Java (`es_d10_*`, updated, with a contract of the test fixtures that has capabilities in place of the shim for the proof of generated capabilities), and the shim schema has the methods, types and errors above and no capabilities (`eo_d14_*`, `eo_d15_*`, `es_d13_*`)
  - Manual: `manual/contract-schema-mappings.md`, the shim part rewritten for the new methods, types and errors, to OpenAPI and to Protobuf
  - Comments: `Shim.yaml` has good comments on every piece (contract, types, fields, methods and errors), as it is the cornerstone contract of the project
- *Done when:*
  - the new schema is generated from `tengri-schemas`, and the written mappings cover every method, type and error of it
- *Implementation Item Dependencies:* `JH-I12`
- *Builds On:* `P-C5`
- *Evidence:* `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml` rewritten with the nine methods, ten types and six errors, no capabilities, and comments on every piece; `FirstVersionProofTest` in `java/tengri-java-schema-generator` (`es_d10_*` updated to use the fixture `src/test/resources/fixtures/CapabilityProbe.yaml` for generated capabilities, `eo_d14_*`, `eo_d15_*`, `es_d13_*`) passed with `./mvnw.cmd -q install`; the Shim part of `manual/contract-schema-mappings.md` rewritten for OpenAPI and Protobuf and checked by `es_d10_the_mappings_cover_every_method_type_and_error_of_both`

### JH-I17 The reworked Java shim contract

Summary: JH-I17 Status: done Blocked By: Desc: The Java form of the reworked shim contract in the core API, with a fake shim that runs instances.

- *Covers:* `EO-D14`, `EO-D15`
- *Deliverables:*
  - Code: in the core API module, the Java interface, records and errors of the package `com.diamondq.tengri.shim` generated again from the schema of `JH-I16` with the generator CLI and committed, with `ShimCapabilities` removed
  - Unit tests: a fake shim is configured, discovers components (with a seed, a stale seed and a removed component), describes a component, starts two instances of one component, lists them with `running`, reconfigures, restarts and stops them, and raises `ShimNotConfigured`, `InstanceNotFound` and `ConfigInvalid` where they apply (`eo_d14_*`, `eo_d15_*`); the `eo_d10_*` and `eo_d12_*` tests are updated to the new methods
  - Manual: none: the guide for a Java component author is made with the shims
- *Done when:*
  - a fake shim that implements the contract runs two instances of a fake component through every operation, and reports an authentication failure
- *Implementation Item Dependencies:* `JH-I15`, `JH-I16`
- *Builds On:* `P-C5`
- *Evidence:* the package `com.diamondq.tengri.shim` in `java/tengri-java-api` generated again from `Shim.yaml` with the generator CLI (`ShimCapabilities` removed; new `InstanceRef`, `ComponentConfig`, `DiscoverResult`, `ComponentDescription`, `ConfigInvalidException` and the other generated files); `ShimTest` rewritten with a fake shim that discovers (seed, stale seed, removed), describes, runs two instances through start, reconfigure, restart, stop and running, and raises `ShimNotConfigured`, `InstanceNotFound`, `ConfigInvalid` and `AuthenticationFailed` (`eo_d10_*`, `eo_d12_*`, `eo_d14_*`, `eo_d15_*`); passed with `./mvnw.cmd -q install`

### JH-I18 The Java shim contract

Summary: JH-I18 Status: done Blocked By: Desc: The Java-only contract that extends the shim contract with `resolve`, which gives the instance of an instance, implemented by every shim that serves a Java host.

- *Covers:* `JH-D17`
- *Deliverables:*
  - Code: in the core API module, in the package `com.diamondq.tengri` (not in the generated package `com.diamondq.tengri.shim`), the hand-written contract `JavaShim`, which extends `Shim` with `Object resolve(InstanceRef instance)` and has good comments
  - Unit tests: a fake shim that implements the contract resolves a started instance to its instance, resolves two instances of one component to two objects, and raises `InstanceNotFound` for an instance that was stopped or never made (`jh_d17_*`)
  - Manual: none: the guide for a Java component author is made with the shims
- *Done when:*
  - a fake shim that implements the contract returns the object of a started instance
- *Implementation Item Dependencies:* `JH-I17`
- *Builds On:* `P-C6`
- *Evidence:* the hand-written contract `JavaShim` in `java/tengri-java-api` (package `com.diamondq.tengri`), which extends `Shim` with `Object resolve(InstanceRef instance)`; `JavaShimTest` runs a fake shim that resolves a started instance, resolves two instances to two objects and raises `InstanceNotFound` for a stopped or never made instance (`jh_d17_*`); passed with `./mvnw.cmd -q install`

### JH-I19 The host takes shims

Summary: JH-I19 Status: done Blocked By: Desc: The Tengri object makes the Tengri JAR shim and takes the place of `TengriComponentSource`, and a finder finds the running instances and gets, starts and stops them through the shims.

- *Covers:* `JH-D16`, `JH-D18`, `JH-D19`, `JH-D20`, `EO-D18`
- *Deliverables:*
  - Code: in the core API module, the builder of `Tengri` takes the `ShimConfig` of the Tengri JAR shim, and `build()` makes that shim by its class name, checks the configs (`JH-D18`) and calls `configShim`; an internal method gives a test a fake `JavaShim`; the instance ids are unique over the shims and `reconfigure(InstanceRef, ComponentConfig)` and `stop` reach the right shim (`JH-D19`); `ComponentFinder<T>` has `find`, the two forms of `acquire` and `stop`, with `InstanceEntry<T>` and `StartPolicy`, and matches the contract id of the `@Contract` of `T` (`JH-D20`); `TengriComponentSource` is deleted, with no adapter; `JarComponentSource` and its test leave the Tengri JAR shim module, which keeps only its `package-info` until `JT-I2`; `CoreApiDependencyTest` allows the class-name load of the two shims and still fails for a Maven dependency on a shim
  - Unit tests: `TengriHostApiTest` moved to a fake `JavaShim`, keeping `jh_d4_*`, `jh_d6_*`, `jh_d7_*`, `jh_d14_*`, `eo_d3_*` and `eo_d9_*`, and with `jh_d16_*`, `jh_d19_*` and `jh_d20_*` for the builder and the ids over two fake shims, `eo_d18_*` for `find` and for `acquire` with each policy (running or none, a failed start, a form with and without config, the first match) and for `stop`, and `jh_d18_*` for a config that lacks a required entry (with and without a default) in `configShim`, `start` and `reconfigure`, which raises `ConfigInvalid` naming the entry and does not call the fake shim
  - Manual: none
- *Done when:*
  - a host built with fake shims finds the running instances that match, gets or starts one by each policy and stops it, and `TengriComponentSource` is no longer in the code
- *Implementation Item Dependencies:* `JH-I2`, `JH-I17`, `JH-I18`, `JH-I21`, `JH-I22`
- *Builds On:* `P-C6`
- *Evidence:* in `java/tengri-java-api`, `Tengri` (the builder takes `jarShimConfig(ShimConfig)`; `build()` loads `com.diamondq.tengri.shim.jar.JarShim` by name, which `JT-I2` writes, and raises an unchecked `TengriException` that says the Tengri JAR shim is not on the class path while the class is absent; it checks the configs and calls `configShim`; the package-private `shimForTest` gives a test a fake `JavaShim`; instance ids are `<shim name>:<id>` and `stop` and `reconfigure(InstanceRef, ComponentConfig)` strip the name and reach the right shim), `ComponentFinder<T>` (`find`, two forms of `acquire`, `stop`), `InstanceEntry<T>` and `StartPolicy`; `TengriComponentSource` is deleted with no adapter, and `JarComponentSource` and its test are deleted from `java/shims/tengri-java-shim-jar`, which keeps its `package-info` and the test contracts `Greeter` and `Namer`; `TengriHostApiTest` runs fake shims (`jh_d4_*`, `jh_d6_*`, `jh_d7_*`, `jh_d14_*`, `eo_d3_*`, `eo_d9_*`, `jh_d16_*`, `jh_d18_*`, `jh_d19_*`, `jh_d20_*`, `eo_d18_*`), and `CoreApiDependencyTest` (`jh_d37_*`) is unchanged and still fails for a Maven dependency on a shim; passed with `./mvnw.cmd -q install`

### JH-I21 The capability values of an instance

Summary: JH-I21 Status: done Blocked By: Desc: `InstanceRef` of the shim schema has its own capability values, in the schema, the generated Java, the written mappings and the fake shims.

- *Covers:* `EO-D17`
- *Deliverables:*
  - Code: `Shim.yaml` gives `InstanceRef` the field `capabilities` of `{text: CapabilityValue}` with a comment, and the comments that say that an instance keeps the values of its component descriptor now say that it has its own; the package `com.diamondq.tengri.shim` of `tengri-java-core` is generated again and committed
  - Unit tests: the schema has the field (`eo_d17_*`), and a fake shim starts two instances of one component with different values and gives them in `start` and in `running`, and an instance keeps its values across `restart` (`eo_d17_*`); the fake shims of the tests are updated
  - Manual: `manual/contract-schema-mappings.md`, the `InstanceRef` part, for OpenAPI and Protobuf
- *Done when:*
  - two instances of one fake component report different capability values through `running`
- *Implementation Item Dependencies:* `JH-I16`, `JH-I17`, `JH-I18`
- *Builds On:* `P-C6`
- *Evidence:* `InstanceRef` in `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml` has `capabilities` (`{text: CapabilityValue}`) with a comment, and the header and `ComponentDescription` comments say that an instance has its own values; the package `com.diamondq.tengri.shim` in `java/tengri-java-api` generated again with the generator CLI (only `InstanceRef` changed); `FirstVersionProofTest` (`eo_d17_an_instance_has_its_own_capability_values`) and `ShimTest` (`eo_d17_*`: two instances of one fake component report different values through `running`, the component keeps the values of its descriptor, values kept across `restart`, current after `reconfigure`, caller-passed values ignored) passed with `./mvnw.cmd -q install`, and the fake shims of `ShimTest` and `JavaShimTest` are updated; the `InstanceRef` row of `manual/contract-schema-mappings.md` gives the OpenAPI and Protobuf forms

### JH-I22 The contract id annotation

Summary: JH-I22 Status: done Blocked By: Desc: The annotation `@Contract` that gives a Java contract its YAML contract id, written by the schema generator on the contracts that it generates.

- *Covers:* `JH-D20`
- *Deliverables:*
  - Code: in the core API module, the annotation `@Contract` (a `String` value, kept at run time) in the package `com.diamondq.tengri`; the schema generator writes it on each generated interface, with the contract id of the schema, and the `Shim` package of `tengri-java-core` is generated again and committed
  - Unit tests: a generated interface carries the annotation with the id of its schema (`jh_d20_*`)
  - Manual: `manual/contract-schema-mappings.md`, the Java part, says that the annotation holds the contract id
- *Done when:*
  - a generated interface has the annotation, and a test reads its value at run time
- *Implementation Item Dependencies:* `JH-I13`
- *Builds On:* `P-C6`
- *Evidence:* the annotation `Contract` in `java/tengri-java-api` (package `com.diamondq.tengri`, a `String` value, `RUNTIME`); `Parameters.generate` of `tengri-java-schema-generator` writes `@com.diamondq.tengri.Contract("<contract>")` on the generated interface, and the generator module has `tengri-java-core` as a test dependency so that generated code compiles; `Shim.java` in `java/tengri-java-api` generated again with the generator CLI (only the annotation line is new); `ParametersTest` (`jh_d20_*`: the source has the annotation, and a compiled contract gives its id at run time) and `ContractTest` (`jh_d20_*`: `Shim` carries `"Shim"`) passed with `./mvnw.cmd -q install`; the Java part of `manual/contract-schema-mappings.md` says that the annotation holds the contract id

### JH-I20 Take the ComponentFinder out of the contract schemas

Summary: JH-I20 Status: done Blocked By: Desc: `ComponentFinder.yaml` leaves `tengri-schemas`, so that the module holds only the shim contract, and the Java `ComponentFinder<T>` is the reference for other languages.

- *Covers:* `EO-D16`
- *Deliverables:*
  - Code: delete the schema file of the `ComponentFinder` from the schemas folder of `tengri-schemas`; the description in `tengri-schemas/pom.xml` names only the shim contract; `SchemasModuleTest` and `FirstVersionProofTest` read and generate `Shim` alone; the Javadoc of `ComponentFinder` names `EO-D16` as the reference for other languages
  - Unit tests: the module holds the one schema file and no code (`jh_d15_*`), the shim contract is read and generates compiling Java (`es_d10_*`), and no method is named `select` or `delegate` (`es_d12_*`)
  - Manual: `manual/contract-schema-mappings.md` loses the section on the `ComponentFinder`, and `CLAUDE.md` says the module holds the shim contract
- *Done when:*
  - no schema file of the `ComponentFinder` is left, and the build passes
- *Implementation Item Dependencies:* `JH-I12`
- *Builds On:* `P-C6`
- *Evidence:* `ComponentFinder.yaml` is deleted from `tengri-schemas`; `SchemasModuleTest` (`jh_d15_*`, 2 tests: the one schema file, no code, no ComponentFinder schema) and `FirstVersionProofTest` (`es_d10_*`, `es_d12_*`, `eo_d16_*`, 9 tests) passed with `./mvnw.cmd -q install`; `manual/contract-schema-mappings.md` has no ComponentFinder section; the Javadoc of `ComponentFinder` and `CLAUDE.md` name `EO-D16`

### JH-I23 The ConfigSource contract

Summary: JH-I23 Status: done Blocked By: Desc: The schema of the ConfigSource contract in `tengri-schemas`, with its proof, its written mappings and the generated Java in the core API.

- *Covers:* `ES-D14`
- *Deliverables:*
  - Code: `ConfigSource.yaml` in the schemas folder of `tengri-schemas` (`lookup(requester, entries)`, the requester record, the `priority` capability), with comments; the Java package of the contract in `tengri-java-core`, generated with the generator CLI and committed
  - Unit tests: the schema is read and generates compiling Java (`es_d14_*`), the module holds the two schema files and no code (`jh_d15_*`), no method is named `select` or `delegate` (`es_d12_*`)
  - Manual: `manual/contract-schema-mappings.md` has the `ConfigSource` part for OpenAPI and Protobuf, and `CLAUDE.md` says that the module holds two contracts
- *Done when:*
  - the Configuration schema generates Java that compiles, and the build passes
- *Implementation Item Dependencies:* `JH-I16`, `JH-I22`
- *Builds On:* `P-C8`
- *Evidence:* `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/configsource/ConfigSource.yaml` (contract `ConfigSource`, the types `RequesterKind`, `Requester`, `ConfigEntryKind` and `ConfigEntryDescription` (the last two declared again, because a schema file is read alone), the capability `priority` as `int`, the method `lookup(requester, entries)` that returns `{text: text}`, no errors), with comments; the package `com.diamondq.tengri.configuration` in `java/tengri-java-api` generated with the generator CLI and committed; `FirstVersionProofTest` (`es_d14_*`: the schema has the one method and the capability, and generates compiling Java; `es_d12_*`: no method is named `select` or `delegate`; the mappings test now covers `ConfigSource`) and `SchemasModuleTest` (`jh_d15_*`: the module holds the three schema files and no code) passed with `./mvnw.cmd -q install`; the `ConfigSource` part of `manual/contract-schema-mappings.md` for OpenAPI and Protobuf; `CLAUDE.md` names the contracts that the module holds

### JH-I24 The host fills config from the stores

Summary: JH-I24 Status: done Blocked By: Desc: The Tengri object queries the available ConfigSource instances for the entries that a caller left without a value, merges the answers by priority and checks the config after it.

- *Covers:* `EO-D19`, `JH-D21`
- *Deliverables:*
  - Code: in the core API, the lookup before the check of `JH-D18` on `configShim`, `start` and `reconfigure`, with the order caller, store, default, the merge by `priority` and then order found, no cache, no logging of a secret; the builder option `configurationLookup(boolean)`, true by default; the config of a `ConfigSource` component is never looked up
  - Unit tests: with fake `ConfigSource` instances, a value comes from a store, a value of the caller wins, a default is used last, two stores merge by priority and by order found, a missing required entry is still `ConfigInvalid`, no instance behaves as before, the option off does not query, and a secret value does not reach a log (`eo_d19_*`, `jh_d21_*`)
  - Manual: manual/config-source.md (the keys, the order of a value and the merge)
- *Done when:*
  - a component started with an empty config gets its required entries from a fake store
- *Implementation Item Dependencies:* `JH-I19`, `JH-I23`
- *Builds On:* `P-C8`
- *Evidence:* in `java/tengri-java-api`, `Tengri` (`fillSettings` and `stores` find the running `ConfigSource` instances of the shims that are configured, order them by the `priority` capability and then the order found, ask them for the entries without a value and keep the first answer; it runs before `checkConfig` in `build()` for `configShim`, in the finder `start` and in `reconfigure`; the caller wins and the default stays with the entry; no cache; the log names entries and never a value; a `ConfigSource` component is never looked up; `Builder.configurationLookup(boolean)`, true by default); `ConfigurationLookupTest` (`eo_d19_*`, `jh_d21_*`: a value from a store, the caller wins, the default last, the merge by priority and order found, `ConfigInvalid` still raised, no instance as before, the option off, no cache, `configShim` and `reconfigure`, a ConfigSource component, a secret not in the log) passed with `./mvnw.cmd -q install`; `manual/config-source.md`

### JH-I25 ConfigInvalid on restart

Summary: JH-I25 Status: done Blocked By: Desc: `restart` of the shim contract declares `ConfigInvalid`, in the schema, the generated Java interface and the shims.

- *Covers:* `EO-D20`
- *Deliverables:*
  - Schema: `ConfigInvalid` in the `errors` of `restart` in `tengri-schemas`, and the generated Java of the package `com.diamondq.tengri.shim` made again with the generator CLI
  - Code: the HTTP shim raises `ConfigInvalid` for a stored config that no longer opens at `restart`; callers of `restart` handle the new checked error
  - Unit tests: a fake shim and the HTTP shim raise `ConfigInvalid` from `restart` (`eo_d20_*`)
- *Done when:*
  - `restart` declares `ConfigInvalid` and the HTTP shim raises it for a trust store that no longer opens
- *Implementation Item Dependencies:* `JH-I17`
- *Evidence:* `restart` in `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml` declares `ConfigInvalid`; `Shim.java` generated again with the generator CLI (only `restart` changed); `HttpShim.restart` raises it for a stored trust store that no longer opens (`eo_d20_*` in `HttpShimTrustTest`); passed with `./mvnw.cmd -q install`
- *Manual:* none: the contract is generated and the HTTP shim page `manual/http-binding.md` does not describe the shim contract errors

### JH-I26 The embedded components in the host

Summary: JH-I26 Status: done Blocked By: Desc: The `EmbeddedComponent` record, the `EmbeddedComponentRegistry` contract and the registration methods of the builder and of the Tengri object, and `build()` that makes the embedded shim before the Tengri JAR shim.

- *Covers:* `JE-D1`, `JE-D2`, `JH-D22`
- *Deliverables:*
  - Code: in the core API module, in the package `com.diamondq.tengri`, the record `EmbeddedComponent` (with the helper that fills the `contractId` from the `@Contract` of the contract) and the contract `EmbeddedComponentRegistry`, both with good comments; the builder method `embeddedComponent(EmbeddedComponent)`; the methods `embeddedComponent(EmbeddedComponent)` and `removeEmbeddedComponent(String)` of the Tengri object, which stop the running instances of a removed component; `build()` loads `com.diamondq.tengri.shim.embedded.EmbeddedShim` by name, registers the components, calls `configShim` and puts it before the Tengri JAR shim; a duplicate component id raises a `TengriException`; `CoreApiDependencyTest` still fails for a Maven dependency on a shim
  - Unit tests: with a fake `JavaShim` that also implements the registry, the builder registers each component before `configShim`, a duplicate fails at `build()` and at a later call, a later registration and a removal reach the registry, a removal stops the instances, the helper fills the `contractId`, and `find` lists the embedded instances first (`je_d1_*`, `je_d2_*`, `jh_d22_*`)
  - Manual: none: the page `manual/embedded-components.md` is `JE-I2`
- *Done when:*
  - a host built with a fake embedded shim registers a component before `build()` and after it, and removes it
- *Implementation Item Dependencies:* `JH-I19`, `JH-I22`
- *Builds On:* `P-C11`
- *Evidence:* `EmbeddedComponent` (a record with a helper `of` that takes the contract id from `@Contract`) and `EmbeddedComponentRegistry` in `java/tengri-java-api` (package `com.diamondq.tengri`); `Tengri.Builder.embeddedComponent`, `Tengri.embeddedComponent` and `Tengri.removeEmbeddedComponent` (a removal stops the running instances of the component in the embedded shim, then calls `remove`); `build()` loads `com.diamondq.tengri.shim.embedded.EmbeddedShim` by name, registers the components, calls `configShim` and puts the shim before the Tengri JAR shim (when that class is not on the class path, `build()` makes no embedded shim unless a component is registered, which is an error); `EmbeddedComponentHostTest` (`je_d1_*`, `je_d2_*`, `jh_d22_*`, 11 tests, with a fake embedded shim that implements the registry) and `CoreApiDependencyTest` passed with `./mvnw.cmd -q install`; `eo_d3_host_api_has_no_way_to_name_a_placement` in `TengriHostApiTest` lets the two methods named by `JE-D1` through
- *Manual:* none: the page is written by `JE-I2`

### JH-I27 A blank filter matches every instance

Summary: JH-I27 Status: done Blocked By: Desc: `find` and `acquire` of the Java finder accept a null or blank filter and match every instance, instead of raising `TengriInvalidCallException`.

- *Covers:* `EO-D21`
- *Deliverables:*
  - Code: in `Tengri.java` of the core API, the method that parses the filter (now rejects a null or blank one) returns a filter that matches every component and every instance when the filter is null or blank, so `find` lists every running instance in the order of the shims and `acquire` applies its start policy to the first running instance or the first component (`EO-D18` point 2); comments cite `EO-D21`; the Javadoc of `ComponentFinder` no longer says that a null or blank filter is rejected
  - Unit tests: `find(null)` and `find("  ")` list every running instance in the order of the shims and start none; `acquire` with a null or blank filter and `NEVER`, `IF_NONE` and `ALWAYS` follows `EO-D18` (`NEVER` with nothing running gives none, `ALWAYS` starts the first component); a non-blank bad filter still raises `TengriInvalidCallException`; the tests that expected a rejection of a blank filter is changed (`eo_d21_*`)
  - Manual: a section in `manual/capability-filter.md` that says a null or blank filter matches every instance, for `find` and for `acquire`, with the warning that `acquire` with `ALWAYS` then starts the first component of the contract; the note in `manual/embedded-components.md` that `find` and `acquire` reject a null or blank filter is replaced by the same rule
- *Done when:*
  - `find(null)` returns every running instance of the contract, and `get(null, StartPolicy.IF_NONE)` returns the first running instance or starts the first component
- *Implementation Item Dependencies:* `JH-I19`
- *Builds On:* `ES-D11`
- *Evidence:* `ShimProvider.parse` in `Tengri.java` returns `CapabilityFilter.matchAll()` (new, package-private) for a null or blank filter; the Javadoc of `ComponentFinder` is changed; `BlankCriteriaTest` (`eo_d21_*`, 6 tests) and the changed `jh_d7_invalid_call_raises_an_unchecked_error_at_once` in `TengriHostApiTest`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/capability-filter.md`, `manual/embedded-components.md`

### JH-I29 The lockstep version and the schema artifact

Summary: JH-I29 Status: done Blocked By: Desc: One `${revision}` for every module, the `1.0.0-SNAPSHOT` version on `main`, and the `zip` artifact of the schema in `tengri-schemas`.

- *Covers:* `EO-D22`, `JH-D23`
- *Deliverables:*
  - Build: `distributionManagement` in the root POM for the Nexus release repository (server id `dq-release`) and snapshot repository (`JH-D23` point 1)
  - Build: the version of the root, parent, bom and every module is `${revision}` with `revision` set once in the root POM to `1.0.0-SNAPSHOT`, the POMs flattened as `master-parent` does; a build with `-Drevision=1.0.0` gives every module `1.0.0`
  - Build: `tengri-schemas` attaches the YAML of `src/main/resources/schemas` as a `zip` artifact (an assembly), deployed under the same version
  - Unit tests: a build test that the zip holds every schema file and the version of the modules is the one of `revision` (`eo_d22_*`)
- *Done when:*
  - `./mvnw -q install -Drevision=1.0.0` installs every module and the schema zip at `1.0.0`
- *Implementation Item Dependencies:* `JH-I1`
- *Manual:* none: no user documentation describes the build yet
- *Evidence:* the root `pom.xml` (`revision` set to `1.0.0-SNAPSHOT`, `distributionManagement` with the server id `dq-release` for the release and the snapshot repository, and the enforcer `banDynamicVersions` rule allowed snapshots because the modules reference each other at a `-SNAPSHOT`); the root is now the parent of `tengri-masterparent` (its own parent is `master-parent`), because Maven reads `${revision}` only from the POMs above a module, so it is the one place that sets it; `profiles/type-pom` in the root so its POM is flattened; every other POM uses `${revision}`; `tengri-schemas/pom.xml` and `src/assembly/schemas-zip.xml` attach `tengri-schemas-<version>-schemas.zip`; `SchemaZipTest` (`eo_d22_*`, `jh_d23_*`, 3 tests); `./mvnw.cmd -q install` passed in full, and `./mvnw.cmd -q install -Drevision=1.0.0` installed every module and the zip at `1.0.0` into the local Maven repository

### JH-I30 The GitHub Actions release workflow

Summary: JH-I30 Status: done Blocked By: Desc: The workflows that build and test every change, deploy the snapshot from `main` and make a release to the DiamondQ Nexus repository.

- *Covers:* `EO-D22`, `JH-D23`
- *Deliverables:*
  - CI: `.github/workflows/build.yml` runs `./mvnw -q install` and `dq-design build --strict` on every push and pull request, with the JDK 21 toolchain
  - CI: a snapshot deploy from `main` to the Nexus snapshot repository
  - CI: the workflows write a `settings.xml` from the secrets `NEXUS_USERNAME` and `NEXUS_PASSWORD` and import `GPG_PRIVATE_KEY` with `GPG_PASSPHRASE` (`JH-D23` point 2)
  - CI: `.github/workflows/release.yml` (started by hand with the version, `workflow_dispatch`, `JH-D23` point 3) sets `revision`, builds, signs (the workflow sets the property `jenkins=true` that `master-parent` uses for its signing profile), deploys to the Nexus release repository, tags `vX.Y.Z`, attaches the schema zip to the GitHub release, and sets `revision` on `main` to the next `-SNAPSHOT`
  - Documentation: the secrets that the workflows need, in the repository README or a manual page
- *Done when:*
  - A release run from a test version deploys signed artifacts and the schema zip, and tags the commit
- *Implementation Item Dependencies:* `JH-I29`
- *Manual:* none: the process is for the maintainers, described in the workflow files
- *Evidence:* `.github/workflows/build.yml` (build and test job on every push and pull request with the Temurin 21 toolchain, `dq-design build --strict`, and a snapshot job only for a push to `main`) and `.github/workflows/release.yml` (`workflow_dispatch` with the version, on `main`: version check, free tag check, key import, `set-revision`, `dq-design build --strict`, `-Djenkins=true deploy` with `MAVEN_GPG_PASSPHRASE`, tag `vX.Y.Z` after the deploy, `gh release create` with the schema zip, `revision` moved to the next `-SNAPSHOT`); `.github/scripts/ci_tools.py` (settings from the secrets, version handling) with `.github/scripts/test_ci_tools.py` (`eo_d22_*`, `jh_d23_*`, 5 tests, run by both workflows and passing with `python -I -m unittest discover .github/scripts`); both workflow files parse as YAML; the secrets are described in `README.md`. A real release run needs GitHub Actions, the secrets and the Nexus server, so it has not been run here

### JH-I31 The Tengri object attaches itself to a shim that needs it

Summary: JH-I31 Status: done Blocked By: Desc: The `TengriAware` contract of the core API, which the Tengri object calls on a shim that implements it before `configShim`, and the `componentId` capability of every component and instance.

- *Covers:* `JH-D24`
- *Deliverables:*
  - `TengriAware` in the core API and its call in `build()`, and the `componentId` capability that the host adds, with tests (`jh_d24_*`)
- *Done when:*
  - the tests pass and `JH-D24` is approved
- *Implementation Item Dependencies:* `JH-I26`
- *Manual:* none: a host API for shims
- *Evidence:* `TengriAware` and its call in `Tengri.Builder.build()` (after the shims are made, before `describeShim` and `configShim`), and the `componentId` entry that `plain` adds to the values of `find`, `acquire` and the start search, in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `TengriAwareTest` (`jh_d24_*`, 5 tests) passed with `./mvnw.cmd -q install`

### JH-I32 Rules on a record

Summary: JH-I32 Status: done Blocked By: Desc: The `rules:` list of a record in the schema reader, the CEL checker in the core API, and the compact constructor of a generated record that calls it.

- *Covers:* `ES-D15`, `JH-D25`
- *Deliverables:*
  - Code: in the schema reader, the `rules:` list of a record (a name and a CEL expression, a name used once in a record), with the type check of each expression against the field types (an unknown field or a result that is not boolean is a `SchemaException` with the position); in the core API, the CEL engine dependency (`cel-java`) and the checker, which takes a rule list and a map of name to value, compiles each expression once per record type and evaluates it, with the value mapping of `JH-D25` point 4; in the generator, the compact constructor of a record with rules, which calls the checker and raises `TengriInvalidCallException` with the rule name
  - Unit tests: a valid rule, a violated one, an unknown field, an expression that is not boolean, an optional field with `has` (null and empty `Optional` alike), a rule over two fields, and a record made by a binding read (`es_d15_*`, `jh_d25_*`)
  - Manual: `manual/contract-schema-mappings.md` gets the rules and their mapping in OpenAPI and Protobuf
- *Done when:*
  - a medialy-style record (`Emotion` with `value >= 0.0 && value <= 1.0`) is generated, and a value outside the range raises the invalid-call error that names the rule
- *Evidence:* `RecordRules` (the checker, the `has` macro and the value mapping) in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `RuleDecl`, `RecordDecl.rules`, `SchemaReader` (the `rules:` list), `rules/Rules.java` (the type check) and `JavaGenerator` (the static rule list and the compact constructor), in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `RecordRulesTest` (`jh_d25_*`) and `RulesTest` (`es_d15_*`, `jh_d25_*`, with the `Emotion` record generated, compiled and made with a value in and out of the range) passed with `./mvnw.cmd -q install`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I33 The options of the generator and its command line

Summary: JH-I33 Status: done Blocked By: Desc: An options record for `JavaGenerator.generate`, and the CLI flags `--optional` and `--package-info`, with no change to the output when no option is given.

- *Covers:* `JH-D26`
- *Deliverables:*
  - Code: the options record (the optional style `null` or `optional`, and the package-info policy `auto` or `never`) passed to `generate`; the CLI flags `--optional=null|optional` and `--package-info=auto|never` before the three positional arguments, with a message for a value that is not allowed
  - Unit tests: the flags parse, a wrong value is refused, and the output with no option is identical to the output before this item (`jh_d26_*`)
  - Manual: `manual/schema-generator-cli.md` describes both flags
- *Done when:*
  - the CLI accepts both flags and `generate` gives the same files as before when no option is given
- *Evidence:* `GeneratorOptions`, the three-argument `JavaGenerator.generate` and the flags of `cli/Main.java` in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `OptionsTest` (`jh_d26_*`, 6 tests) passed with `./mvnw.cmd -q install`
- *Manual:* `manual/schema-generator-cli.md`

### JH-I34 The optional mode of the generator

Summary: JH-I34 Status: done Blocked By: Desc: With `--optional=optional`, a `T?` is a `java.util.Optional<T>` in the components of a record, the fields of an error and the result of a method.

- *Covers:* `JH-D26`
- *Deliverables:*
  - Code: in the generator, the `Optional` type for an optional component, error field, method result and list or map element (the inner type boxed), nullable parameters in both modes, and the Javadoc notes "may be null" and "empty when absent"
  - Unit tests: each place, `int?` as `Optional<Long>`, a parameter that stays nullable, and a generated schema that compiles in both modes (`jh_d26_*`)
  - Manual: `manual/contract-schema-mappings.md` gets the Java type of an optional value in both modes
- *Done when:*
  - the three medialy schemas generate and compile in both modes
- *Implementation Item Dependencies:* `JH-I33`
- *Evidence:* the optional style in `JavaGenerator`, `errors/Errors.java` and `parameters/Parameters.java` in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `OptionalStyleTest` (`jh_d26_*`, 9 tests; three medialy-style schemas compiled in both modes) and the changed `OptionsTest` passed with `./mvnw.cmd -q install`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I35 JSpecify nullness and the package-info of the generator

Summary: JH-I35 Status: done Blocked By: Desc: The JSpecify `@Nullable` on whatever the generated code can leave null, the JSpecify dependency, and the generated `package-info.java` with `@NullMarked`.

- *Covers:* `JH-D27`
- *Deliverables:*
  - Code: the type-use annotation written inside the type name (`java.lang.@Nullable String`, `byte @Nullable []`) for every parameter, component, field, result and element that can be null, and only the optional parameters and the message and cause of an error with `optional`; `org.jspecify:jspecify` on the compile class path of the core API and of the generator tests; `generate` returns a `package-info.java` with `@NullMarked`, which the CLI writes only when the output folder has none for the package, and `--package-info=never` leaves out
  - Unit tests: the annotation in each position in both modes, the output compiles with JSpecify, an existing `package-info.java` is left alone, and `never` writes none (`jh_d27_*`)
  - Manual: `manual/schema-generator-cli.md` gets the package-info behaviour and the JSpecify dependency
- *Done when:*
  - the generated code of the three medialy schemas compiles with JSpecify and has no `package-info.java` clash
- *Implementation Item Dependencies:* `JH-I33`, `JH-I34`
- *Evidence:* `nullable` and the package-info in `JavaGenerator`, the skip of an existing file in `cli/Main.java`, and the JSpecify dependency in `java/tengri-java-api/pom.xml`; `NullMarkedTest` (`jh_d27_*`, three medialy-style schemas compiled with JSpecify in both modes and through the CLI into one package) and the updated generator tests passed with `./mvnw.cmd -q install`
- *Manual:* `manual/schema-generator-cli.md`

### JH-I36 Errors with a family, a message and a cause

Summary: JH-I36 Status: done Blocked By: Desc: The `extends:` of an error in the reader, and the generated exception classes with the two constructors, the safe cause and the `MESSAGE` constant.

- *Covers:* `ES-D16`, `ES-D17`, `JH-D28`
- *Deliverables:*
  - Code: in the reader, `extends:` (a declared error of the same schema, no cycle, `checked` inherited and a mismatch refused, fields of the base first) and the refusal of the error field names `message` and `cause`; in the generator, a class that is not `final` when it is extended and extends its base class, the constructors `(fields)` and `(fields, @Nullable String message, @Nullable Throwable cause)`, the protected constructor that passes them up, `super(message)` followed by `initCause` only for a cause that is not null, and `MESSAGE`; the `throws` clause of a method that lists a base
  - Unit tests: a family of three, the inherited fields and their order, a mismatched `checked`, a cycle, the refused names, a null message that gives the declared one, a cause that is set once, `MESSAGE`, and a method that lists a base and throws a member (`es_d16_*`, `es_d17_*`, `jh_d28_*`)
  - Manual: `manual/contract-schema-mappings.md` gets `extends:`, the message and the Java constructors
- *Done when:*
  - the family of medialy's speech engine errors generates, compiles, and can be caught by its base
- *Implementation Item Dependencies:* `JH-I34`, `JH-I35`
- *Evidence:* `ErrorDecl.extendsName`, the family checks of `SchemaReader.resolveErrors` (a declared base, no cycle, `checked` inherited and a mismatch refused, no repeated field, the field names `message` and `cause`) and `Errors` (`allFields`, the non-final class, the constructors `(fields)` and `(fields, @Nullable String message, @Nullable Throwable cause)`, the protected `(@Nullable Throwable cause, String message, fields)`, `MESSAGE`) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `ErrorFamilyTest` (`es_d16_*`, `es_d17_*`, `jh_d28_*`, with a family of three generated, compiled, caught by its base and a cause set once) and the updated `ErrorsTest` and `NullMarkedTest` passed with `./mvnw.cmd -q install`; the exception classes of `com.diamondq.tengri.shim` in `java/tengri-java-api` regenerated from `Shim.yaml` with `--package-info=never`; the section "Errors with a family, a message and a cause" of `manual/contract-schema-mappings.md`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I37 Overloads with a shared language name

Summary: JH-I37 Status: done Blocked By: Desc: The `as:` of a method in the reader, the overloads of the generated interface, and the `@ContractMethod` annotation of the core API.

- *Covers:* `ES-D19`, `JH-D30`
- *Deliverables:*
  - Code: in the reader, `as:` (the naming rule, a schema name that is another method's `as:` refused, methods that share an `as:` refused unless the types of their parameters differ); in the core API, `@ContractMethod`; in the generator, the method named by its `as:` with `@ContractMethod("<schema name>")`, and the refusal of two overloads with the same erased signature
  - Unit tests: two overloads, a clash of names, the same types, the same erasure (`List<A>` and `List<B>`), a method with no `as:`, and the annotation on every generated method (`es_d19_*`, `jh_d30_*`)
  - Manual: `manual/contract-schema-mappings.md` gets `as:`
- *Done when:*
  - `render(text, voice)` and `render(request)` of medialy's speech engine are two Java overloads with distinct schema names
- *Evidence:* `as:` and `checkOverloads` in `reader/SchemaReader.java`, `MethodDecl.as`, the erasure check and `@ContractMethod` in `parameters/Parameters.java` (in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`), and `ContractMethod` in `java/tengri-java-api`; `OverloadsTest` (`es_d19_*`, `jh_d30_*`, two `render` overloads compiled and read back through the annotation) passed with `./mvnw.cmd -q install`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I38 Enums as capabilities and as map keys

Summary: JH-I38 Status: done Blocked By: Desc: An enum or a list of an enum as a capability type, a map keyed by an enum, and their generated Java types.

- *Covers:* `ES-D21`, `ES-D22`, `JH-D33`
- *Deliverables:*
  - Code: in the capability checker, an enum or a `[enum]` as a type (an enum of the schema), with the check of a descriptor value against the enum names; in the type parser and the type checker, `{Name: T}` with `Name` an enum; in the generator, the enum component and the unmodifiable `List<Enum>` in the typed capabilities record, and `Map<Name, T>`
  - Unit tests: an enum capability and its descriptor value, a name that is not in the enum, a list, a map keyed by an enum, a map key that is not an enum, and a key in a generated record (`es_d21_*`, `es_d22_*`, `jh_d33_*`)
  - Manual: `manual/contract-schema-mappings.md` gets the two forms and the OpenAPI and Protobuf mappings
- *Done when:*
  - medialy's `Repeatability`, `VoiceKind` list and `AttributeKind` map generate and compile
- *Evidence:* `CapabilityType` (`ENUM`, `ENUM_LIST`), `Capabilities` and `descriptor/Descriptor.java` (the check of a name against the enum), `TypeExpr.MapOf` with its key, `TypeParser` and `TypeChecker` (the key is text or an enum), and `JavaGenerator` (`Map<Name, T>`), in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `EnumTypesTest` (`es_d21_*`, `es_d22_*`, `jh_d33_*`, with a schema that has an enum capability, a list of an enum and a map keyed by an enum, generated and compiled) passed with `./mvnw.cmd -q install`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I39 The filter on an enum

Summary: JH-I39 Status: done Blocked By: Desc: `CapabilityFilter` compares an enum by name and, when it has the capability types, `>=` and `<=` are false on an enum.

- *Covers:* `ES-D21`, `JH-D33`
- *Deliverables:*
  - Code: in the core API, the capability types as an optional argument of the filter (the `TYPES` of the typed record), the comparison by name, a list that matches when an element matches, and `>=` and `<=` false on an enum with the types; the finder of a contract gives the types
  - Unit tests: `=` on an enum, `>=` with and without the types, a list, and an unknown name (`es_d21_*`, `jh_d33_*`)
  - Manual: `manual/capability-filter.md` gets the enum rule
- *Done when:*
  - `(repeatability=YES)` selects the instances of medialy's engines that answer so
- *Evidence:* `CapabilityFilter.matches(capabilities, types)` (the enum comparison by name) and `capabilityTypes` of `ShimProvider` (reads `TYPES` of the `<Contract>Capabilities` record beside the contract) in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `EnumFilterTest` (`es_d21_*`, `jh_d33_*`, with the finder of a fake contract that has a typed record) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I38`, `JH-I41`
- *Manual:* `manual/capability-filter.md`

### JH-I40 The any type

Summary: JH-I40 Status: done Blocked By: Desc: The `any` type in the reader, `TengriAny` in the core API, the `Object` of the generated code and the check of an `any` component.

- *Covers:* `ES-D23`, `JH-D32`
- *Deliverables:*
  - Code: in the type parser, `any`, `any?`, `[any]` and `{text: any}` (refused as a capability type and as a map key); in the core API, `TengriAny` (the tag of a Java value, the refusal of any other class, the check of a tag against a value); in the generator, `Object` (`@Nullable Object`, or `Optional<Object>`), and the check of an `any` component in the compact constructor; in the checker of rules, an `any` as the pair `{type, value}`
  - Unit tests: each allowed class and its tag, a class that is refused, a record and an enum of the schema, one that is not, a list tagged `[any]`, a typed tag that is accepted on read, and a rule `v.type == 'int'` (`es_d23_*`, `jh_d32_*`)
  - Manual: `manual/contract-schema-mappings.md` gets `any` and its envelope in OpenAPI and Protobuf
- *Done when:*
  - medialy's `FixedVoice` attributes generate as a map keyed by an enum of lists of `any`
- *Evidence:* `TengriAny` (`tag`, `check`, `checkValue`, `forRule`) in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `TypeExpr.Kind.ANY`, `TypeParser`, `JavaGenerator` (`Object`, the `TENGRI_TYPES` set and the check of an `any` component in the compact constructor), `Parameters` and `Rules` (an `any` is the pair `{type, value}`) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `TengriAnyTest` (`es_d23_*`, `jh_d32_*`) and `AnyTypeTest` (`es_d23_*`, `jh_d32_*`, with `FixedVoice` generated, compiled and run) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I32`, `JH-I34`, `JH-I35`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I41 The capabilities method of an instance

Summary: JH-I41 Status: done Blocked By: Desc: The `instanceCapabilities` flag, the generated `capabilities(described)` method, and `toValues()`, `fromValues()` and `TYPES` of the typed capabilities record.

- *Covers:* `ES-D28`, `JH-D43`
- *Deliverables:*
  - Code: in the reader, `instanceCapabilities: true` (only with capabilities, and the name `capabilities` refused for any other method and for an `as:`); in the generator, the `default` method that returns null or an empty `Optional` with `@ContractMethod("capabilities")`, and in the typed record `toValues()`, the static `fromValues(...)` that raises `TengriInvalidCallException` for a wrong type or an unknown enum name, and `TYPES`
  - Unit tests: the flag, the reserved name, the default answer, a round trip of `toValues` and `fromValues`, a wrong value, and an enum capability (`es_d28_*`, `jh_d43_*`)
  - Manual: `manual/contract-schema-mappings.md` gets the flag and the method
- *Done when:*
  - medialy's speech engine generates with a `capabilities(described)` method that a component can leave alone
- *Evidence:* `Schema.instanceCapabilities`, the key and the reserved name in `SchemaReader`, `Parameters` (the `default` method `capabilities(described)` and the check of the reserved name) and `Capabilities` (`TYPES`, `toValues()` and `fromValues(...)` of the typed record), in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `InstanceCapabilitiesTest` (`es_d28_*`, `jh_d43_*`, with a schema that has an enum, a list of an enum, a bool, an int, text and a list of text, generated and compiled) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I34`, `JH-I35`, `JH-I37`, `JH-I38`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I42 The changes to the shim contract

Summary: JH-I42 Status: done Blocked By: Desc: `parentInstanceId` of `InstanceRef`, the error `NotRestartable`, and the rule of `CapabilityValue`, in `tengri-schemas`.

- *Covers:* `ES-D24`, `EO-D35`
- *Deliverables:*
  - Code: in `Shim.yaml`, the optional `parentInstanceId` of `InstanceRef`, the declared error `NotRestartable` (with the `instanceId`) listed by `restart` and `reconfigure`, and the rule `exactlyOne` of `CapabilityValue` (`ES-D24`); the generated types of the module
  - Unit tests: the generator reads the changed schema, and a `CapabilityValue` with two fields set or with none raises the invalid-call error (`es_d24_*`, `eo_d35_*`)
  - Manual: none: the shim contract is described in the design
- *Done when:*
  - the build of `tengri-schemas` passes with the three changes
- *Evidence:* `parentInstanceId`, `NotRestartable` and the rule `exactlyOne` in `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml`; `ShimChangesTest` (`es_d24_*`, `eo_d35_*`, with the schema generated, compiled and a `CapabilityValue` made with one, two and no field set) and `FirstVersionProofTest` passed with `./mvnw.cmd -q install`; the shim section of `manual/contract-schema-mappings.md` names the new field and error, as `FirstVersionProofTest` requires. The generated types committed in `java/tengri-java-api` (`com.diamondq.tengri.shim`) are not regenerated here: that changes the constructor of `InstanceRef` for the core API and the shims, which `JH-I44` does.
- *Known gaps:*
  - `NotRestartable` is a checked error, which `EO-D27` said and `EO-D45` has since superseded [accepted: the schema was built as `EO-D45` decides]
- *Implementation Item Dependencies:* `JH-I32`
- *Manual:* none: the shim contract has no manual page

### JH-I43 The finder checks the filter again and gives the filter its types

Summary: JH-I43 Status: done Blocked By: Desc: After a start, `acquire` of the finder applies the filter to the values of the new instance and goes on to the next candidate when they do not match.

- *Covers:* `EO-D23`, `EO-D24`
- *Deliverables:*
  - Code: in the host, the candidates taken once and each tried at most once, the check after a start, the stop of an instance that does not match, and the capability values of an instance with the `componentId` added after an answer (`EO-D23` point 3); the finder of a contract passes its capability types to the filter
  - Unit tests: a start that matches, one that does not and the next candidate, every candidate failing (none, and no more starts than candidates), a descriptor that matches and an answer that does not, and `componentId` after an answer (`eo_d23_*`, `eo_d24_*`)
  - Manual: none: a host API
- *Done when:*
  - `acquire` with `ALWAYS` never returns an instance whose own values do not match, and never starts a candidate twice
- *Evidence:* `candidates` and `start` of `ShimProvider`, and `plain` (adds `componentId` last), in `java/tengri-java-api/src/main/java/com/diamondq/tengri/Tengri.java`; `ProviderRecheckTest` (`eo_d23_*`, `eo_d24_*`) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I39`, `JH-I41`
- *Manual:* none: a host API

### JH-I44 A method that returns an instance, in the host

Summary: JH-I44 Status: done Blocked By: Desc: The `instance(Name)` type, the generated return of the contract, `@ReturnsInstance`, `Tengri.instanceOf`, the proxy of the core API, the child instances, and the stop of children.

- *Covers:* `ES-D20`, `EO-D35`, `EO-D26`, `JH-D31`
- *Deliverables:*
  - Code: in the type parser, `instance(Name)` and `instance(Name)?` as a method result only, with `Name` the contract of the schema; in the generator, the contract as the result type (`Optional<Contract>` with `optional`) and `@ReturnsInstance` on the contract; in the core API, `Tengri.instanceOf(Object)`, the proxy that the in-JVM shims put around the instance, the children (their `ComponentRef`, the values that start as their parent's, `parentInstanceId`), `running()` that lists them, `find` and `acquire` that skip them, the stop of children before their parent and at close, and `NotRestartable` for `restart` and `reconfigure` of a child
  - Unit tests: a component that returns another, one that returns itself, one that returns an instance it got from the finder, the child ids, the private child, the stop with the parent, a call after the stop, and `NotRestartable` (`es_d20_*`, `eo_d35_*`, `eo_d26_*`, `jh_d31_*`)
  - Manual: `manual/embedded-components.md` and `manual/jar-components.md` get the components that return instances, after the two shim items
- *Done when:*
  - a medialy-style `withModel` returns a stoppable child that `find` does not list
- *Evidence:* `TypeExpr.Instance`, `TypeParser`, `TypeChecker` (a component only as the result of a method, and only of the contract of the schema), `JavaGenerator` and `Parameters` (the contract as the result, and `@ReturnsInstance`) in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `ReturnsInstance`, `TengriProxy`, `InstanceChildren` and `Tengri.instanceOf`, `Tengri.knownInstance`, the stop of children in `Tengri.stop`, the skip of children in the finder and the `NotRestartable` of `Tengri.reconfigure` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; the generated types of `com.diamondq.tengri.shim` regenerated from `Shim.yaml` (`parentInstanceId` of `InstanceRef`, `NotRestartableException`, the rule of `CapabilityValue`, `@ContractMethod`), with the call sites of `new InstanceRef(` updated in the shims and the tests; `ComponentReturnTest` (`es_d20_*`, `jh_d31_*`, with `Medialy` generated, compiled and checked for both styles) and `ComponentReturnHostTest` (`jh_d31_*`, `eo_d35_*`, `eo_d26_*`, with a fake in-JVM shim built on `InstanceChildren`) passed with `./mvnw.cmd -q install`. The section "A method that returns an instance" of `manual/contract-schema-mappings.md` describes the type and what the host does; `manual/embedded-components.md` and `manual/jar-components.md` get their sections from `JE-I4` and `JT-I4`, as the deliverable says, after the two shim items.
- *Implementation Item Dependencies:* `JH-I34`, `JH-I37`, `JH-I41`, `JH-I42`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I45 The close of the host

Summary: JH-I45 Status: done Blocked By: Desc: `Tengri` implements `AutoCloseable` and stops everything when it closes, and the public `knownInstance` and the gone-instance error are stated.

- *Covers:* `JH-D34`
- *Deliverables:*
  - Code: `Tengri implements AutoCloseable`; `close()` stops every running instance of every shim, children before their parent, collects the failures into one `TengriException` with the others suppressed, then closes each shim that is `AutoCloseable`, and does nothing on a second call; `knownInstance` stays public and documented; a call on a stopped instance raises `IllegalStateException`
  - Unit tests: close stops a parent with its children, a failing stop does not prevent the others and is raised at the end, the shims are closed, a second close does nothing, and a call on a stopped instance raises `IllegalStateException` (`jh_d34_*`)
  - Manual: the close of the host, in `manual/contract-schema-mappings.md` in the section "A method that returns an instance"
- *Done when:*
  - a host with a component that returned a child is closed and both instances are stopped
- *Evidence:* `Tengri.close()` (with `implements AutoCloseable`) and the javadoc of the public `Tengri.knownInstance` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/Tengri.java`; `TengriCloseTest` (`jh_d34_*`: close stops a parent with its children, children first; a failing stop does not prevent the others and is raised at the end with the others suppressed; the shim is closed; a second close does nothing; a call on a stopped instance raises `IllegalStateException`) passed with `./mvnw.cmd -q install`. The section "A method that returns an instance" of `manual/contract-schema-mappings.md` describes the close of the host.
- *Implementation Item Dependencies:* `JH-I44`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I46 The tag check of an any in errors, calls and nested records

Summary: JH-I46 Status: done Blocked By: Desc: A generated error checks its `any` fields, the core API gives the shims the tag check of the `any` parameters and results of a call, and a nested record shows its `any` fields as pairs in the rules of the outer record.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in the generator, the constructor of a generated error class calls `TengriAny.checkValue` for each `any` field (no rules); the rules of a record that has a nested record with `any` fields get those fields as the pair `{type, value}` (`JH-D25` point 4); in the core API, a check that a shim runs on the arguments and the result of a call, from the declared types of the method, for an `any`, a list, a map, a record and an optional
  - Unit tests: an error with a bad `any` value raises the invalid-call error, and one with a good value is made; the rules of an outer record see the nested record's `any` as a pair; the call check refuses a bad `any` argument and result, also inside a list, a map, a record and an optional (`jh_d35_*`)
  - Manual: `manual/contract-schema-mappings.md`, the section on `any`
- *Done when:*
  - an error and a call with a value that is not an allowed type raise the invalid-call error
- *Implementation Item Dependencies:* `JH-I40`
- *Evidence:* `AnyCallCheck` (`arguments` and `result`, from the declared types of the Java method) and the pair of a nested record's `any` in `RecordRules.toCel`, in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; the `TengriAny.checkValue` call in the constructor of a generated error in `Errors` of the generator; `AnyCallCheckTest` (`jh_d35_*`, 4 tests) and `AnyTagCheckTest` (`jh_d35_*`, 3 tests: an error and an error that extends one, the nested record in the rules) passed with `./mvnw.cmd -q install`. The section "The any type" of `manual/contract-schema-mappings.md` describes them.
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I47 The finder describes one candidate at a time

Summary: JH-I47 Status: done Blocked By: Desc: `acquire` of the finder takes the components of each shim once and describes them one at a time, stopping at the first started match.

- *Covers:* `EO-D29`
- *Deliverables:*
  - Code: in `Tengri.java`, `candidates` and `start` of the finder take the components of the contract from each shim once and describe each only when it is reached, in the order of the shims; a component whose descriptor values do not match is skipped, and the call ends at the first instance that matches
  - Unit tests: a first component that matches is started and the components after it are never described, a component that does not match is skipped, every component is tried at most once, a start that does not match goes on to the next component, and a component that cannot be described fails the call (`eo_d29_*`; the tests of `JH-I43` stay)
  - Manual: none: a host API
- *Done when:*
  - `acquire` with `ALWAYS` over two components whose first matches calls `describe` once
- *Implementation Item Dependencies:* `JH-I43`
- *Evidence:* `candidates` (the components of the contract, not described) and `start` (describes one candidate when it is reached) of the finder in `java/tengri-java-api/src/main/java/com/diamondq/tengri/Tengri.java`; `ProviderDescribeOneTest` (`eo_d29_*`, 6 tests) passed with `./mvnw.cmd -q install`, and the tests of `JH-I43` stay.
- *Manual:* none: a host API

### JH-I48 The capabilities helper of the core API

Summary: JH-I48 Status: done Blocked By: Desc: One helper in the core API asks an instance for the capabilities of its instance, in place of the copies in the shims.

- *Covers:* `JH-D36`
- *Deliverables:*
  - Code: in `tengri-java-core`, a public helper that finds the `capabilities` method taking the typed record (`JH-D43`), passes the values, and returns the values of the instance, with `ComponentFailed` for a failed or impossible call; the routine moved from `EmbeddedShim` with no change of behaviour
  - Unit tests: a component with no `capabilities` method gives the passed values, one that answers gives its values, an `Optional` answer, an answer of null, a method that throws, and a record that does not fit (`jh_d43_*`)
  - Manual: none: a host API
- *Done when:*
  - the helper gives the same answers as the routine of the embedded shim for the tests of `JE-I3`
- *Evidence:* `ComponentCapabilities.ask` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/ComponentCapabilities.java`, the routine of `EmbeddedShim` moved with no change of behaviour (the shims still hold their own copies until `JE-I7`, `JT-I7` and `JP-I12`); `ComponentCapabilitiesTest` (`jh_d43_*`: no method gives the passed values, an answer gives its values, an `Optional` answer, an empty `Optional` and a null answer give the passed values, a throwing method and a record that does not fit are `ComponentFailed`) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I43`
- *Manual:* none: a host API

### JH-I49 Rules and optional values in the capabilities of the schema

Summary: JH-I49 Status: done Blocked By: Desc: The schema reader and the Java generator read `capabilityRules:` and an optional capability type, and the typed capabilities record enforces the rules.

- *Covers:* `ES-D25`, `ES-D26`
- *Deliverables:*
  - Code: in `tengri-java-schema-generator`, the key `capabilityRules:` (refused without `capabilities:`), the type check of each expression against the capability types with `has(name)` for an optional one (the checker of `ES-D15`), the optional capability type (`int?`, `text?`, `bool?`, an enum with `?`; a list with `?` refused), and in the generated `<Contract>Capabilities` an absent component for an optional capability and a check of the rules in the record, which raises the invalid-call error naming the rule
  - Unit tests: a rule on two capabilities, a rule with `has(name)`, an unknown name, a result that is not boolean, the key with no capabilities, an optional capability of each type, an optional list refused, an absent value in `fromValues`, a missing value that is not optional, and a broken rule in the constructor and in `fromValues` (`es_d25_*`, `es_d26_*`)
  - Manual: `manual/contract-schema-mappings.md`, the capability row and a section for `capabilityRules` and the optional type
- *Done when:*
  - a schema with a rule and an optional capability generates a typed record that refuses a value set that breaks the rule and accepts an absent optional value
- *Evidence:* `Schema.capabilityRules` and the key `capabilityRules:` in `SchemaReader` (refused without capabilities), the type check of each expression in `Rules` (a nullable CEL value for an optional capability, `has(name)`), the optional type in `CapabilityType` (`?`, a list refused) and `Capabilities` (a nullable component, or an `Optional` with `--optional=optional`; an absent value left out of `toValues()` and read as absent by `fromValues`; `TENGRI_RULES` checked in the compact constructor, which names the rule in `TengriInvalidCallException`), and `Descriptor` (an optional capability may be left out; a rule is checked), in `java/tengri-java-schema-generator/src/main/java/com/diamondq/tengri/schema/generator/`; `CapabilityRulesTest` (`es_d25_*`, `es_d26_*`, 19 tests, generating and compiling a schema with a rule on two capabilities, a rule with `has`, and an optional `bool`, `int`, `text` and enum) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I41`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I50 The filter on an absent capability and the presence test

Summary: JH-I50 Status: done Blocked By: Desc: `CapabilityFilter` is false for a comparison on an absent capability and reads the presence test `(name=*)`.

- *Covers:* `ES-D26`
- *Deliverables:*
  - Code: in `CapabilityFilter` of the core API, the parser of `(name=*)` as a presence test and `\*` as a literal, and the evaluator that is false for a comparison on a capability that has no value, and true for `!` of it; the presence test is true when the map has a value for the name and false when it has none
  - Unit tests: a comparison on an absent value of each type, `!` of it, the presence test with and without a value, `\*` in a value, and a `*` inside a value that is no wildcard (`es_d26_*`)
  - Manual: `manual/capability-filter.md`, the absent value and the presence test
- *Done when:*
  - a filter selects the instances that have an optional capability and those that do not
- *Evidence:* `CapabilityFilter` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`: a `Presence` filter for `(name=*)` (a value that is exactly one unescaped `*` with `=`; true when the map has a value for the name), any other `*` and `\*` a literal, a comparison on a name with no value false (so `!` of it is true), and `isEnum` reading a `TYPES` entry such as `text?` without its `?`; `OptionalCapabilityFilterTest` (`es_d26_*`, 8 tests) passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I14`
- *Manual:* `manual/capability-filter.md`

### JH-I51 Rules are checked where the shims read capabilities

Summary: JH-I51 Status: done Blocked By: Desc: A descriptor that breaks a capability rule is not offered, and an answer of an instance that breaks one fails the call, in the helper and in the four shims.

- *Covers:* `ES-D25`, `ES-D26`
- *Deliverables:*
  - Code: the readers of the descriptor in the core API and the shims build the typed record, so a broken rule skips the component from `discover` and `describe` with the reason logged and names the rule; `ComponentCapabilities.ask` turns a broken rule in an answer into `ComponentFailed` (`EO-D30`); the values of an optional capability that an answer leaves out are left out of `InstanceRef.capabilities`
  - Unit tests: for the embedded, Tengri JAR, HTTP and process shims, a descriptor that breaks a rule, an answer that breaks a rule at `start`, `restart` and `reconfigure`, an absent optional value in an answer, and the filter on an instance without it (`es_d25_*`, `es_d26_*`)
  - Manual: none beyond `JH-I49` and `JH-I50`
- *Done when:*
  - the four shims treat a broken capability rule as `ES-D25` point 3 says
- *Evidence:* `ComponentCapabilities.check` (makes the typed record of the contract from the descriptor values, so that its rules are checked; the record is found as the parameter of `capabilities`, as the class `<Contract>Capabilities`, or nested) and `ComponentCapabilities.ask` (a value set or an answer that breaks a rule is `ComponentFailedException`, `EO-D30`) in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `EmbeddedComponent.componentContract` (new component, `of(...)` sets it) with the check in `EmbeddedShim.register`; the check in `JarShim.check`, and in `read` of `HttpShim` and `ProcessShim` (a descriptor that breaks a rule is skipped with the reason logged); `EmbeddedShimRulesTest`, `JarShimRulesTest`, `HttpShimRulesTest` and `ProcessShimRulesTest` (`es_d25_*`, `es_d26_*`: a descriptor that breaks a rule, an answer that breaks one at `start`, `restart` and `reconfigure` with the old values kept, an absent optional value in an answer, and the filter on an instance without it) passed with `./mvnw.cmd -q install`
- *Known gaps:*
  - ES-D25 and ES-D6 do not say what a descriptor that leaves out a capability that is not optional does: one with some but not all of them is skipped, because a missing value fails the typed record, and one with no capabilities at all is not checked, because existing HTTP tests use such descriptors [accepted: the user chose to keep it as built]
- *Implementation Item Dependencies:* `JH-I48`, `JH-I49`, `JH-I50`
- *Manual:* none: covered by the pages of `JH-I49` and `JH-I50`

### JH-I52 Split the core into tengri-java-api and tengri-java-impl

Summary: JH-I52 Status: done Blocked By: Desc: `tengri-java-core` becomes `tengri-java-api` and `tengri-java-impl`, the shims, the schema generator and the test support depend on the API, and every present test passes in the impl.

- *Covers:* `JH-D37`
- *Deliverables:*
  - Code: the modules `tengri-java-api` and `tengri-java-impl` in the reactor, the poms and the bom, the classes of `JH-D37` point 1 in the API and the rest, with all present tests, in the impl; `tengri-java-core` removed; the dependencies of the shims, the schema generator and the test support changed to the API
  - Unit tests: all present tests pass in the impl as before; no change of behaviour (`jh_d37_*` for the module layout)
  - Manual: none; `CLAUDE.md` and the pages that name `tengri-java-core` are corrected
- *Done when:*
  - `./mvnw.cmd -q install` passes and no module but the impl depends on the implementation
- *Evidence:* the modules `java/tengri-java-api` (the former `tengri-java-core` main sources, its `pom.xml` and marker files, with the `Tengri` class still in it, because `TengriAware` and `InstanceChildren` name the type; `JH-I53` makes it a contract and moves its implementation) and `java/tengri-java-impl` (the tests of the core, the marker files `junit5` and `type-java-21`); the shims, the schema generator, the test support and `tengri-bom` depend on `tengri-java-api`, and the bom and the root POM list both modules; `ApiDependencyTest` in the API (`jh_d37_*`: no shim and no implementation in the POM or on the class path, no shim class visible; it replaces `CoreApiDependencyTest`); `TengriHostApiTest` reads the API sources through the sibling API folder; `CLAUDE.md` and `manual/embedded-components.md` name the new modules; every present test passed in the impl with `./mvnw.cmd -q install`
- *Manual:* none: no manual page describes the module layout, and `CLAUDE.md` is corrected in the item

### JH-I53 Tengri is a contract found by a ServiceLoader

Summary: JH-I53 Status: done Blocked By: Desc: `Tengri.builder()` loads a `TengriFactory` with a `ServiceLoader`, and fails with a `TengriException` when there is none or more than one.

- *Covers:* `JH-D37`, `JH-D38`, `JH-D39`
- *Deliverables:*
  - Code: `Tengri` as a contract, `TengriFactory` in the API, the implementation and its `META-INF/services` entry in the impl, the removal of the class-name lookup of the two shims from the API
  - Unit tests: the factory is found, each `build()` makes a new object, no factory and two factories each throw a `TengriException` that names the module or both factories (`jh_d37_*`)
  - Manual: none
- *Done when:*
  - a host compiles against the API and runs with the impl on its class path
- *Evidence:* `Tengri` (contract with nested `Builder`, static `builder()` and `requireMethod`), `TengriFactory` and the package-private `TengriFactories` (context loader, then API loader, `JH-D39`; no factory or two factories is a `TengriException` that names the module or both factories) in `java/tengri-java-api`; `TengriImpl` (the former `Tengri` class, which still loads the two shims by class name), `TengriFactoryImpl` and its `META-INF/services` entry in `java/tengri-java-impl`; `TengriFactoryTest` (`jh_d37_*`, `jh_d39_*`: factory found, new object per `build()`, none, two, unmakeable, both loaders) and the present tests passed with `./mvnw.cmd -q clean install`; the shim POMs have the impl in test scope (`JH-D38`)
- *Implementation Item Dependencies:* `JH-I52`
- *Manual:* none: no host page exists yet, and the choice of the implementation is written with the test support page of `P-C18`

### JH-I54 The API module checks its own dependencies

Summary: JH-I54 Status: done Blocked By: Desc: `CoreApiDependencyTest` checks that the API module declares no dependency on a shim or on the implementation and has none on its class path.

- *Covers:* `JH-D37`
- *Deliverables:*
  - Code: `CoreApiDependencyTest` (`jh_d37_*`) moved to the API module and checking the implementation as well as the shims; a check that the shims, the schema generator and the test support do not depend on the impl
  - Unit tests: the test itself (`jh_d37_*`)
  - Manual: none
- *Done when:*
  - the build fails if a module breaks `JH-D37` points 1 and 5
- *Evidence:* `ApiDependencyTest` in `java/tengri-java-api` (`jh_d37_*`): the API POM and class path name no shim and no implementation, and `jh_d37_shims_schema_generator_and_test_support_depend_on_the_api_only` reads the POMs of the four shims, the schema generator and the test support and fails for any dependency on `tengri-java-impl` that is not in the test scope of a shim (`JH-D38`); passed with `./mvnw.cmd -q clean install`
- *Implementation Item Dependencies:* `JH-I52`
- *Manual:* none

### JH-I55 The typed finder stops and reconfigures

Summary: JH-I55 Status: done Blocked By: Desc: `stop` and `reconfigure` move from `Tengri` to `ComponentFinder<T>`, which also gets `instanceOf`, and `requireMethod` is deleted.

- *Covers:* `JH-D40`
- *Deliverables:*
  - Code: `stop(InstanceEntry<T>)`, `reconfigure(InstanceEntry<T>, ComponentConfig)` and `instanceOf(Object)` on `ComponentFinder<T>` and its implementation, with the contract check; `stop`, `reconfigure` and `requireMethod` removed from `Tengri`; `HttpShim` and the callers in the tests of the shims and of the implementation changed to the finder
  - Unit tests: `jh_d40_*` (the typed `stop` and `reconfigure`, an instance of another contract and a null raise `TengriInvalidCallException`, a child is found by `instanceOf` and stopped); the present tests pass with the new calls
  - Manual: `manual/embedded-components.md` and `manual/jar-components.md` use `finder.stop` and `finder.instanceOf`
- *Done when:*
  - `./mvnw.cmd -q install` passes and `Tengri` has no `stop`, `reconfigure` or `requireMethod`
- *Evidence:* `ComponentFinder<T>` has `stop(InstanceEntry<T>)`, `reconfigure(InstanceEntry<T>, ComponentConfig)` and `instanceOf(Object)` (it replaces `stop(InstanceRef)`), implemented by the finder of `TengriImpl` with a contract check that raises `TengriInvalidCallException` for a null or another contract; `Tengri` has no `stop`, `reconfigure` or `requireMethod` (`TengriImpl` keeps them as private helpers); `HttpShim` and the tests of the shims and of the implementation call the finder; `TengriHostApiTest` and `ComponentReturnHostTest` (`jh_d40_*`: typed stop and reconfigure, another contract and null, `instanceOf`, a child found and stopped); the manual pages use `finder.stop` and `finder.instanceOf`; passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JH-I53`
- *Manual:* `manual/embedded-components.md`, `manual/jar-components.md`

### JH-I56 The stable proxy and the in-place reconfigure in the core API

Summary: JH-I56 Status: done Blocked By: Desc: The core API gets the stable proxy for every contract with a swappable target, its three states and the wait, and `TengriReconfigurable`.

- *Covers:* `JH-D41`, `JH-D42`
- *Deliverables:*
  - Code: in `TengriProxy` and `InstanceChildren.wrap`, the proxy for every contract, a volatile target that a handle swaps, the three states, the wait with the limit (5 seconds, set by the host) and the drain of running calls before the old object is released; `unwrap`, the self-return test of `InstanceChildren.wrap` and `TengriImpl.knownInstance` read the current target; `TengriReconfigurable`
  - Unit tests: `jh_d41_*` (a proxy for an unmarked contract, the same object after a swap, a running call finishes on the old object, a call during a swap waits and then runs on the new one, a call after the limit and on a stopped proxy raises `IllegalStateException`, a component that returns itself after a swap is not made a child) and `jh_d42_*` for `TengriReconfigurable`
  - Manual: the section "A component that returns instances" and a new section on `TengriReconfigurable` in `manual/embedded-components.md` and `manual/jar-components.md`; `manual/contract-schema-mappings.md` (the unmarked contract no longer gets the real object)
- *Done when:*
  - `./mvnw.cmd -q install` passes in the API module and the implementation
- *Evidence:* `TengriProxyTest` in `java/tengri-java-api` (`jh_d41_*`, `jh_d42_*`): the proxy of an unmarked contract, the same object after a swap, a running call that finishes on the old object, a call that waits and runs on the new one, `IllegalStateException` after the limit, on a stopped proxy and with no object, a self-return after a swap that makes no child, and `TengriReconfigurable` found behind the proxy; `ComponentReturnHostTest.jh_d41_*` in the implementation; `./mvnw.cmd -q install` passed for the whole reactor. The four shims keep the real object for a contract with nothing to hand over or to check until `JT-I8` and `JE-I8`
- *Implementation Item Dependencies:* `JH-I44`
- *Manual:* `manual/embedded-components.md`, `manual/jar-components.md`, `manual/contract-schema-mappings.md`

### JH-I57 The rename script and the design files

Summary: JH-I57 Status: done Blocked By: Desc: A script and a mapping file read the old and new names of `P-C27`, show a dry run, and can rename the words in the design, the manual, the schema YAML and the README, which the user commits with the approval bypass.

- *Covers:* `EO-D32`
- *Deliverables:*
  - Code: a script in `scripts/` and its mapping file (the names of `P-C27`, phrase by phrase, longest first, with the article fixed), with a dry run that prints the diff and lists every word that no row covers, and replaces nothing outside the rows; the file names of the design and the manual that carry the old words (`manual/embedded-components.md`, `manual/jar-components.md`) are renamed with `git mv`; the dry run also lists the titles that grow past 80 characters
  - Unit tests: `scripts/test_rename_vocabulary.py` (`eo_d32_*`): the plural and the capital letter, the longest phrase, the article, a phrase wrapped over two lines, the names, the returned plugin, an open row that is never applied, a kept record and a kept item, the exceptions of a row, and the file names
- *Done when:*
  - `python scripts/test_rename_vocabulary.py` passes
  - the user has reviewed the dry run and decided every row of the mapping file that is `open` and every word that it lists as covered by no row
  - the replace itself is run by the user, not by an agent, together with `JH-I59` (see `JH-I59`), because the design names the files that `JH-I58` and `JH-I59` rename
- *Evidence:* `scripts/rename_vocabulary.py`, `scripts/rename-mapping.toml` (every row `agreed` or `derived`, none open) and `scripts/test_rename_vocabulary.py` (`eo_d32_*`, 16 tests, `python scripts/test_rename_vocabulary.py` passes); the dry run changes 53 files and renames 17, and lists no word with "plugin" that a row leaves; on a copy of the tree with `--write` applied, `dq-design build --strict` reports only the missing paths of the files that `JH-I58` and `JH-I59` rename and the title of `JE-D4` (85 characters); the user accepted the dry run on 2026-12-29
- *Manual:* `manual/vocabulary.md`

### JH-I58 The schema, the generator and the generated Java

Summary: JH-I58 Status: done Blocked By: Desc: The schema YAML, the module `tengri-schemas` and the schema generator use the new names and the schema language of `ES-D27`, and the three annotations of the core API are renamed so that the generated code compiles.

- *Covers:* `EO-D32`, `ES-D27`
- *Deliverables:*
  - Code: `PluginShim.yaml` becomes `Shim.yaml` and `Configuration.yaml` becomes `ConfigSource.yaml`, with the names inside them (`contract:`, `ComponentRef`, `InstanceRef`, `componentId`, `instance(Name)`); the module `tengri-interfaces` becomes `tengri-schemas` (the POMs, the BOM, the release workflow, the test package); the generator reads `contract:` and the descriptor keys `component:` and `contract:`, reads `instance(Name)`, and writes `@Contract`, `@ContractMethod` and `@ReturnsInstance`; the three annotation types are renamed in the core API and at every use, so that the generated code compiles; the schema generator renames its own types (`TypeExpr.Instance`) and its tests
  - Unit tests: `SchemaLanguageTest` (`es_d27_*`): `contract:` and the refusal of `interface:`, the descriptor keys and the refusal of the old ones, `instance(Name)` and the refusal of `plugin(Name)`; the generator tests read the renamed schemas from the class path
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Evidence:* `./mvnw.cmd -q install` passed for the whole reactor (exit 0); `SchemaLanguageTest` in `java/tengri-java-schema-generator` (`es_d27_*`, 6 tests); `SchemasModuleTest` in `tengri-schemas` reads `Shim`, `ConfigSource` and `Service`; the generated sources in the core API (`PluginShim.java` and the others) are not made again here, because their users in the implementation and the shims change in `JH-I59`; the manual page `manual/contract-schema-mappings.md` has the new words in its text and keeps its file name until the replace of `JH-I57` renames it
- *Implementation Item Dependencies:* `JH-I57`
- *Manual:* none: the manual pages are renamed by `JH-I57`

### JH-I59 The API, the implementation, the shims and the tests

Summary: JH-I59 Status: done Blocked By: Desc: The API, the implementation, the four shims and the tests use the new names, with `git mv` for each renamed file and no alias.

- *Covers:* `EO-D32`
- *Deliverables:*
  - Code: every type, method, annotation, package, file, comment and manifest header of `P-C27` in the API, the implementation, the embedded, Tengri JAR, HTTP and process shims and the test support, as `Component*`, `Instance*`, `Contract`, `Shim`, `ConfigSource` and `ComponentFinder`; `Tengri.provider` becomes `finder` and `get` becomes `acquire`; `criteria` becomes `filter`; the generated sources of the core API are made again from the renamed schemas (`Shim`, `ConfigSource` and their records); the manifest header names of the Tengri JAR shim follow the table of `P-C27` (`Tengri-Components`, `Tengri-Component-<id>-…`, `-ContractId`); the test `FirstVersionProofTest` names the renamed manual page `manual/contract-schema-mappings.md`
  - Unit tests: the existing tests, renamed with their types, pass unchanged in what they check
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
  - no old name of `P-C27` is left in the code, in a comment or in a test
  - the user has run `python scripts/rename_vocabulary.py --write` (`JH-I57`) in the same commit, so that the design names files that exist, and `dq-design build --strict` passes with the approval bypass set by the user
- *Evidence:* `./mvnw.cmd -q install` passes for the whole reactor (exit 0, the tests of the API, the implementation, the four shims, the generator and the schema module); the Java tree is renamed with `python scripts/rename_vocabulary.py --groups code --write`, with `git mv` for the 60 files whose names held the old words; the three components of the record of the pair were renamed with the compiler (`TengriInstance` is `InstanceEntry<T>(InstanceRef ref, T instance)`, and `get` is `acquire`); the generated sources of the core API (`shim` and `configuration`) equal what the generator writes from `Shim.yaml` and `ConfigSource.yaml` (only the hand-written `package-info.java` differs); the manifest headers are `Tengri-Components`, `Tengri-Component-<id>-…` and `-ContractId`; no old name is left in `java/` but the reserved words of other languages (`ReservedWords`) and the test of the refused old keys (`SchemaLanguageTest`); the four manual pages are renamed and their text is rewritten (`manual/*.md`, because tests read them), and the paths in the design that name a renamed file are corrected in the implementation files; what is left is the replace of `JH-I57` on the design, the README and CLAUDE.md, which the user commits with the approval bypass
- *Implementation Item Dependencies:* `JH-I58`
- *Manual:* none: the manual pages are renamed by `JH-I57`

### JH-I60 The schema has no report of capabilities

Summary: JH-I60 Status: done Blocked By: Desc: The schema reader refuses `instanceCapabilities`, and the generator writes no `capabilities` method, and keeps the typed record of the capabilities.

- *Covers:* `ES-D28`, `JH-D43`
- *Deliverables:*
  - Code: the reader of the schema generator refuses the key `instanceCapabilities` as an unknown key, with no alias; the generator no longer writes the method `capabilities(<Contract>Capabilities)` with its `@ContractMethod("capabilities")`; the record `<Contract>Capabilities` (`toValues`, `fromValues`, `TYPES`, the enum mapping and the rules) is written as before for every contract that declares capabilities; the generated sources of the core API are made again; every schema and test fixture that has the key is changed
  - Unit tests: the refusal of `instanceCapabilities`, a contract with capabilities that has the record and no method (`es_d28_*`, `jh_d43_*`)
  - Manual: `manual/contract-schema-mappings.md` loses the key and the method, and says that the record stays
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
  - no schema, fixture or page names `instanceCapabilities` but the test of its refusal
- *Evidence:* `./mvnw.cmd -q install` passed for the whole reactor (exit 0); `InstanceCapabilitiesTest` in `java/tengri-java-schema-generator` (`es_d28_*`, `jh_d43_*`) checks the refusal of the key as an unknown key, that the name `capabilities` is no longer reserved for a method, and that a contract with capabilities has the record (`toValues`, `fromValues`, `TYPES`, the enum mapping and the rules) and no method; no schema (YAML) had the key, and the four shim test fixtures `CapApi`, `HandleApi` and `RuleApi` no longer name it in their comments (their hand-written `capabilities` method stays until `JH-I61`, `JE-I9` and `JT-I9`); the generated sources of the core API are made at each build and have no `capabilities` method; the pages of the shims still name the key and are changed by `JE-I9` and `JT-I9`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I61 The core API has the interface that reports capabilities

Summary: JH-I61 Status: done Blocked By: Desc: The core API gets `TengriCapabilityReporter<C>`, and the helper that asks an instance uses it in place of the search for a method.

- *Covers:* `EO-D33`, `JH-D43`, `JH-D44`
- *Deliverables:*
  - Code: the interface `TengriCapabilityReporter<C>` with `C reported(C described) throws Exception` beside `TengriReconfigurable`; `ComponentCapabilities.ask` checks `instanceof TengriCapabilityReporter`, finds the record class from the contract (the class named `<Contract>Capabilities`, as `typedRecord` already does as a fallback), builds `C` with `fromValues`, calls `reported` and converts the answer with `toValues`, and no longer searches for a method `capabilities`; `ComponentCapabilities.check` drops its search for that method too; a null answer leaves the described values and a failure is `ComponentFailed`
  - Unit tests: an object with the interface that answers, one that answers null, one that throws, one with no interface, one with both interfaces, and a rule broken by the answer (`eo_d33_*`, `jh_d43_*`, `eo_d30_*`); the existing tests of `ComponentCapabilities` change from the method to the interface
  - Manual: none: the pages of the shims are changed by `JE-I9` and `JT-I9`
- *Done when:*
  - nothing in the API or the implementation looks for a method named `capabilities`
  - the tests of the API and of `tengri-java-impl` pass (`JH-D44` point 1); the tests of the jar, embedded and HTTP shims that still use a method `capabilities` fail until `JT-I9`, `JE-I9`, `JP-I17` and `JX-I17` change them (`JH-D44` point 2), and the Evidence lists each of them
- *Evidence:* the API and `tengri-java-impl` have no search for a method `capabilities`; `ComponentCapabilitiesTest` (`eo_d33_*`, `jh_d43_*`, `eo_d30_*`) passes. Baseline before the item: `./mvnw.cmd -q install` passed for the whole reactor, with the jar shim at 66 tests, the embedded shim at 71, the HTTP shim at 191 and the process shim at 259 (2 skipped before the item), none failing. After the item, `./mvnw.cmd -q install -fae -Dmaven.test.failure.ignore=true` fails 38 tests and no other test, in no other module and with no compile error, and the process shim has none failing. Each failing test uses a fixture (`CapApi`, `HandleApi` or `RuleApi`) whose contract still defines the method `capabilities` that the helper no longer asks, and is expected (`JH-D44` point 2); the item that changes it is named:
  - `tengri-java-shim-embedded`, `EmbeddedShimCapabilitiesTest`, fixed by `JE-I9`: `eo_d23_a_restart_with_no_answer_goes_back_to_the_described_values`, `eo_d23_an_answer_replaces_the_values_before_start_returns`, `eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again`, `je_d4_a_failing_capabilities_call_fails_start_and_keeps_no_instance`, `je_d4_find_sees_the_answer_of_the_instance`
  - `tengri-java-shim-embedded`, `EmbeddedShimChildrenTest`, fixed by `JE-I9`: `eo_d35_a_child_starts_with_the_values_of_its_parent_and_its_own_answer_replaces_them`, `eo_d35_a_failed_capabilities_call_on_restart_leaves_the_children_running`
  - `tengri-java-shim-embedded`, `EmbeddedShimRulesTest`, fixed by `JE-I9`: `es_d25_an_answer_that_breaks_a_rule_fails_a_restart_and_keeps_the_old_values`, `es_d25_an_answer_that_breaks_a_rule_fails_restart_and_reconfigure_and_keeps_the_old_values`, `es_d25_an_answer_that_breaks_a_rule_fails_start`, `es_d26_an_absent_optional_value_in_an_answer_is_left_out_and_the_filter_is_false_on_it`, `es_d26_the_filter_is_false_on_an_instance_without_the_optional_value`
  - `tengri-java-shim-http`, `HttpShimCapabilitiesTest`, fixed by `JP-I17`: `eo_d23_an_absent_answer_leaves_the_described_values`, `eo_d23_an_answer_replaces_the_values_before_start_returns`, `eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again`, `eo_d30_a_failing_reconfigure_keeps_the_old_config_and_transport`, `eo_d30_a_failing_restart_keeps_the_old_values_and_the_instance_answers`, `eo_d30_a_misfit_answer_at_restart_keeps_the_old_values`, `eo_d30_an_answer_that_does_not_fit_the_record_fails_start`, `jp_d17_a_failing_capabilities_call_fails_start_and_keeps_no_instance`
  - `tengri-java-shim-http`, `HttpShimHandleTest`, fixed by `JP-I17`: `eo_d30_a_reconfigure_whose_capabilities_call_fails_leaves_the_children_running`, `jp_d17_a_child_is_asked_for_its_capabilities_with_the_values_of_its_parent`, `jp_d17_a_child_with_no_answer_keeps_the_values_of_its_parent`, `jp_d17_a_failing_capabilities_call_of_a_child_releases_the_handle_and_makes_no_child`
  - `tengri-java-shim-http`, `HttpShimRulesTest`, fixed by `JP-I17`: `es_d25_an_answer_that_breaks_a_rule_fails_restart_and_reconfigure_and_keeps_the_old_values`, `es_d25_an_answer_that_breaks_a_rule_fails_start`, `es_d26_an_absent_optional_value_in_an_answer_is_left_out`
  - `tengri-java-shim-jar`, `JarShimCapabilitiesTest`, fixed by `JT-I9`: `eo_d23_a_reconfigure_with_no_answer_goes_back_to_the_described_values`, `eo_d23_an_answer_replaces_the_values_before_start_returns`, `eo_d23_reconfigure_gives_a_new_answer_and_restart_asks_again`, `jt_d8_a_failing_capabilities_call_fails_start_and_keeps_no_instance`, `jt_d8_a_failing_reconfigure_keeps_the_old_object_config_and_values`, `jt_d8_find_sees_the_answer_of_the_instance`
  - `tengri-java-shim-jar`, `JarShimChildrenTest`, fixed by `JT-I9`: `eo_d35_a_child_starts_with_the_values_of_its_parent_and_its_own_answer_replaces_them`
  - `tengri-java-shim-jar`, `JarShimRulesTest`, fixed by `JT-I9`: `es_d25_an_answer_that_breaks_a_rule_fails_reconfigure_and_keeps_the_old_values`, `es_d25_an_answer_that_breaks_a_rule_fails_restart`, `es_d25_an_answer_that_breaks_a_rule_fails_start`, `es_d26_an_absent_optional_value_in_an_answer_is_left_out`
- *Implementation Item Dependencies:* `JH-I60`
- *Manual:* none: the pages of the shims are changed by `JE-I9` and `JT-I9`

### JH-I62 The reader takes the namespace and checks the ids and the path

Summary: JH-I62 Status: done Blocked By: Desc: The schema reader requires `namespace:`, builds the full id of the contract and of each declaration, and checks the path of the file and the two lines.

- *Covers:* `ES-D30`
- *Deliverables:*
  - Code: the reader of the schema generator requires the key `namespace` (dotted, lower-case ASCII letters and digits, a period between segments) before `contract`, and refuses a schema without it, with no default; the model gets the full id of the contract and of each type and error (`namespace.<contract in lower case>.<name>`); the reader checks that the path of the file is the id with its periods as folders and `.yaml`, and refuses two contracts of one namespace whose names differ only in case; a period in a declared name stays refused
  - Unit tests: a schema with and without a namespace, a bad namespace, the ids of a contract, a type and an error, a path that disagrees, and two contracts that differ only in case (`es_d30_*`)
  - Manual: `manual/contract-schema-mappings.md` names the namespace and the form of the id
- *Done when:*
  - `./mvnw.cmd -q install` passes for the generator module
  - a schema with no namespace is refused with an error that says so
- *Evidence:* `NamespaceTest` (`es_d30_*`) passes; `SchemaReader` requires `namespace` before `contract`, `Schema` has `id()`, `idOf(name)` and `path()`, `SchemaReader.read(Path)` and `read(String, String)` check the path, and `SchemaReader.checkContracts` refuses two contracts that differ only in case. `./mvnw.cmd -q install` passed for the whole reactor. The three YAML files of `tengri-schemas` and the test fixtures got `namespace:` in place (`JH-I67` moves the schemas to the folders of their ids).
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I63 The generator resolves imports from a search path

Summary: JH-I63 Status: done Blocked By: Desc: The generator reads the `imports:` map and loads the imported contracts from an ordered search path of folders and zips, with the checks for a missing name, a cycle and a duplicate.

- *Covers:* `ES-D29`, `ES-D31`, `JH-D45`
- *Deliverables:*
  - Code: the reader takes `imports:` as a map from a contract id to a list of names or to `{as, names}`, and refuses a repeated key; the generator takes the contracts to generate and a repeatable ordered search path of folders and `.zip` files (the zip is read in memory, and an entry with an absolute path or `..` is refused); an imported contract is found by its id and is not generated; a missing contract or name is an error that names both; a cycle through types and errors is an error and a cycle through `instance(...)` results is allowed, with the declarations loaded first and linked after; the same contract id on two entries is fine if identical and an error if not; a contract with no `methods:` is allowed; the command line option of the search path is added to `Main`
  - Unit tests: a folder and a zip on the path, a missing contract, a missing name, a repeated key, two entries with the same file and with different files, a zip entry with `..`, a cycle through a record and a cycle through `instance(...)`, a types-only contract (`es_d29_*`, `es_d31_*`, `jh_d45_*`)
  - Manual: `manual/contract-schema-mappings.md` shows `imports:` and the search path
- *Done when:*
  - `./mvnw.cmd -q install` passes for the generator module
  - a schema that imports `Common` from a zip on the path loads its types
- *Evidence:* `ImportsTest` (`es_d29_*`, `es_d31_*`, `jh_d45_*`) passes. `SchemaReader` reads `imports:` into `ImportDecl` (a list of names, `{as, names}` or a key alone; a repeated key is refused), `SearchPath` holds folders and zips (a zip is read in memory, an entry with an absolute path or `..` is refused, the same id on two entries must be identical), `ImportLoader` finds each imported contract by id, checks the listed names, loads all declarations before linking and refuses a cycle through names or qualified types, while an `instance(...)`-only import is no edge. `Main` takes the repeatable `--import-path=`. `./mvnw.cmd -q install` passed for the whole reactor, and the manual has the section "Imports and the search path".
- *Implementation Item Dependencies:* `JH-I62`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I64 The type checker takes qualified names, aliases and imported declarations

Summary: JH-I64 Status: done Blocked By: Desc: A type expression may name a listed name bare or any name of an imported contract qualified or by alias, `instance(...)` may name an imported contract, and a capability or a raised error may be imported.

- *Covers:* `ES-D29`, `ES-D32`, `ES-D33`
- *Deliverables:*
  - Code: `TypeParser` takes at most one period in a type name and keeps the qualifier; `TypeChecker` resolves a bare name (declared, or listed in an import) and a qualified name (short name or alias of an import key), refuses a clash of two bare names and of two imports with one short name and no alias, and a qualified name of a contract that is not imported; `instance(Contract)` may name an imported contract, as a result only; the type of a capability may be an imported enum or a list of one; `raises` may name an imported error; the family of an imported error (`extends`) is read
  - Unit tests: a bare and a qualified name, an alias, each refusal, `instance(...)` of the own and of an imported contract, an imported capability enum with the filter, an imported error in `raises` and in a family (`es_d29_*`, `es_d32_*`, `es_d33_*`)
  - Manual: `manual/contract-schema-mappings.md` shows the qualified form and the alias
- *Done when:*
  - `./mvnw.cmd -q install` passes for the generator module
  - the example of the alias in `P-C21` loads and its two `Common` types are different
- *Evidence:* `ImportedNamesTest` (`es_d29_*`, `es_d32_*`, `es_d33_*`) passes. `TypeParser` keeps the qualifier (`TypeExpr.Reference(qualifier, name)`, at most one period), the new `TypeScope` resolves a bare name (declared or listed), a qualified name (short name or alias) and `instance(...)`, and refuses the clashes and a qualifier that no import has; `TypeChecker`, `Capabilities` (imported enum, `CapabilityType` takes `Contract.Name`), `Descriptor.check(schema, imported)` (the values of the imported enum), `Rules` and `Errors` (`raises`, and the family of an imported base through `ErrorDecl.statedChecked`, `Errors.baseOf`, `allFields(scope, ...)` and `isChecked`) use it, `JavaGenerator.check(schema, imported)` runs them together, and `ImportLoader` finds the value uses by parsing the types and no longer by a text scan. The example of the alias loads from a folder and its two `Common.Color` have different ids. The generated code does not yet refer to an imported class (`JH-I65`). `./mvnw.cmd -q install` passed for the whole reactor.
- *Implementation Item Dependencies:* `JH-I63`
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I65 The Java generator writes the namespace, the imports and the unknown-enum error

Summary: JH-I65 Status: done Blocked By: Desc: The generator writes each contract in the package of its namespace, refers to the classes of imported contracts without writing them, writes no interface for a contract with no methods, and reads an unknown enum name as the invalid-call error.

- *Covers:* `ES-D30`, `ES-D31`, `ES-D34`, `JH-D45`, `JH-D47`
- *Deliverables:*
  - Code: the package of a contract is the namespace, a period and the contract name in lower case, and the package option maps a contract id to a package; the generated code refers to the class of an imported type or error in the package of the contract that declares it and writes no class for it; `@Contract` carries the full contract id; a contract with no `methods:` gets its types and errors and no interface; the reader of every generated enum raises `TengriInvalidCallException` that names the enum and the name, and not `valueOf` of the language
  - Unit tests: the package of a contract and the option, a record that uses an imported enum, an error of an imported contract, a types-only contract, `@Contract` with the full id, an unknown enum name on read (`jh_d45_*`, `es_d30_*`, `es_d34_*`)
  - Manual: `manual/contract-schema-mappings.md` says the package rule and the unknown enum name
- *Done when:*
  - `./mvnw.cmd -q install` passes for the generator module
  - the generated source of a contract that imports `Common` compiles against the classes of `Common` only
- *Implementation Item Dependencies:* `JH-I64`
- *Evidence:* `NamespacePackagesTest` (`jh_d45_*`, `jh_d47_*`, `es_d30_*`, `es_d31_*`, `es_d34_*`) and `ErrorFamilyTest` (`jh_d47_*`) pass. `JavaNames` gives the package of a contract and the class of an imported type or error, the package option maps a contract id, `@Contract` carries the full id, a contract with no methods gets no interface, and the reader of a generated enum raises `TengriInvalidCallException`. The generated class of an error is never final (`JH-D47`), so an error that extends an imported error compiles against the classes of its contract only. `./mvnw.cmd -q install` passed for the whole reactor.
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I66 The manual writes the mappings for an imported type and the id of an error

Summary: JH-I66 Status: done Blocked By: Desc: The mapping page says that an imported type is written into each OpenAPI and Protobuf document, that an error has its full id on the wire, and what the Protobuf package is, and the proof test checks it.

- *Covers:* `ES-D35`
- *Deliverables:*
  - Manual: `manual/contract-schema-mappings.md` gets the mapping of an imported type into each OpenAPI and Protobuf document, the full id of an error, and the Protobuf package, with an example of `ConfigSource` and `Common`
  - Unit tests: the proof test of the first version (`FirstVersionProofTest`) maps `ConfigSource` with its imported types into each document and checks the full id of an error (`es_d35_*`)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the generator module
- *Implementation Item Dependencies:* `JH-I64`
- *Evidence:* `FirstVersionProofTest.es_d35_*` checks the full id of each error of `Shim`, that `ConfigSource` imports `ConfigEntryDescription` from `Common`, and that the new manual section "Imported types and the id of an error" says that an imported type is written into the document of each contract, gives the Protobuf package and the example of `ConfigSource` and `Common`. The sections `Shim` and `ConfigSource` of the page now treat `ConfigEntryDescription` and `ConfigEntryKind` as imported. `./mvnw.cmd -q install` passed for the whole reactor.
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I67 The tengri schemas are in one namespace and share Common

Summary: JH-I67 Status: done Blocked By: Desc: `tengri-schemas` holds `Shim`, `ConfigSource`, `Service` and the new `Common` in the namespace `com.diamondq.tengri`, under the folders of their ids, and the core API is made again.

- *Covers:* `JH-D46`
- *Deliverables:*
  - Code: the YAML of `tengri-schemas` moves to `com/diamondq/tengri/<name in lower case>/<Name>.yaml` with `namespace: com.diamondq.tengri`; the new `Common.yaml` holds `ConfigEntryKind` and `ConfigEntryDescription`, and `Shim.yaml` and `ConfigSource.yaml` import them and declare neither; the `schemas` zip keeps the folders; the tests of the generator read the schemas from the new path; the generated sources of the core API are made again, so that there is one `ConfigEntryKind` and one `ConfigEntryDescription`
  - Unit tests: the generator tests that read the tengri schemas, and a test that the zip has the folders of the ids (`jh_d46_*`)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor, with the host changed only as far as the move of the two types needs
  - the generated sources of the core API equal what the generator writes from the schemas
- *Implementation Item Dependencies:* `JH-I65`
- *Evidence:* The YAML of `tengri-schemas` is in `src/main/resources/schemas/com/diamondq/tengri/<name in lower case>/<Name>.yaml` (`common`, `configsource`, `service`, `shim`), all with `namespace: com.diamondq.tengri`; the new `Common.yaml` holds `ConfigEntryKind` and `ConfigEntryDescription`, and `Shim.yaml` and `ConfigSource.yaml` import `ConfigEntryDescription` from it and declare neither type. `SchemasModuleTest` and `SchemaZipTest` (`jh_d46_*`) check the namespace, the imports, the folders of the module and the folders of the `schemas` zip. The tests of the generator read the schemas through `TengriSchemas` from the new path, with the imports found on the folder of the module, and `CoreApiGeneratedTest` (`jh_d46_*`) checks that the generated files of `Common`, `Shim` and `ConfigSource` in the core API equal what the generator writes and that there is one `ConfigEntryKind` and one `ConfigEntryDescription` (in `com.diamondq.tengri.common`). The core API is generated again (`ConfigSource` keeps the package `com.diamondq.tengri.configuration` through the package argument), so `@Contract` carries the full ids and the readers of the enums raise the invalid-call error. The host changed only for the move of the two types: the imports of the shims and the tests, the copy of the entries in `TengriImpl.fillSettings` (now the same type, `JH-I69` removes what is left of it), the contract id of the stores in `TengriImpl`, and the two test fakes and `ContractTest` that name the id of a generated contract. `./mvnw.cmd -q install` passed for the whole reactor.
- *Manual:* none: the pages of the shims are changed by `JH-I68`

### JH-I68 The contract ids are the full ids in the host, the shims and the tests

Summary: JH-I68 Status: done Blocked By: Desc: The id of every contract in a descriptor, a manifest header, an annotation, the host, the shims and the tests is the full id, with no alias.

- *Covers:* `JH-D46`, `ES-D30`
- *Deliverables:*
  - Code: every descriptor and fixture that names a contract id (`Shim`, `ConfigSource`, `Service`, a test contract) uses the full id; the manifest headers `Tengri-Component-<id>-ContractId` of the Tengri JAR shim carry it; `@Contract` in the code written by hand carries it; the code that matches `ComponentRef.contractId` compares the full id; the old short id is not read
  - Unit tests: the existing tests that name a contract id pass with the full id, and a descriptor with a short id is refused (`jh_d46_*`, `es_d30_*`)
  - Manual: `manual/http-binding.md`, `manual/process-binding.md` and `manual/jar-components.md` show the full id in each `contractId`
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
  - no short contract id is left in the code, in a descriptor, in a test or in a manual page, but the test of its refusal
- *Implementation Item Dependencies:* `JH-I67`
- *Evidence:* `Descriptor.check` compares the contract id with `Schema.id()`, and `DescriptorTest.es_d30_*` refuses a short id. The process shim and the Tengri JAR shim refuse a short contract id (a file or a component with one is skipped with a logged warning), as the HTTP shim already did, and `ProcessShimTest.jh_d46_*` and `JarShimTest.jh_d46_*` check it. The HTTP shim checks the `requires` contract against `com.diamondq.tengri.service.Service`. The test contracts (`@Contract`), the descriptors, the manifest headers and the `ComponentRef`s of the tests of the embedded, JAR, HTTP and process shims, the host and the generator carry the full id (`com.diamondq.tengri.test.<Name>`, or `com.acme.<name>.<Name>` in the generator tests), and the three manual pages show it. `./mvnw.cmd -q install` passed for the whole reactor.
- *Manual:* `manual/jar-components.md`, `manual/http-binding.md`, `manual/process-binding.md`

### JH-I69 The host uses the shared config entry types

Summary: JH-I69 Status: done Blocked By: Desc: `Tengri.fillSettings` and the code around it use the one `ConfigEntryDescription`, and the conversion between the `shim` and `configuration` copies is removed.

- *Covers:* `JH-D46`
- *Deliverables:*
  - Code: the conversion of `ConfigEntryDescription` and `ConfigEntryKind` in `Tengri.fillSettings` is removed, and the shims and the tests use the one type; the wire format of the two contracts stays as it is
  - Unit tests: a store that answers `lookup` for the entries of a shim and of a component, with the same `ConfigEntryDescription` and no conversion (`jh_d46_*`)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
  - no code copies one `ConfigEntryDescription` into another
- *Implementation Item Dependencies:* `JH-I67`
- *Evidence:* `JH-I67` had already removed the copy in `TengriImpl.fillSettings`: `fillSettings`, `fill`, `checkConfig` and the shim path in the builder all use `com.diamondq.tengri.common.ConfigEntryDescription`, and no code copies one into another (nothing was left to remove). `ConfigurationLookupTest` adds two tests (`jh_d46_*`): a store answers `lookup` for the entries of a component and for the entries of a shim, and gets the very object the shim described (`assertSame`), with no conversion.
- *Manual:* none

### JH-I70 The Java package of ConfigSource is configsource

Summary: JH-I70 Status: done Blocked By: Desc: `ConfigSource`, `ConfigSourceCapabilities`, `Requester` and `RequesterKind` move from `com.diamondq.tengri.configuration` to `com.diamondq.tengri.configsource`, and the manual says so.

- *Covers:* `JH-D48`
- *Deliverables:*
  - Code: the four classes and `package-info.java` of `tengri-java-api` move to `com.diamondq.tengri.configsource`, and the imports of the host, the shims and the tests follow; `@Contract` and the id constants already say `configsource`
  - Unit tests: a test that the class of `ConfigSource` is in `com.diamondq.tengri.configsource` and carries `@Contract("com.diamondq.tengri.configsource.ConfigSource")` (`jh_d48_*`)
  - Manual: `manual/contract-schema-mappings.md` names the package `com.diamondq.tengri.configuration`, and says `configsource`
- *Done when:*
  - no source, test or manual page names `com.diamondq.tengri.configuration`
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I69`
- *Evidence:* The four classes and `package-info.java` are in `java/tengri-java-api/src/main/java/com/diamondq/tengri/configsource`; the host, the tests and `CoreApiGeneratedTest` import or generate that package; `manual/contract-schema-mappings.md` says `configsource`. `ConfigSourcePackageTest.jh_d48_*` checks the package and the `@Contract` id.
- *Known gaps:*
- *Manual:* none

### JH-I71 The overload check names an imported type in full

Summary: JH-I71 Status: done Blocked By: Desc: `Parameters.erasure` writes a reference or an instance by its full id, so that two imported types with one simple name are not taken for one in the overloads of `JH-D30`.

- *Covers:* `JH-D30`
- *Deliverables:*
  - Code: `Parameters.erasure` uses the full id of a reference and of an instance type, and the error text of the refusal shows it; the `@ContractMethod` names and the Java method names that `JH-D30` gives do not change
  - Unit tests: two overloads that differ only by two imported types with one simple name are accepted, and two that use the same imported type are refused (`jh_d30_*`)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
  - no generated name of an existing test changes
- *Implementation Item Dependencies:* `JH-I64`
- *Evidence:* `Parameters.check(Schema, TypeScope)` (called by `JavaGenerator.check` with its scope) and `Parameters.erasure(ParameterDecl, TypeScope)` in `java/tengri-java-schema-generator` write a reference by the full id of the resolved declaration and an instance by the id of its contract, so the refusal text shows the id. `ImportedNamesTest` adds `jh_d30_overloads_of_two_imported_types_with_one_simple_name_are_accepted` and `jh_d30_overloads_of_one_imported_type_are_refused_and_the_message_shows_its_id`; `./mvnw.cmd -q install` passed for the whole reactor, with no existing test changed.
- *Known gaps:*
- *Manual:* none

### JH-I72 The refusal test of the HTTP shim is named for the decision it checks

Summary: JH-I72 Status: done Blocked By: Desc: The test of `HttpShimErrorNamesTest` that checks `JH-D46` and `ES-D30` carries those ids in its name and not `jh_d45_`.

- *Covers:* `JH-D46`
- *Deliverables:*
  - Code: the `jh_d45_*` refusal test of `HttpShimErrorNamesTest` is renamed `jh_d46_*`
  - Unit tests: the renamed test
- *Done when:*
  - the test passes with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JP-I18`
- *Evidence:* `HttpShimErrorNamesTest.jh_d46_a_file_with_a_short_contract_id_is_skipped` in `java/shims/tengri-java-shim-http`; `./mvnw.cmd -q install` passes for the whole reactor
- *Known gaps:*
- *Manual:* none

### JH-I73 The schema and the core API drop the child instance

Summary: JH-I73 Status: done Blocked By: Desc: `Shim.yaml` loses `parentInstanceId` and gets the config entry kind `instance`, and the core API and the host convert a known object to its proxy and no longer register or stop children.

- *Covers:* `EO-D34`, `EO-D35`, `EO-D36`, `ES-D36`, `JH-D49`, `JH-D50`
- *Deliverables:*
  - Code: `Shim.yaml` drops `parentInstanceId` from `InstanceRef` and the `NotRestartable` use for children, adds `instance` to `ConfigEntryKind` and `contractId: text?` to `ConfigEntryDescription`; `Tengri.checkConfig` (`JH-D18`) checks that an `instance` entry names a running instance of its contract, with `ConfigInvalid` for none, and `Tengri.instanceById` (`JH-D50`) gives a shim the proxy to hand over; the proxy of the core API converts, at each call, an argument or a result that `knownInstance` knows into its proxy and raises `ComponentFailed` for a component-typed result that it does not know; the host no longer keeps parent and child links, stops no instance for another one, and `close()` stops every instance
  - Unit tests: the conversion of `this`, of an argument and of a result, one proxy per instance, an unknown result, a config entry reference and a bad one, a creator that stops or restarts while the created instance runs, `find` and `acquire` returning a created instance, and `close()` stopping all (`eo_d34_*`, `eo_d35_*`, `eo_d36_*`, `es_d36_*`, `jh_d49_*`)
  - Manual: `manual/contract-schema-mappings.md` names the `instance` kind and no longer names `parentInstanceId`
- *Done when:*
  - `./mvnw.cmd -q install` passes for the API, the implementation and the generator; the shim tests that use children fail until `JE-I11`, `JT-I11`, `JP-I20` and `JX-I21` change them, and the Evidence lists each
  - nothing in the core API names a child or a parent instance
- *Implementation Item Dependencies:* `JH-I69`
- *Evidence:* In `tengri-schemas`, `Shim.yaml` drops `parentInstanceId` from `InstanceRef` (the error `NotRestartable` stays, as `EO-D27` keeps it, and its comment no longer names a child), and `Common.yaml`, where `ConfigEntryKind` and `ConfigEntryDescription` are since `JH-D46`, gets the kind `instance` and `contractId: text?`; the generated sources in `tengri-java-api` equal the generator output (`CoreApiGeneratedTest`). In `tengri-java-api`, `InstanceChildren` is deleted, and `TengriProxy.wrap` takes a `TengriProxy.Known` (`TengriProxy.known(Supplier<Tengri>)` makes one from `Tengri.knownInstance`): at each call it converts an argument or a result of a component type (a contract with `@Contract`, or an `Optional` of one as a result) that the host knows, `this` included, into its proxy, and raises `ComponentFailedException` for a component result that the host does not know (the caller gets an `UndeclaredThrowableException` for a method that does not declare it); `Tengri.instanceById(String)` is new, so that a shim gets the proxy that a config entry names. In `tengri-java-impl`, `TengriImpl` keeps no parent link, `stop` stops only its instance, `close()` stops every instance, `find` and `acquire` list every instance, and `checkConfig` checks an `instance` entry (the value or the default names a running instance of `contractId`, and `contractId` is given), with `ConfigInvalid` that names the entry. Tests: `TengriProxyTest` (`eo_d34_*`, `jh_d49_*`, `eo_d36_*`), `ComponentReturnHostTest` (`eo_d34_*`, `jh_d49_*`, `eo_d36_*`, `eo_d35_*`, with a fake shim on `TengriProxy`), `InstanceReferenceConfigTest` (`es_d36_*`), `TengriCloseTest` (`jh_d49_*`), `ShimChangesTest` and `FirstVersionProofTest`. `./mvnw.cmd -q install` passes for `tengri-schemas`, `tengri-java-api`, `tengri-java-impl`, `tengri-java-schema-generator` and `tengri-java-test-support`. The shim modules do not build until their items change them: `tengri-java-shim-jar` and `tengri-java-shim-process` fail to compile (`JarShim` and `ProcessShim` use the deleted `InstanceChildren`, the 4-argument `InstanceRef` and the 6-argument `ConfigEntryDescription`), and `tengri-java-shim-embedded` and `tengri-java-shim-http` do the same by the same code (`EmbeddedShim`, `HttpShim`, `HttpProxy`, `ProcessProxy`, and the tests that use `parentInstanceId`), which `JE-I11`, `JT-I11`, `JP-I20` and `JX-I21` change.
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I74 The handle of a component

Summary: JH-I74 Status: done Blocked By: Desc: `TengriHandle` and `TengriHandleAware` in the core API, the handle that each component instance gets from the jar and embedded shims, the record of what each handle started, and `handOver`.

- *Covers:* `EO-D41`, `JH-D51`, `JH-D58`
- *Deliverables:*
  - Code: `TengriHandle` (`finder(Class)`, `handOver(Object)`) and `TengriHandleAware` (`attach(TengriHandle)`) in the core API; the host keeps the instances that each handle started and checks `stop` and `reconfigure` through it, raising `TengriInvalidCallException` for any other instance that has not been handed over; the jar and embedded shims call `attach` on the real object (`TengriProxy.unwrap`) after it is made and before `start` returns, with the same handle after a `restart`; a handle raises `IllegalStateException` once the `close()` of its object has returned
  - Unit tests: a component that acquires with `ALWAYS` and stops what it made in its `close()`; `stop` of an instance that another handle started, or that the host started; `handOver` and a stop by a holder; the handle after `close()` (`eo_d41_*`, `jh_d51_*`), in the pairs of `P-C23` ("Direction on the tests"), rows 6 and 7
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor, with the rows above in `tengri-java-integration-test`
- *Implementation Item Dependencies:* `JH-I73`, `JH-I80`
- *Evidence:* `TengriHandle`, `TengriHandleAware` and `TengriHandleControl` (what a shim holds for one handle: `handle()` and `close()`) in `tengri-java-api`, and `Tengri.newHandle()`, which a shim calls once for an instance whose object implements `TengriHandleAware`. `TengriImpl` keeps `startedBy` (the handle that started each instance, filled by the finder of a handle when it starts one) and `handedOver`; the finder of a handle checks `stop` and `reconfigure` against them and raises `TengriInvalidCallException` for any other running instance (the host's own included), and the finder of the host is not limited; a stopped instance leaves both records. `handOver` accepts only an instance that the handle started. `JarShim` and `EmbeddedShim` call `attach` on `TengriProxy.unwrap` of the object after it is made and before `start` returns, with the same handle after `restart` and after a `reconfigure` that makes a new object (none for one in place), and close the control after the `close()` of the object returns, after which every call on the handle raises `IllegalStateException`. Tests in `tengri-java-integration-test`: `HandleOwnershipTest` (`eo_d41_*`, `jh_d51_*`, in the four pairs of shims, rows 6 and 7 for the imperative way of use) and `HandleRestartTest` (`jh_d51_*`). `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* none

### JH-I75 No lock around component code, the reservation, and cycles

Summary: JH-I75 Status: done Blocked By: Desc: The jar and embedded shims run component code outside their locks, the host reserves a starting instance, `IF_NONE` is atomic, a cycle is a failure of the candidate, and the wait for another caller's start has a limit.

- *Covers:* `EO-D40`, `JH-D52`, `JH-D57`
- *Deliverables:*
  - Code: `start` of `JarShim` and `EmbeddedShim` runs the constructor, `attach`, `reported`, `reconfigure` and `close` outside the lock of the shim; the host keeps the reserved instances with the handle and the thread that asked; the check and the reservation of `IF_NONE` are atomic for a contract; a request for a component that the same thread is starting raises a failure that names the chain; an `ALWAYS` of the component itself in its own start is refused; the wait of another caller's start ends at the limit that the builder sets (5 seconds by default)
  - Unit tests: two threads of `IF_NONE` get one instance; a slow start does not block `find` on another thread; a declared cycle, a cycle in a start and an `ALWAYS` of itself are failures that name the chain; a lazy cycle works; the wait ends at the limit (`eo_d40_*`, `jh_d52_*`), rows 5, 8 and 12
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I74`
- *Evidence:* `Tengri.Builder.waitLimit(Duration)` (JH-D57; null or negative is `TengriInvalidCallException`, 5 seconds by default) in `tengri-java-api`; `TengriImpl` passes the limit to the `TengriProxy.Handle` of each instance it resolves (`resolveWithLimit`), reserves each start in a `Reservation` (shim, component, handle, thread) per contract, makes the check of the running instances and the reservation of `IF_NONE` one step under the monitor of the contract, makes the waiter wait for another thread's matching reservation up to the limit (then the instance, the failure of that start, or a `TengriException` past the limit), and refuses a request for a component that the same thread is starting (the chain, `ALWAYS` included) with a `TengriException` that names it as `shim:component -> ... -> shim:component`. `embeddedComponent` and `removeEmbeddedComponent` of the host no longer hold a lock while the shim runs component code. `JarShim` and `EmbeddedShim` start (also the auto start), `restart`, `reconfigure`, `stop`, `remove` and `close` with the lock held only for bookkeeping (`detach` under it, `finish` outside it); a restart or reconfigure of an instance that another call is changing fails with `ComponentFailed`, and one that is stopped meanwhile closes its new object. Tests in `tengri-java-integration-test`: `ReservationTest` (`eo_d40_*`, `jh_d52_*`: rows 5, 8 and 12 in the pairs of shims, imperative way) and `WaitLimitTest` (`jh_d57_*`). `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* none

### JH-I76 The finder order, a failed start, and the listener

Summary: JH-I76 Status: done Blocked By: Desc: `acquire` goes on to the next candidate when one fails to start, raises one error with the others suppressed when none starts, and reports what it passed over to a listener of the builder.

- *Covers:* `EO-D39`, `JH-D54`, `JH-D59`
- *Deliverables:*
  - Code: the order of "the first match" (shims in order, instances by start, components by id); `acquire` goes on after a failure to describe or start, raises one error with the first failure as cause and the others suppressed, and raises a `ConfigInvalid` of the caller's config at once; `Tengri.Builder` takes a listener with `startFailed` and `unreadable`, logged at error level and as a warning when none is set; the core API gives a shim a way to report to it
  - Unit tests: the order across two shims; a first candidate that fails and a second that starts, with the failure reported; all candidates fail; a `ConfigInvalid` raised at once (`eo_d39_*`, `jh_d54_*`), rows 2, 3 and 4
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I75`
- *Evidence:* `TengriListener` (default `startFailed` and `unreadable`, JH-D59 point 1), `Tengri.listener()` and `Tengri.Builder.listener(TengriListener)` (null is `TengriInvalidCallException`) in `tengri-java-api`. `TengriImpl` keeps the listener of the builder, or a logging one (`startFailed` at error level, `unreadable` as a warning), behind a wrapper that logs an error the listener throws (JH-D59 point 3). `ShimProvider.candidates` sorts the components of each shim by id (the shims keep their order); `ShimProvider.start` goes on to the next candidate after a failure to describe, a `ComponentFailed`, a cycle or a failed wait, reports the passed-over failures with `startFailed` when a later candidate starts (or `IF_NONE` finds a running instance), raises one `TengriException` with the first failure as cause and the others suppressed when none starts, and raises a `ConfigInvalid` of the caller's config, a shim that is not configured or an authentication failure at once. Tests: `FinderOrderAndFailureTest` (`eo_d39_*`, `jh_d54_*`, `jh_d59_*`); `ProviderDescribeOneTest` and `TengriHostApiTest` follow the new rule. `./mvnw.cmd -q install` passes for the whole reactor.
- *Manual:* none

### JH-I77 A declared dependency

Summary: JH-I77 Status: done Blocked By: Desc: `Shim.yaml` gets the filter and the shared flag of a config entry of kind `instance`, `ComponentFailed` on `describe` and `DiscoverFailed` on `discover`, and the host fills a declared dependency before it starts the component.

- *Covers:* `EO-D42`, `ES-D37`
- *Deliverables:*
  - Code: `Shim.yaml` adds `filter: text?` and `shared: boolean?` to `ConfigEntryDescription`, `ComponentFailed` to the errors of `describe` and the checked error `DiscoverFailed` (`reason: text`) to `discover`; the generator and its tests follow; `Tengri.fillSettings` acquires the instance for an `instance` entry with no value (`IF_NONE`, or `ALWAYS` when `shared` is false) and gives its proxy, raises `ConfigInvalid` naming the entry for a missing provider, and records the edge from the component to its provider
  - Unit tests: a declared dependency that starts before its consumer; a missing one; one that fails to start; a value of the caller that wins; a declared cycle (`eo_d42_*`, `es_d37_*`), rows 1, 2 and 8 in the declared way
  - Manual: `manual/contract-schema-mappings.md` names the filter, the shared flag and the two errors
- *Done when:*
  - `./mvnw.cmd -q install` passes for the API, the implementation and the generator
- *Implementation Item Dependencies:* `JH-I74`, `JH-I76`
- *Evidence:* `Common.yaml` gives `ConfigEntryDescription` the fields `filter: text?` and `shared: bool?` (the schema type is `bool`), and `Shim.yaml` the checked error `DiscoverFailed` (`reason`) on `discover` and `ComponentFailed` on `describe`; the generated `ConfigEntryDescription`, `Shim` and `DiscoverFailedException` in `tengri-java-api` are made again with the generator (every `new ConfigEntryDescription(...)` of the shims and the tests takes two more arguments, `null, null`). `TengriImpl.fillDependencies` runs in `startReserved` after the store lookup: for an entry of kind `instance` with a `filter` and no value (caller, store or default) it acquires the contract of the entry through a `ShimProvider` of the host (`IF_NONE`, or `ALWAYS` for `shared` false), puts the instance id of the provider in the settings (the shim hands over the proxy, EO-D34), raises `ConfigInvalid` naming the entry for a missing provider, a filter that does not parse or an entry with no `contractId`, lets the failures of the provider (EO-D39) and a cycle (EO-D40) fail the start, and records the edge from the instance to its providers in `TengriImpl.dependencies` (`providersOf`, removed when the instance stops, cleared on `close()`). `ShimProvider.candidates` treats `DiscoverFailed` as a shim that cannot discover. Tests: `DeclaredDependencyTest` (`eo_d42_*`, `es_d37_*`, 11 tests, with the dependency starting before its consumer, shared and not shared, a value of the caller, a missing provider, a failing provider, a cycle, no filter, a bad filter), `ShimChangesTest` (`es_d37_*`) and `FirstVersionProofTest` for the schema. The page `manual/contract-schema-mappings.md` names the two fields and the two errors. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/contract-schema-mappings.md`

### JH-I78 The close order and a failing close

Summary: JH-I78 Status: done Blocked By: Desc: `close()` stops consumers before the providers they acquired or were given, and a `close()` of a component that throws surfaces from `stop`.

- *Covers:* `JH-D53`
- *Deliverables:*
  - Code: the host records each acquire through a handle and each config reference as an edge; `close()` stops the instances in the order of the edges, with the reverse of the start across all shims for ties and cycles; the jar and embedded shims raise `ComponentFailed` from `stop` for a `close()` that throws, in place of the logged warning, and `close()` of the host collects it
  - Unit tests: a consumer whose `close()` calls its provider, with the provider started first and started late; a `close()` that throws, from `stop` and from the close of the host (`jh_d53_*`), row 9
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I77`
- *Evidence:* `TengriImpl` records the order in which the instances that it started finished starting (`startOrder`), makes each handle remember the providers that it acquired (`HandleState.acquired`, also a provider that already ran) and learns the instance that holds a handle from the handles that `newHandle` made during `shim.start` (`HandleState.ownerId`). `close()` lists the running instances of all shims and stops them in `closeOrder`: a consumer before the providers of its config edges (`dependencies`) and of its handle, the reverse of the start for ties, and the next one in that order when only a cycle is left. `EmbeddedShim.stop` and `JarShim.stop` raise `ComponentFailed` for a `close()` that throws, after the handle is closed and the instance is removed; the close of the shim and the removal of a component log it. Tests: `CloseOrderTest` (`jh_d53_*`, 8 tests: the plain reverse, a provider that started first, a provider that started late, a config edge, a cycle, edges forgotten on stop, a failing stop, a failing close in the close of the host), `EmbeddedShimTest` and `JarShimTest` (`jh_d53_*`, a close that throws). `./mvnw.cmd -q install` passes for the whole reactor.
- *Manual:* none

### JH-I79 A shared contract and the mismatch error

Summary: JH-I79 Status: done Blocked By: Desc: The finder raises a `TengriException` that names the contract and the loaders when a result is not an instance of the caller's class, and no call changes the thread context class loader.

- *Covers:* `JH-D55`
- *Deliverables:*
  - Code: `running` and `start` of `ShimProvider` raise a `TengriException` that names the contract and the two loaders in place of a `ClassCastException`
  - Unit tests: a contract on the class path that all pairs share; a result of a class from another loader; a call that leaves the context class loader as it was (`jh_d55_*`), row 10
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I80`
- *Evidence:* `resultOf` and `ContractMismatchException` in `ShimProvider` of `java/tengri-java-impl/src/main/java/com/diamondq/tengri/TengriImpl.java` (used by `running` and `startReserved`; `start` does not pass the mismatch over to the next candidate), and `ContractLoaderTest` (`jh_d55_*`, 3 tests) in `java/tengri-java-integration-test`; `./mvnw.cmd -q install` passed
- *Manual:* none

### JH-I80 The cross-shim test module

Summary: JH-I80 Status: done Blocked By: Desc: A module `tengri-java-integration-test` with the implementation and both shims, and a helper in the test-support module that compiles a component JAR from source strings and a manifest map.

- *Covers:* `JH-D56`
- *Deliverables:*
  - Code: `java/tengri-java-integration-test`, a leaf of the reactor with the profile markers `type-java-21` and `junit5`, in the root POM, the parent and the bom; a helper in `tengri-java-test-support` that builds a component JAR with the JDK compiler
  - Unit tests: one test that builds a component JAR with the helper and starts it, next to an embedded component, through one `Tengri` object (`jh_d56_*`)
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` builds the module and its test passes
- *Implementation Item Dependencies:* `JH-I73`
- *Evidence:* the module `java/tengri-java-integration-test` (in the root POM and the bom; the parent imports the bom) with `CrossShimTest` (`jh_d56_*`, 1 test: a component JAR built at test time and an embedded component run through one `Tengri` object), and `ComponentJars.build` in `java/tengri-java-test-support/src/main/java/com/diamondq/tengri/test/ComponentJars.java`; `./mvnw.cmd -q install` passed
- *Manual:* none

### JH-I81 Install the style tools, all off

Summary: JH-I81 Status: todo Blocked By: Desc: Spotless with the Eclipse formatter, Checkstyle, Error Prone with NullAway and the Javadoc lint are installed in the shared POM with their configuration files, and no module runs them yet.

- *Covers:* `JH-D61`, `JH-D62`, `JH-D63`
- *Deliverables:*
  - Code: plugin management and the profiles of the four tools in `tengri-masterparent`, each activated by a marker file; `config/spotless/eclipse-formatter.xml`, `config/checkstyle/checkstyle.xml` and `checkstyle-suppressions.xml`; the Error Prone and NullAway flags; the `.mvn/jvm.config` flags that JDK 21 needs; the exclusion of generated sources in each tool
  - Unit tests: a build test that runs each tool on one module with its marker file and sees a seeded finding fail the build, and a generated file that is not reported (`jh_d62_*`)
  - Manual: none
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor with no marker file added
  - Error Prone runs on the JDK 21 toolchain with the `eisop` profile off, which settles question 6 of `P-C22`
- *Implementation Item Dependencies:*
- *Manual:* none

### JH-I82 Enable the style tools in steps

Summary: JH-I82 Status: blocked Blocked By: JH-I81 Desc: Each tool is enabled module by module, with the formatter applied once in its own commit and each rule switched on when the code passes it.

- *Covers:* `JH-D63`, `JH-D64`, `JH-D65`
- *Deliverables:*
  - Code: the marker files of the modules, step by step in the order of `JH-D65`; the one formatting commit and `.git-blame-ignore-revs`; the renames that the `m`, `s` and `p` rules need (`JH-D64`) before their Checkstyle rules are switched on; the fixes and suppressions that each step needs
  - Unit tests: `./mvnw -q install` passes after each step (`jh_d63_*`)
  - Manual: none
- *Done when:*
  - Every module that `P-C22` question 5 names runs the tools that it names, and `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I81`
- *Manual:* none

### JH-I83 The decimal kind, the list encoding and the check of a config value

Summary: JH-I83 Status: done Blocked By: Desc: `ConfigEntryKind` has `decimal`, `ConfigTexts` is in the API, and the host checks every config value against its kind.

- *Covers:* `ES-D38`, `EO-D43`, `JH-D66`
- *Deliverables:*
  - Code: `decimal` in `Common.yaml` and the regenerated sources; `ConfigTexts` in `tengri-java-api`; the check of `flag`, `number`, `decimal` and `texts` in the host, which replaces the check of `number` in the embedded and JAR shims; the handling of kind `instance` stays as `ES-D36` says
  - Unit tests: `ConfigTexts` round trips (escapes, the empty list, a list of one empty item, `\r\n`, a last item with no newline, a bad escape) (`eo_d43_*`); the host refuses a bad `flag`, `number`, `decimal` (`NaN`, an exponent) and `texts` value with `ConfigInvalid` that names the entry (`eo_d43_*`, `es_d38_*`)
  - Manual: `manual/contract-schema-mappings.md` names the kinds and the list encoding
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* 
- *Known gaps:*
- *Evidence:* `decimal` is the last value of `ConfigEntryKind` in `Common.yaml` and in the generated `ConfigEntryKind` (so the Protobuf number of `instance` stays 5, and `decimal` is 6); `ConfigTexts` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/ConfigTexts.java`, with `ConfigTextsTest` (`jh_d66_*`, `eo_d43_*`, 7 tests); `TengriImpl.checkKind` checks `flag`, `number`, `decimal` and `texts` after the check of the required entries, and `ConfigKindCheckTest` (`es_d38_*`, `eo_d43_*`, 7 tests) in `java/tengri-java-impl`; the kind checks of `EmbeddedShim.validate` and `JarShim.validate` are gone (`JarShimTest` `jt_d7_*` keeps the required check). `HttpShimHandleTest` and `ProcessShimHandleTest` give the folder with forward slashes, which the host now needs for a Windows path (`JP-I22` and `JX-I26` make the shims read the lists with `ConfigTexts`). `./mvnw.cmd -q install` passes for the whole reactor.
- *Manual:* `manual/contract-schema-mappings.md`

Coverage rows:
| `ES-D38` | `JH-I83` | `es_d38_*` |
| `EO-D43` | `JH-I83` | `eo_d43_*` |
| `JH-D66` | `JH-I83` | `jh_d66_*` |

### JH-I84 The restart of the typed finder

Summary: JH-I84 Status: done Blocked By: Desc: `ComponentFinder<T>` has `restart(InstanceEntry<T>)`, which closes the old object at once, with the ownership check of a handle.

- *Covers:* `EO-D44`, `JH-D66`, `JH-D71`
- *Deliverables:*
  - Code: `restart` on `ComponentFinder<T>` and on the finder of a handle; no config is passed and nothing is filled at a restart (`JH-D71`)
  - Unit tests: a null entry and an entry of another contract raise `TengriInvalidCallException`; a handle restarts only what it started or was handed over; the proxy stays; a `restart` that fails after the old object is closed removes the instance (`JH-D69`) (`eo_d44_*`, `jh_d66_*`)
  - Manual: `manual/embedded-components.md` says that `close()` may run with a call still running
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I55`, `JH-I74`
- *Known gaps:*
- *Evidence:* `ComponentFinder.restart(InstanceEntry<T>)` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/ComponentFinder.java`; `ShimProvider.restart` and `TengriImpl.restartInstance` in `java/tengri-java-impl/src/main/java/com/diamondq/tengri/TengriImpl.java` (`live`, `requireOwn`, `checkControl`, then `shim.restart(located.instance)` with no config, no fill and no provider, `JH-D71`; a shim failure is a `TengriException` with the cause, and a failed restart that removed the instance makes the host forget it, `JH-D69`); the tests `RestartTest` (`eo_d44_*`, `jh_d66_*`, `jh_d71_*`) in `java/tengri-java-impl/src/test/java/com/diamondq/tengri/`, with `restart` and `failRestart` in the `FakeShim` of `TengriHostApiTest`; the note on `close()` with a call still running in `manual/embedded-components.md`, section "Restarting an instance".
- *Manual:* `manual/embedded-components.md`

Coverage rows:
| `EO-D44` | `JH-I84` | `eo_d44_*` |
| `JH-D66` | `JH-I84` | `jh_d66_*` |
| `JH-D71` | `JH-I84` | `jh_d71_*` |

### JH-I85 The list of the available components

Summary: JH-I85 Status: done Blocked By: Desc: `ComponentFinder<T>` has `components(String filter)`, which lists the components of a contract with their descriptions and starts nothing.

- *Covers:* `EO-D46`, `JH-D66`
- *Deliverables:*
  - Code: the record `ComponentEntry` in `tengri-java-api` and `components` in the finder, in the order of `EO-D39` point 1, with the failure rule of `EO-D39` points 3 and 4
  - Unit tests: every component with a blank filter, a filter on the described values, the order across shims, a component that cannot be described, and nothing started (`eo_d46_*`)
  - Manual: `manual/embedded-components.md` says that `describe` runs for each component at each call
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I76`
- *Known gaps:*
- *Evidence:* the record `ComponentEntry` and `ComponentFinder.components(String)` in `java/tengri-java-api/src/main/java/com/diamondq/tengri/`; `ShimProvider.components` in `java/tengri-java-impl/src/main/java/com/diamondq/tengri/TengriImpl.java` (the filter of `acquire` on the described values, `candidates()` for the order of `EO-D39` point 1, a component whose `describe` fails is left out and reported to the listener, a failed `discover` fails the call); the tests `ComponentsListTest` (`eo_d46_*`, `jh_d66_*`) in `java/tengri-java-impl/src/test/java/com/diamondq/tengri/`; the section "Listing the components" in `manual/embedded-components.md`.
- *Manual:* `manual/embedded-components.md`

Coverage rows:
| `EO-D46` | `JH-I85` | `eo_d46_*` |
| `JH-D66` | `JH-I85` | `jh_d66_*` |

### JH-I86 NotRestartable is removed

Summary: JH-I86 Status: done Blocked By: Desc: The error `NotRestartable` is gone from `Shim.yaml`, the generated code, the shims, the host, the tests and the manuals.

- *Covers:* `EO-D45`
- *Deliverables:*
  - Code: the error and its mention in the operations `restart` and `reconfigure` of `Shim.yaml`; every raise and every catch in the host and the four shims (`JP-D17`, `JX-D11` are the HTTP and process rules)
  - Unit tests: the schema has no `NotRestartable`, and no shim raises it (`eo_d45_*`)
  - Manual: `manual/jar-components.md`, `manual/http-binding.md` and `manual/process-binding.md` lose the error
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I73`
- *Known gaps:*
- *Evidence:* the error and its mention in `restart` and `reconfigure` removed from `tengri-schemas/src/main/resources/schemas/com/diamondq/tengri/shim/Shim.yaml`; `NotRestartableException` deleted from `java/tengri-java-api/src/main/java/com/diamondq/tengri/shim/` and dropped from `Shim`; the `throws` clauses and imports of `JarShim`, `EmbeddedShim`, `HttpShim` and `ProcessShim` and the catches of `TengriImpl` (no shim raised it, and `JP-D17` and `JX-D11` need no code); the tests `eo_d45_*` in `ShimChangesTest` (`java/tengri-java-schema-generator`); `manual/contract-schema-mappings.md` loses the error (the pages `jar-components.md`, `http-binding.md` and `process-binding.md` never named it).
- *Manual:* `manual/contract-schema-mappings.md`

Coverage rows:
| `EO-D45` | `JH-I86` | `eo_d45_*` |

### JH-I87 The fake component of the test support

Summary: JH-I87 Status: done Blocked By: Desc: `FakeComponent` makes a scripted, recording proxy over the interface of any contract.

- *Covers:* `JH-D67`
- *Deliverables:*
  - Code: `FakeComponent` in `tengri-java-test-support`, with the scripts of point 2 of `JH-D67`
  - Unit tests: a value, an error, a block and its release, the recorded calls, an unscripted method, and a method that returns a component or an `Any` (`jh_d67_*`)
  - Manual: `manual/test-support.md` (a new page), with how a host chooses the implementation (the `Manual:` field of `JH-I53`)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I80`
- *Evidence:* `FakeComponent<T>` (`FakeComponent.of(Contract.class)`, `proxy()`, `returns`, `throwing`, `blocking` with a `Block` that has `awaitEntered` and `release`, `calls()`, `calls(method)`) in `tengri-java-test-support`, which depends on the API only; `FakeComponentTest` `jh_d67_value`, `jh_d67_error`, `jh_d67_blockAndRelease`, `jh_d67_recordedCalls`, `jh_d67_unscriptedMethodFailsWithItsName`, `jh_d67_componentAndAnyResultsAreTheScriptedValues`, `jh_d67_badScripts`; `manual/test-support.md` is new; `./mvnw.cmd -q install` passes for the whole reactor
- *Known gaps:*
- *Manual:* `manual/test-support.md`

Coverage rows:
| `JH-D67` | `JH-I87` | `jh_d67_*` |

### JH-I88 The conformance test of the test support

Summary: JH-I88 Status: done Blocked By: Desc: `ComponentConformanceTest<T>` is a JUnit 5 base class that a component author subclasses to run the checks that hold for every component.

- *Covers:* `JH-D67`
- *Deliverables:*
  - Code: the base class in `tengri-java-test-support` and its checks, with a compile dependency on JUnit 5; the list of checks is fixed in this item from `JH-D67` point 3
  - Unit tests: the base class run on a good component passes, and on a component that breaks each rule fails the matching check; the run across the shims is in `tengri-java-integration-test` (`jh_d67_*`)
  - Manual: `manual/test-support.md`
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I84`, `JH-I87`
- *Evidence:* `ComponentConformanceTest<T>` in `tengri-java-test-support` (a compile dependency on `junit-jupiter-api`, still the API only otherwise) with the eight checks `badConfigIsConfigInvalid`, `proxyAndInstanceIdStayAcrossRestart`, `proxyAndInstanceIdStayAcrossReconfigure`, `restartWorksWithARunningCall`, `failedRestartRemovesTheInstance`, `callAfterStopFails`, `handleStopsOnlyWhatItStarted` and `dependencyGivesTheProxyOfADeclaredEntry`; the subclass gives `contract()`, `create(config)`, `validConfig()` and `call(instance)`, and may give `entries()`, `invalidConfig()`, `runningCall()`, `dependency()` and `open(...)`; a check that needs what the subclass does not give is skipped by a JUnit assumption. In `tengri-java-integration-test`: `ConformanceChecksTest` `jh_d67_every_check_passes_on_a_component_that_obeys_the_rules` and one `jh_d67_*` test for each rule on a broken component or a spoofed host (`SpoofHost`), and the runs `EmbeddedWorkerConformanceTest` and `JarWorkerConformanceTest` (the checks of the JAR run that need the factory of the check are skipped, and the running-call check waits for `JT-I15`); `manual/test-support.md`; `./mvnw.cmd -q install` passes for the whole reactor
- *Known gaps:*
- *Manual:* `manual/test-support.md`

Coverage rows:
| `JH-D67` | `JH-I88` | `jh_d67_*` |

### JH-I89 A failed discover fails the call that lists the candidates

Summary: JH-I89 Status: done Blocked By: Desc: A shim whose `discover` raises `DiscoverFailed` fails the `find` or `acquire` call with an error that names the shim, and the host does not skip the shim or go on to the next one.

- *Covers:* `EO-D50`
- *Deliverables:*
  - Code: the host lets the `DiscoverFailed` of a shim fail the `find` or `acquire` call that lists the candidates, wrapped in an error that names the shim and has the `DiscoverFailed` as its cause; where the host now skips the shim and reports it, that goes
  - Unit tests: a shim whose `discover` raises `DiscoverFailed` fails `find` and `acquire`, the error names the shim and carries the cause, and a second shim is not asked (`eo_d50_*`); the existing test that expects the shim to be skipped changes (to list in the Evidence)
- *Done when:*
  - `./mvnw.cmd -q install` passes for the host
- *Implementation Item Dependencies:* `JH-I76`
- *Evidence:* `TengriImpl.candidates()` (used by `acquire`) already wraps the `DiscoverFailed` of a shim in a `TengriException` that names the shim and has it as the cause, and stops at the first failing shim; there was no skip-and-report path and no test that expected one, so no code and no existing test changed. New `DiscoverFailedTest` in `tengri-java-impl` (`eo_d50_*`): `acquire` with `ALWAYS`, `IF_NONE` and with a config fails with the shim name and the cause, and the second shim gets no `discover`, `describe` or `start`; `find` does not call `discover`. `./mvnw.cmd -q install` passes.
- *Known gaps:*
- *Manual:* none: the manual pages of the shims already say that `discover` raises for a fault

### JH-I90 A failed start releases what it took, and reconfigure fills dependencies

Summary: JH-I90 Status: done Blocked By: Desc: The host stops an instance that fails the check of its contract class, stops the providers it started for a consumer whose start fails, and fills a declared dependency on `reconfigure` as it does on `start`.

- *Covers:* `EO-D51`
- *Deliverables:*
  - Code: an instance that started but is refused by the check of `JH-D55` is stopped before the error is raised and is not left in `running()`; when a component fails to start, the providers that the host started to fill its declared dependencies for that start are stopped and the ones that already ran stay; `reconfigure` fills a declared dependency that the new config leaves out as `start` does, a value of the caller wins, and a failure keeps the old object and config
  - Unit tests: `eo_d51_*`: the refused instance is not in `running()`; a consumer whose start fails stops the providers it started and not one that already ran; `reconfigure` fills an entry, keeps a value of the caller, raises `ConfigInvalid` for a missing provider and keeps the old object and config
- *Done when:*
  - `./mvnw.cmd -q install` passes for the host
- *Implementation Item Dependencies:* `JH-I77`, `JH-I78`
- *Evidence:* in `TengriImpl` (`java/tengri-java-impl`): `startReserved` stops the providers that `fillDependencies` started when the config check, the shim start or a filter mismatch fails, and the instance that `resultOf` refuses (JH-D55) is stopped through `stopInstance` before the error is raised; `reconfigureInstance` now calls `fillDependencies`, records the new edges, and stops the providers that it started when it fails before the shim accepts the config; `stopProviders` stops them last started first. A provider counts as started by the call when the acquire says it started it (`Acquired.started`), not by comparing start orders. A start that gives no instance (a failing shim start, a filter mismatch or the refused instance) ends the handles that it made. New `FailedStartTest` (`eo_d51_*`, 10 tests) and a `wrong`/`failReconfigure` option in `DepShim` of `DeclaredDependencyTest`. The existing `jh_d55_a_contract_class_of_another_loader_*` test in `ContractLoaderTest` (`tengri-java-integration-test`) expected the refused instance to stay running and `find` to meet the mismatch; it now expects `find` to return an empty list. `./mvnw.cmd -q install` passes.
- *Known gaps:*
- *Manual:* none: the cleanup of a failed start changes no documented behaviour

### JH-I91 A component gets the proxy of a declared dependency from its handle

Summary: JH-I91 Status: done Blocked By: Desc: `TengriHandle` has `dependency(entry, Class)`, which gives the proxy of the instance that an `instance` entry of the current config names.

- *Covers:* `JH-D68`
- *Deliverables:*
  - Code: `<T> T dependency(String entry, Class<T> contract)` on `TengriHandle` and its implementation, which reads the current config of the instance of the handle (the value of the caller or the one the host filled, `EO-D42`), raises `TengriInvalidCallException` for an entry that is not an `instance` entry of the component or a class that is not its contract, and gives the proxy of the new value after a `reconfigure`; the value in `ComponentConfig` stays the instance id as text
  - Unit tests: `jh_d68_*`: the proxy of a value of the caller and of a filled one, the two invalid calls, a `reconfigure` that changes the value, a stopped provider whose next call raises the error of an instance that is gone; a consumer of the jar shim and one of the embedded shim read it in `attach` (in `tengri-java-integration-test`)
  - Manual: `manual/jar-components.md` and `manual/embedded-components.md` say how a component gets the proxy of a dependency
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I77`
- *Evidence:* `TengriHandle.dependency(entry, contract)` in `java/tengri-java-api`, implemented by `HandleState` in `TengriImpl`: it reads the entries and the config that the shim gave the handle through the new `TengriHandleControl.bind(entries, config)`, checks the entry (an `instance` entry of the component) and the class (an interface whose `@Contract` is the `contractId` of the entry) and raises `TengriInvalidCallException` otherwise, and gives the proxy from `instanceById` (an instance that is gone raises `IllegalStateException`; an entry with no value gives null). `JarShim` and `EmbeddedShim` call `bind` before `attach`, before `reconfigure` in place, and go back to the old config (`rebind`) when a reconfigure or restart does not commit. Tests: `jh_d68_*` in `DeclaredDependencyTest` (`tengri-java-impl`, 7 tests) and `DependencyHandleTest` in `tengri-java-integration-test` (6 tests: a jar and an embedded consumer read it in `attach`, a value of the caller, a reconfigure in place and one that makes a new object, a stopped provider), with the consumers `ProxyConsumer` and `InPlaceProxyConsumer`. Manual sections in `manual/jar-components.md` and `manual/embedded-components.md`. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/jar-components.md`, `manual/embedded-components.md`

### JH-I92 The temp folders of ComponentJars are outside the folder that the JAR shim scans

Summary: JH-I92 Status: done Blocked By: Desc: `ComponentJars` makes its temporary folders outside the jar folder, so that the Tengri JAR shim does not scan them.

- *Covers:* none (a defect of the test helper, with no decision behind it; found as point 9 of `P-C39`)
- *Deliverables:*
  - Code: `ComponentJars` in `tengri-java-test-support` puts its temporary folders beside the jar folder and not inside it
  - Unit tests: a test that builds a component JAR and checks that the jar folder holds only JAR files
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I80`
- *Evidence:* `ComponentJars` now creates its `src` and `out` folders in the parent of the jar folder (the system temp folder when the jar folder has no parent); the test `ComponentJarsTest.jarFolderHoldsOnlyJars` (new `junit5` profile marker in `tengri-java-test-support`) builds a JAR and checks that the jar folder holds only that JAR; `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* none: a test helper

### JH-I93 The handle resolves a dependency when the config is bound

Summary: JH-I93 Status: done Blocked By: Desc: The handle takes the proxy of each valued `instance` entry when the config is bound, so a provider that stops later still gives its proxy, and an entry with no value gives null.

- *Covers:* `JH-D70`
- *Deliverables:*
  - Code: `TengriHandleControl.bind` resolves the proxy of every `instance` entry that has a value, while the provider runs, and `dependency` gives that proxy until the next bind; the lookup at the call of `dependency` goes; an entry with no value gives null; the javadoc of `dependency` and `manual/jar-components.md` and `manual/embedded-components.md` say so
  - Unit tests: `jh_d70_*`: a provider that stops before the first `dependency` call still gives its proxy and the next call raises the error of an instance that is gone; an entry with no value gives null; a rebind after a `reconfigure` gives the proxy of the new value; the existing `jh_d68_*` test of a stopped provider changes (to list in the Evidence)
  - Manual: `manual/jar-components.md` and `manual/embedded-components.md`
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I91`
- *Evidence:* `HandleState.bind` in `TengriImpl` resolves the proxy of each valued `instance` entry (a provider already gone gives a marker that raises the gone error) and `dependency` reads it; `DeclaredDependencyTest` `jh_d70_a_provider_that_stopped_before_the_first_call_still_gives_its_proxy` (replaces `jh_d68_a_provider_that_has_stopped_is_an_instance_that_is_gone`), `jh_d70_an_entry_with_no_value_gives_null`, `jh_d70_a_rebind_after_a_reconfigure_gives_the_proxy_of_the_new_value`; the error of the next call through the proxy is checked by `DependencyHandleTest` `jh_d68_a_stopped_provider_raises_the_error_of_an_instance_that_is_gone_on_the_next_call`; `./mvnw.cmd -q install` passes for the whole reactor
- *Known gaps:*
- *Manual:* `manual/jar-components.md`, `manual/embedded-components.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `EO-D39` | `JH-I76` | `eo_d39_*` |
| `EO-D40` | `JH-I75` | `eo_d40_*` |
| `EO-D41` | `JH-I74` | `eo_d41_*` |
| `EO-D42` | `JH-I77` | `eo_d42_*` |
| `ES-D37` | `JH-I77` | `es_d37_*` |
| `JH-D51` | `JH-I74` | `jh_d51_*` |
| `JH-D58` | `JH-I74` | `jh_d51_*` |
| `JH-D59` | `JH-I76` | `jh_d59_*` |
| `JH-D52` | `JH-I75` | `jh_d52_*` |
| `JH-D57` | `JH-I75` | `jh_d57_*` |
| `JH-D53` | `JH-I78` | `jh_d53_*` |
| `JH-D54` | `JH-I76` | `jh_d54_*` |
| `JH-D55` | `JH-I79` | `jh_d55_*` |
| `JH-D56` | `JH-I80` | `jh_d56_*` |
| `JH-D61` | `JH-I81` | `jh_d61_*` |
| `JH-D62` | `JH-I81` | `jh_d62_*` |
| `JH-D63` | `JH-I81`, `JH-I82` | `jh_d63_*` |
| `JH-D64` | `JH-I82` | `jh_d64_*` |
| `JH-D65` | `JH-I82` | `jh_d65_*` |
| `EO-D34` | `JH-I73` | `eo_d34_*` |
| `EO-D36` | `JH-I73` | `eo_d36_*` |
| `ES-D36` | `JH-I73` | `es_d36_*` |
| `JH-D49` | `JH-I73` | `jh_d49_*` |
| `JH-D50` | `JH-I73` | `jh_d50_*` |
| `JH-D48` | `JH-I70` | `jh_d48_*` |
| `ES-D29` | `JH-I63`, `JH-I64` | `es_d29_*` |
| `ES-D30` | `JH-I62`, `JH-I65`, `JH-I68` | `es_d30_*` |
| `ES-D31` | `JH-I63`, `JH-I65` | `es_d31_*` |
| `ES-D32` | `JH-I64` | `es_d32_*` |
| `ES-D33` | `JH-I64` | `es_d33_*` |
| `ES-D34` | `JH-I65` | `es_d34_*` |
| `ES-D35` | `JH-I66` | `es_d35_*` |
| `JH-D45` | `JH-I63`, `JH-I65` | `jh_d45_*` |
| `JH-D46` | `JH-I67`, `JH-I68`, `JH-I69`, `JH-I72` | `jh_d46_*` |
| `JH-D47` | `JH-I65` | `jh_d47_*` |
| `EO-D33` | `JH-I61` | `eo_d33_*` |
| `EO-D21` | `JH-I27` | `eo_d21_*` |
| `EO-D32` | `JH-I57`, `JH-I58`, `JH-I59` | none |
| `ES-D27` | `JH-I58` | `es_d27_*` |
| `JE-D1` | `JH-I26` | `je_d1_*` |
| `JE-D2` | `JH-I26` | `je_d2_*` |
| `JH-D22` | `JH-I26` | `jh_d22_*` |
| `JH-D1` | `JH-I1` | none |
| `JH-D3` | `JH-I1` | none |
| `JH-D8` | `JH-I1` | none |
| `JH-D4` | `JH-I2` | `jh_d4_*` |
| `JH-D5` | `JH-I2` | `jh_d5_*` |
| `JH-D6` | `JH-I2` | `jh_d6_*` |
| `JH-D7` | `JH-I2` | `jh_d7_*` |
| `JH-D14` | `JH-I2` | `jh_d14_*` |
| `EO-D3` | `JH-I2` | `eo_d3_*` |
| `EO-D9` | `JH-I2` | `eo_d9_*` |
| `ES-D11` | `JH-I14` | `es_d11_*` |
| `EO-D10` | `JH-I15` | `eo_d10_*` |
| `EO-D12` | `JH-I15` | `eo_d12_*` |
| `EO-D14` | `JH-I16`, `JH-I17` | `eo_d14_*` |
| `EO-D15` | `JH-I16`, `JH-I17` | `eo_d15_*` |
| `ES-D13` | `JH-I16` | `es_d13_*` |
| `ES-D1` | `JH-I3` | `es_d1_*` |
| `ES-D2` | `JH-I4` | `es_d2_*` |
| `ES-D3` | `JH-I5` | `es_d3_*` |
| `ES-D4` | `JH-I6` | `es_d4_*` |
| `ES-D5` | `JH-I7` | `es_d5_*` |
| `ES-D6` | `JH-I8` | `es_d6_*` |
| `ES-D7` | `JH-I9` | `es_d7_*` |
| `ES-D8` | `JH-I10` | `es_d8_*` |
| `ES-D9` | `JH-I11` | `es_d9_*` |
| `ES-D10` | `JH-I12` | `es_d10_*` |
| `JH-D11` | `JH-I13` | `jh_d11_*` |
| `JH-D12` | `JH-I4` | `jh_d12_*` |
| `JH-D13` | `JH-I10` | `jh_d13_*` |
| `ES-D12` | `JH-I12` | `es_d12_*` |
| `JH-D15` | `JH-I12` | `jh_d15_*` |
| `JH-D17` | `JH-I18` | `jh_d17_*` |
| `JH-D16` | `JH-I19` | `jh_d16_*` |
| `JH-D18` | `JH-I19` | `jh_d18_*` |
| `JH-D19` | `JH-I19` | `jh_d19_*` |
| `JH-D20` | `JH-I19`, `JH-I22` | `jh_d20_*` |
| `EO-D17` | `JH-I21` | `eo_d17_*` |
| `EO-D18` | `JH-I19` | `eo_d18_*` |
| `EO-D16` | `JH-I20` | `eo_d16_*` |
| `ES-D14` | `JH-I23` | `es_d14_*` |
| `EO-D19` | `JH-I24` | `eo_d19_*` |
| `JH-D21` | `JH-I24` | `jh_d21_*` |
| `EO-D20` | `JH-I25` | `eo_d20_*` |
| `EO-D22` | `JH-I29`, `JH-I30` | none |
| `JH-D23` | `JH-I29`, `JH-I30` | none |
| `JH-D24` | `JH-I31` | `jh_d24_*` |
| `ES-D15` | `JH-I32`, `JP-I14`, `JX-I14` | `es_d15_*` |
| `JH-D25` | `JH-I32` | `jh_d25_*` |
| `JH-D26` | `JH-I33`, `JH-I34` | `jh_d26_*` |
| `JH-D27` | `JH-I35` | `jh_d27_*` |
| `ES-D16` | `JH-I36` | `es_d16_*` |
| `ES-D17` | `JH-I36` | `es_d17_*` |
| `JH-D28` | `JH-I36` | `jh_d28_*` |
| `ES-D19` | `JH-I37` | `es_d19_*` |
| `JH-D30` | `JH-I37`, `JH-I71` | `jh_d30_*` |
| `ES-D21` | `JH-I38`, `JH-I39` | `es_d21_*` |
| `ES-D22` | `JH-I38` | `es_d22_*` |
| `JH-D33` | `JH-I38`, `JH-I39` | `jh_d33_*` |
| `ES-D23` | `JH-I40` | `es_d23_*` |
| `JH-D32` | `JH-I40` | `jh_d32_*` |
| `JH-D35` | `JH-I46`, `JE-I6`, `JT-I6`, `JP-I16`, `JX-I16` | `jh_d35_*` |
| `ES-D28` | `JH-I41`, `JH-I60` | `es_d28_*` |
| `JH-D43` | `JH-I41`, `JH-I60`, `JH-I61` | `jh_d43_*` |
| `JH-D44` | `JH-I61` | `jh_d43_*` |
| `ES-D24` | `JH-I42` | `es_d24_*` |
| `EO-D23` | `JH-I43`, `JE-I3`, `JT-I3`, `JP-I9`, `JX-I9` | `eo_d23_*` |
| `EO-D24` | `JH-I43` | `eo_d24_*` |
| `EO-D29` | `JH-I47` | `eo_d29_*` |
| `JH-D36` | `JH-I48`, `JE-I7`, `JT-I7`, `JP-I12` | `jh_d43_*` |
| `JH-D37` | `JH-I1`, `JH-I52`, `JH-I53`, `JH-I54` | `jh_d37_*` |
| `JH-D38` | `JH-I53` | `jh_d37_*` |
| `JH-D39` | `JH-I53` | `jh_d37_*` |
| `ES-D20` | `JH-I44` | `es_d20_*` |
| `EO-D35` | `JH-I42`, `JH-I44`, `JE-I4`, `JT-I4`, `JP-I10`, `JX-I10`, `JH-I73` | `eo_d35_*` |
| `EO-D26` | `JH-I44`, `JE-I4`, `JT-I4` | `eo_d26_*` |
| `JH-D31` | `JH-I44` | `jh_d31_*` |
| `JH-D34` | `JH-I45` | `jh_d34_*` |
| `ES-D25` | `JH-I49`, `JH-I51` | `es_d25_*` |
| `ES-D26` | `JH-I49`, `JH-I50`, `JH-I51` | `es_d26_*` |
| `JH-D40` | `JH-I55` | `jh_d40_*` |
| `JH-D41` | `JH-I56`, `JT-I8`, `JE-I8` | `jh_d41_*` |
| `JH-D42` | `JH-I56`, `JT-I8`, `JE-I8` | `jh_d42_*` |
| `ES-D38` | `JH-I83` | `es_d38_*` |
| `EO-D43` | `JH-I83` | `eo_d43_*` |
| `JH-D66` | `JH-I83`, `JH-I84`, `JH-I85` | `jh_d66_*` |
| `EO-D44` | `JH-I84` | `eo_d44_*` |
| `JH-D71` | `JH-I84` | `jh_d71_*` |
| `EO-D45` | `JH-I86` | `eo_d45_*` |
| `EO-D46` | `JH-I85` | `eo_d46_*` |
| `JH-D67` | `JH-I87`, `JH-I88` | `jh_d67_*` |

| `EO-D50` | `JH-I89` | `eo_d50_*` |
| `EO-D52` | `JT-I19`, `JP-I25`, `JX-I29` | `eo_d52_*` |
| `EO-D51` | `JH-I90` | `eo_d51_*` |
| `JH-D68` | `JH-I91` | `jh_d68_*` |
| `JH-D69` | `JE-I18`, `JT-I20` | `jh_d69_*` |
| `JH-D70` | `JH-I93` | `jh_d70_*` |
