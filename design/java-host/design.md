# Host

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JH-D1** *(approved; settles P-C4 question 1)* **Java 21 or later, virtual threads allowed.**
  The minimum Java version of tengri is 21. The concurrency of component calls may use virtual threads.

- **JH-D2** *(superseded; by JH-D37)* **A DiamondQ multi-module Maven build.** Archived: see archive.md.

- **JH-D3** *(approved; settles P-C4 question 7)* **Packages are under com.diamondq.tengri.**
  The Java packages and modules of tengri are named `com.diamondq.tengri.*`.

- **JH-D4** *(approved; settles P-C4 question 3)* **The host does not choose a module system.**
  The Java host part is as agnostic as possible about how components are packaged and loaded. Whether a component uses the
  Java module system, OSGi or the plain class path, and what class-loader isolation it gets, is decided by each shim.

- **JH-D5** *(approved; settles P-C4 question 4)* **Discovery is provided by the shims.**
  The rule of medialy that forbids `ServiceLoader` and a scan of the class path does not apply to tengri. How components
  are found is decided by each shim (`P-C2` requirement 6).

- **JH-D6** *(approved; settles P-C4 question 4; modified by JH-D16)* **A Java host builds a Tengri object.**
  A Java host builds an object with a builder and passes it around, and gets a `ComponentFinder` for a contract
  from that object. There is no global state.

- **JH-D7** *(approved; settles P-C4 question 6; modified by JH-D28)* **Tengri's own errors are unchecked in Java.**
  An error that tengri itself raises (an invalid call, an unknown method) is a `RuntimeException`. Whether the errors
  that a contract declares are checked is set by the schema (`P-C3`), and Java honours it.

- **JH-D8** *(approved; modifies JH-D37; revised 2026-12-28)* **Maven group ids follow the folders.**
  This modifies `JH-D37`. The core API module is in `java/` and has the group id `com.diamondq.tengri.java`. The shim
  modules are in `java/shims/` and have the group id `com.diamondq.tengri.java.shims`. The other modules and the poms
  of the reactor keep the group id `com.diamondq.tengri`. The Java packages are not changed (`JH-D3`).

- **JH-D9** *(superseded; by JH-D37)* **Java artifact ids start with tengri-java.** Archived: see archive.md.

- **JH-D10** *(superseded; by JH-D37)* **A module folder is named for its artifact id.** Archived: see archive.md.

- **JH-D11** *(approved)* **A command line for the schema generator.**
  The schema generator module can be run from the command line. It takes the contract schema file (YAML, `ES-D1`), the
  root folder of the output and the Java package name, and writes the generated Java source under the root, in the
  folders of the package. A schema that is refused makes the command fail with a non-zero exit code and a message
  that names the fault.

- **JH-D12** *(approved; modified by JH-D33)* **The type expressions of the schema and their Java types.**
  A type is written in a schema as a string (`ES-D2`). The names are case-sensitive.
  1. The primitives are `bool` (Java `boolean`), `int` (a 64-bit integer, Java `long`) and `float` (a 64-bit float,
     Java `double`); `text` is a Java `String` and `bytes` is a Java `byte[]`. In a list, a map or an optional value
     the boxed type is used.
  2. A list is `[T]` (Java `List<T>`), a map is `{text: T}` (Java `Map<String, T>`; the key is always text) and an
     optional value is `T?` (the Java type of `T`, null when absent). They nest, so `[{text: Color?}]` is valid.
  3. A name in UpperCamelCase is a reference to an enum or record that the schema declares; an unknown name is
     refused. A declared enum or record may not be named like a primitive.
  4. A union (`A | B`) and a generic (`Name<T>`) are refused with a message that names the type and its position.

- **JH-D13** *(approved)* **The file reference type in a schema and in Java.**
  This adds a primitive to the list of `JH-D12` point 1, for the file reference of `ES-D8`. It is written `file` in a
  schema, it is a Java `java.nio.file.Path` (the boxed type is the same, as `Path` is a class), and it is distinct from
  `bytes` (`byte[]`): the two are never interchangeable. A declared enum or record may not be named `file`. It follows
  the other rules of `JH-D12`: it may be listed, held in a map value or made optional (`file?`).

- **JH-D14** *(approved; settles P-C2 question 9; modified by ES-D12, JH-D20)* **The Java ComponentFinder is generic in the contract.**
  In Java the finder is `interface ComponentFinder<T>`, where `T` is the contract, and its method is
  `List<T> select(String filter)` (`EO-D9`, `ES-D11`). The host gets a finder for a contract from the Tengri
  object (`JH-D6`) by naming the interface class.

- **JH-D15** *(approved; modifies JH-D37; modified by EO-D16, JH-D46; revised 2026-12-28)* **The contract schemas of tengri are in a module of their own.**
  This modifies `JH-D37`. The reactor has one more module, `tengri-schemas`, in the folder `tengri-schemas` at the
  root of the repository, with the group id `com.diamondq.tengri`. It is not part of the Java tree, so its artifact id
  does not start with `tengri-java` (`JH-D37`). It holds the contract schemas that tengri itself defines (the shim contract and the `ComponentFinder`, `ES-D10`) as YAML files (`ES-D1`) in `src/main/resources`, so that a
  language binding, a test or a tool reads them from the class path, and it holds no code.

- **JH-D16** *(approved; modifies JH-D6; modified by JH-D19)* **The host takes shims.**
  `TengriComponentSource` is replaced by the shim contract (`P-C6`), and no adapter is kept. The builder of the
  Tengri object (`JH-D6`) takes shims. A `ComponentFinder` finds the components of its contract through `discover` and
  `describe` of each shim, selects them by their capability values, starts an instance with `start` and returns the
  instance that `resolve` of the shim gives (`JH-D17`).

- **JH-D17** *(approved)* **A Java shim also has a Java-only contract.**
  `Shim` is written in YAML for every language, and an instance in it is only an id. A Java interface in
  `tengri-java-core`, outside the YAML, extends `Shim` with `Object resolve(InstanceRef instance)`, which
  returns the Java object of the component that the instance runs, and every shim that serves a Java host implements it. It
  raises `InstanceNotFound` for an instance that is gone.

- **JH-D18** *(approved; modifies EO-D15; modified by EO-D19)* **The host checks the required config entries.**
  The host checks the required config entries before it calls a shim, so that no shim and no component has to (`P-C6`):
  1. Before `configShim`, it checks the config against the entries of `describeShim`. Before `start` and `reconfigure`,
     it checks the config against the entries of `describe` of the component.
  2. An entry that is required, has no default and has no value in the config is an error: the host raises
     `ConfigInvalid`, which names the entry, and does not call the shim.
  3. A shim may still raise `ConfigInvalid` for a value that is not valid, which the host does not check. The shim's own
     start of an instance, such as an auto start (`JT-D5`), is not made by the host and is not checked by it.

- **JH-D19** *(approved; modifies JH-D37 and JH-D16; modified by JH-D22, JH-D40; revised 2026-12-28)* **The Tengri object makes the two always-available shims.**
  This modifies `JH-D37` and `JH-D16` (`P-C6`):
  1. The builder of the Tengri object takes the `ShimConfig` of the Tengri JAR shim (its `folder`), and no shim
     object. `build()` makes the embedded shim and the Tengri JAR shim, checks their configs (`JH-D18`) and calls
     `configShim`; a `ConfigInvalid` becomes an unchecked `TengriException` with that cause.
  2. The Tengri object, in the core API, makes these two shims itself: the one exception to the rule of `JH-D37` that
     the core API does not depend on a shim. A shim module depends on the core API, so the core API declares no Maven
     dependency on one: it loads the shim classes by name, and their jars must be on the class path. A test of the core
     API gives it a fake `JavaShim` through an internal method.
  3. The host gives each instance an `instanceId` that is unique over its shims (the name of the shim and the id that
     the shim made) and strips the name before it calls the shim, so `stop` and `reconfigure` reach the shim that
     made the instance. `stop` of an unknown instance raises no error (`EO-D14` point 4).
  4. The Tengri object has `reconfigure(InstanceRef, ComponentConfig)`, which checks the config (`JH-D18`) and calls
     the shim.
  5. The embedded shim has no design yet, so until it has one the Tengri object makes only the Tengri JAR shim.

- **JH-D20** *(approved; modifies JH-D14; modified by JH-D40)* **The Java finder, the contract id and the start policy.**
  This modifies `JH-D14`, as the Java form of `EO-D18` (`P-C6`), in the package `com.diamondq.tengri` of the core API:
  1. A contract `T` carries the annotation `@Contract("Greeter")` with its YAML contract id
     (`ES-D6`), which does not depend on the Java name or package. The schema generator writes it on the contracts
     that it generates. `finder(Class<T>)` of the Tengri object (`JH-D6`) raises `TengriInvalidCallException` for a
     class with no annotation, and the host matches `ComponentRef.contractId` to the id of the annotation.
  2. `ComponentFinder<T>` has `List<InstanceEntry<T>> find(String filter)`,
     `Optional<InstanceEntry<T>> get(String filter, StartPolicy policy)`, the same with a `ComponentConfig`
     parameter, and `void stop(InstanceRef instance)`. `InstanceEntry<T>` is a record of `InstanceRef instance`
     and `T component`, the instance that `resolve` (`JH-D17`) gives. `StartPolicy` is the enum `NEVER`, `ALWAYS`,
     `IF_NONE`.

- **JH-D21** *(approved)* **The Java host and the Configuration stores.**
  This is the Java form of `EO-D19` (`P-C8`):
  1. The Java `ConfigSource` contract is generated from `ConfigSource.yaml` (`ES-D14`) into the core API, as the
     shim contract is.
  2. The builder of the Tengri object has `configurationLookup(boolean)`, true by default. With it true, the Tengri
     object finds the `ConfigSource` instances through the shims and queries them as `EO-D19` says.
  3. The lookup is part of the host's check of the config, so a start that a shim makes itself (an auto start,
     `JT-D5`) does not use it.

- **JH-D22** *(approved; modifies JH-D19)* **The Tengri object makes the embedded shim.**
  This modifies `JH-D19` (`P-C11`):
  1. Point 5 of `JH-D19` is dropped. `build()` makes the embedded shim (`JE-D2`) as well as the Tengri JAR shim, and
     the builder takes the embedded components (`JE-D1`).
  2. The embedded shim comes first, so `find` lists the embedded instances first. A component id that is in both shims is
     no clash, because the instance id carries the name of the shim (`JH-D19` point 3).

- **JH-D23** *(approved)* **Deploying and starting a release.**
  This settles how the process of `EO-D22` deploys (`P-C12`):
  1. A leaf project does not inherit `distributionManagement` from `master-parent`. The root POM declares it: the
     release repository `https://nexus.diamondq.com/repository/maven-public-releases/` (server id `dq-release`) and
     the snapshot repository `https://nexus.diamondq.com/repository/maven-public-snapshots/`. The deploy uses the plain
     `maven-deploy-component`: there is no `profiles/nexus-deploy` marker and no staging component.
  2. The workflows read these GitHub repository secrets: `NEXUS_USERNAME` and `NEXUS_PASSWORD` for the Nexus servers,
     and `GPG_PRIVATE_KEY` and `GPG_PASSPHRASE` for signing. The workflow writes a `settings.xml` and imports the key
     at run time. The repository owner sets the secrets.
  3. A release is started by hand (`workflow_dispatch`) with the version as input. The tag `vX.Y.Z` is made only after
     the deploy succeeded.

- **JH-D24** *(approved; see JP-D13; modified by JP-D14)* **A shim that needs another component is given the Tengri object.**
  `JP-D13` has the HTTP shim ask the `ComponentFinder` for a service, but a shim is made by name with no parameters
  (`JH-D19`) and has no finder. The proposal:
  1. The core API has the contract `TengriAware` with one method, `attach(Tengri tengri)`. After `build()` has made
     the shims, and before it calls `configShim`, the Tengri object calls it on each shim that implements it.
  2. The shim gets the finder with `tengri.finder(Class)`, so it finds the instances that run and starts one in the
     normal way (`EO-D14` point 8). The class is the `Service` that the host generated from `tengri-schemas`
     (`JH-D15`); the HTTP shim module depends on it, the core API does not.
  3. A `requires` entry is matched by the capability `componentId`, which the host adds to the values of every instance
     (`EO-D17`): the filter is `(componentId=<id>)`, so that `acquire` with `StartPolicy.IF_NONE` (a shared entry) or
     `ALWAYS` (`shared: false`) gives the instance.

- **JH-D25** *(approved; revised 2026-12-28)* **Rules are checked in Java by a CEL engine of the core API.**
  This is the Java side of `ES-D15` (`P-C13` request 1):
  1. `tengri-java-core` carries a CEL engine (`cel-java`) and a checker that takes a rule list and a map of name to
     value, compiles each expression once per record type and evaluates it. `JH-D37` forbids only a dependency on a shim,
     so core may carry the engine.
  2. A generated record has a compact constructor that calls the checker with its components. A violated rule raises
     `TengriInvalidCallException`, whose message names the rule.
  3. The schema reader uses the same engine to type-check each expression against the field types.
  4. A Java value is a CEL value as follows: `long` an int, `double` a double, `boolean`, `String`, `List`, `Map` and
     `byte[]` their CEL types, a record the map of its fields, an enum its name, and an `any` the pair `{type, value}`
     (`JH-D32`). A null and an empty `Optional` are absent, so `has(field)` is false for both.

- **JH-D26** *(approved)* **The generator takes options, and writes an Optional on request.**
  The generator has had no option until now (`P-C13` request 3):
  1. `JavaGenerator.generate` takes an options record beside the schema and the package. With no options the output is as
     before. The CLI takes the flags `--optional=null|optional` and `--package-info=auto|never` (`JH-D27`) before its three
     positional arguments.
  2. With `optional`, a `T?` is `java.util.Optional<T>` in the components of a record, the fields of an error and the
     result of a method. The inner type is boxed (`int?` is `Optional<Long>`), and an optional element of a list or a
     map is an `Optional` too.
  3. A parameter that is optional stays nullable in both modes (`ES-D7`).
  4. The Javadoc of every optional component, field and parameter says "may be null" or "empty when absent".

- **JH-D27** *(approved)* **Generated code is marked for null with JSpecify.**
  The generated code assumes a package that is `@NullMarked` (`P-C13` request 3):
  1. Every parameter, component, field, result or element that can be null carries `org.jspecify.annotations.@Nullable`.
     The annotation is a type-use one, and the generator writes library types in full, so it goes inside the name
     (`java.lang.@Nullable String`, `java.util.List<java.lang.@Nullable Long>`, `byte @Nullable []`). With `optional`
     (`JH-D26`) it is only the optional parameters, and the message and the cause of an error (`JH-D28`).
  2. `org.jspecify:jspecify` is on the compile class path of the core API and of the generator tests that compile its
     output. A missing JSpecify at run time is harmless.
  3. `generate` returns a `package-info.java` with `@NullMarked` among the files. The CLI writes it only when the output
     folder has no `package-info.java` for that package, and leaves an existing one as it is. `--package-info=never`
     leaves it out, for a package whose `package-info.java` is in another source folder.

- **JH-D28** *(approved; modifies JH-D7)* **A generated error has a message, a cause and a family.**
  This is the Java side of `ES-D16` and `ES-D17`, and completes `JH-D7` (`P-C13` requests 2 and 9):
  1. The class of an error is not `final` when another error extends it, and it extends the class of its base. An error
     with no base extends `Exception` or `RuntimeException`, as its `checked` says.
  2. It has two public constructors: `(fields)`, with the declared message, and `(fields, @Nullable String message,
     @Nullable Throwable cause)`. The fields are those of the base first, then its own. A null message is the declared
     one, and a null cause is none. A protected constructor passes the message and the cause up to the base.
  3. The cause is set safely: the constructor calls `super(message)`, and then `initCause(cause)` only when the cause is
     not null, because `super(message, null)` counts as a cause and a later `initCause` fails.
  4. `public static final String MESSAGE` holds the declared message, for translation and for tools.
  5. The reader refuses an error field named `cause`, as well as the names of `Throwable` and `Object` methods and
     `message` (`ES-D17`).
  6. A shim that makes an error from the wire uses the constructor whose last parameter is a `Throwable`. No field can
     be one, so it is unambiguous.

- **JH-D29** *(superseded; by JH-D43)* **The generated interface and record of the capabilities of an instance.** Archived: see archive.md.

- **JH-D30** *(approved)* **An overload is a Java method, found by its schema name.**
  This is the Java side of `ES-D19` (`P-C13` request 5):
  1. The generated interface names a method by its `as:`, so two methods may share a Java name. Each method carries
     `@ContractMethod("<schema name>")`, an annotation of the core API beside `@Contract` (`JH-D20`). A method with
     no annotation uses its Java name, so code that was generated before still works.
  2. A proxy of a remote shim reads the schema name from the annotation and finds its binding with it.
  3. The generator refuses two overloads whose Java signatures are the same after erasure, such as `List<A>` and
     `List<B>`.
  4. The embedded shim and the JAR shim need nothing, because the instance implements the contract.

- **JH-D31** *(approved; modified by JH-D34, JH-D36, JH-D40, JH-D41, JH-D49; revised 2026-12-30)* **A returned instance in Java, and what the core API gives the shims.**
  This is the Java side of `ES-D20`, `EO-D35` and `EO-D26` (`P-C13` request 6):
  1. The generated method returns the contract itself, and `Optional<Contract>` with `optional` and an `instance(Name)?`
     result. A generated interface that has such a method carries the annotation `@ReturnsInstance` of the core API.
  2. The core API has `Tengri.instanceOf(Object)`, which gives the `InstanceRef` of an instance that the host
     knows, or empty. It decides `EO-D26`, and gives a caller the instance to stop.
  3. The core API has a proxy that the in-JVM shims put around the instance of a marked contract. It intercepts the
     marked methods, registers the child (`EO-D35`) and gives the caller the instance of the child. The shims hand
     the host the real object for a contract that is not marked.
  4. The host stops the children of an instance before it, and everything when it closes. `running()` lists the children
     with their `parentInstanceId`, and the finder's `find` and `acquire` skip them.

- **JH-D32** *(approved; modified by JH-D35)* **An any is an Object in Java, tagged by TengriAny.**
  This is the Java side of `ES-D23` (`P-C13` request 8):
  1. `any` is `java.lang.Object`, and `any?` is `@Nullable Object` (`java.util.Optional<Object>` with `optional`).
  2. The core API has `TengriAny`. It gives the tag of a Java value (`Long` is `int`, `Double` is `float`, `Boolean` is
     `bool`, `String` is `text`, `byte[]` is `bytes`, `Path` is `file`, a `List` is `[any]`, a `Map` is `{text: any}`,
     and a generated record or enum its name), refuses any other class, and checks a tag against a value. The shims use
     it to write and read the envelope.
  3. A generated record checks its `any` components in its compact constructor, with the rules (`JH-D25`).

- **JH-D33** *(approved; modifies JH-D12; revised 2026-12-29)* **A map keyed by an enum, and the filter on an enum.**
  This is the Java side of `ES-D21` and `ES-D22` (`P-C13` request 7):
  1. A map `{Name: T}` is `Map<Name, T>`, with `Name` the generated enum. `{text: T}` stays `Map<String, T>`.
  2. `CapabilityFilter` of the core API takes the capability types of a contract (`TYPES` of `JH-D43`) when it is
     given them, and then `>=` and `<=` are false on an enum capability. With no types it compares text as before. The
     finder of a contract gives its types.

- **JH-D34** *(approved; modifies JH-D31; modified by JH-D49, JH-D53; revised 2026-12-30)* **The host closes, and what the core API gives beyond instanceOf.**
  This settles `P-C14`:
  1. `Tengri` implements `AutoCloseable`. `close()` stops every running instance of every shim, the children of an
     instance before it (`EO-D35` point 3), then closes each shim that is `AutoCloseable`. An instance that fails to
     stop does not prevent the others from stopping: the failures are collected and raised at the end as one
     `TengriException`, with the others suppressed. A second `close()` does nothing.
  2. `Tengri.knownInstance(Object)` is public, next to `instanceOf` (`JH-D31` point 2): it gives the instance and the
     instance that the host hands out for it, which the shims in other modules need for `EO-D26`.
  3. A call on a stopped instance raises `IllegalStateException`, the Java error for an instance that is gone
     (`EO-D34` point 4).

- **JH-D35** *(approved; modifies JH-D32; modified by JH-D41; settles JH-Q3)* **The tag of an any is checked everywhere a value is made or called.**
  This completes `JH-D32` point 3:
  1. A generated error class checks its `any` fields in its constructor with the tag check of `TengriAny`, as a record
     does. It has no rules (`ES-D15` point 4), so no CEL is run. A bad value raises the invalid-call error.
  2. Every shim checks the tag of an `any` parameter and of an `any` result (also inside a list, a map, a record and an
     optional). The HTTP and process shims do it when they write and read the envelope, and the embedded and JAR shims do
     it on a direct call, so that a component behaves the same wherever it runs (`EO-D3`). The core API gives the shims
     the check.
  3. A record nested in another keeps its `any` fields as the pair `{type, value}` in the rules of the outer record
     (`JH-D25` point 4).

- **JH-D36** *(approved; modifies JH-D31; modified by JH-D43, JH-D49; settles JH-Q5; revised 2026-12-30)* **The core API asks an instance for its capabilities.**
  This adds to what the core API gives the shims (`JH-D31`), for `EO-D23`:
  1. The core API has one helper that asks an instance for the capabilities of its instance. It finds the
     `capabilities` method that takes the typed record of `JH-D43`, passes the values (the described ones, as `EO-D36`
     point 4 says), and returns the values of the instance. A failed or impossible call is
     `ComponentFailed`.
  2. The embedded, JAR and HTTP shims use it in place of a routine of their own. Their behaviour does not change.

- **JH-D43** *(approved; supersedes JH-D29; modifies JH-D36, JE-D4, JT-D8)* **A Java instance reports its capabilities through TengriCapabilityReporter.**
  This is the Java side of `ES-D28` and `EO-D33` (`P-C28`):
  1. The core API has `TengriCapabilityReporter<C>`, beside `TengriReconfigurable` and separate from it, with
     `C reported(C described) throws Exception`. `C` is the typed record of the contract. An answer of null means that
     the described values stand. An object may implement either interface, or both.
  2. The generated contract has no `capabilities` method. The generated record `<Contract>Capabilities` has
     `toValues()`, the static `fromValues(...)` (`TengriInvalidCallException` for a value of the wrong type, an enum
     name that the enum lacks or a broken rule) and the constant map `TYPES`, which the finder gives the filter
     (`JH-D33`). A capability of an enum type is that Java enum, and a list of an enum an unmodifiable `List<Enum>`.
  3. The helper of `JH-D36` checks the object with `instanceof TengriCapabilityReporter`, in place of the search for a
     method. It makes `C` with `fromValues`, calls `reported` and converts the answer with `toValues`. A failed or
     impossible call is `ComponentFailed`.
  4. The embedded and JAR shims ask through the helper where `JE-D4` and `JT-D8` point 3 say. The HTTP and process
     shims ask through the `report` entry of the binding (`EH-D10`, `EX-D15`).

- **JH-D44** *(approved)* **`JH-I61` changes the helper, and each shim item its own tests.**
  `JH-I61` makes the helper of `JH-D36` ask only through `TengriCapabilityReporter` (`JH-D43` point 3), so a shim whose
  tests still use a method `capabilities` of the contract gets no answer and fails them (the jar, embedded and HTTP
  shims; the process shim has its own search). Proposed:
  1. `JH-I61` changes the helper and its own tests only. Its "Done when" is that the API and the implementation have
     no search for a method `capabilities`, and that the tests of the API and of `tengri-java-impl` pass.
  2. The tests of the jar and the embedded shims move to the interface in `JT-I9` and `JE-I9`, those of the HTTP
     shim to the `report` entry in `JP-I17`, and those of the process shim in `JX-I17`. The full reactor passes again
     when the last of them is done, and each of them runs it as its own "Done when".
  3. Until then the shim modules that are not yet changed fail their capability tests. No code keeps the old search
     to avoid that.

- **JH-D45** *(approved; modifies JP-D10)* **The generator reads imports from a path and writes its own contracts.**
  This is the Java side of `ES-D29` to `ES-D31` (`P-C21`):
  1. The generator takes the contracts to generate and, apart from them, an ordered, repeatable search path of folders
     and `.zip` files that only resolves imports. An imported contract is never generated again: its classes come from
     the JAR of its library, so there is one Java type.
  2. The same contract id on two entries of the path is fine if the files are identical and an error if they differ.
     A zip is read in memory, and an entry whose path is absolute or has `..` is refused.
  3. The Java package of a contract is its namespace, a period and the contract name in lower case
     (`com.diamondq.tengri.shim`). The option that sets a package maps a contract id to a package, and a project that
     imports a contract built with such an option gives the same option.
  4. A type or an error of an imported contract is the class of the contract that declares it. The class of an error
     of `JP-D10` is `<package of the contract that declares it>.<name>Exception`.
  5. A reader of an enum raises the invalid-call error of `ES-D34`, and never `valueOf` of the language.

- **JH-D46** *(approved; modifies JH-D15)* **The tengri schemas are in one namespace and share ConfigEntryKind.**
  This is the use of `ES-D29` to `ES-D31` by the module `tengri-schemas` (`P-C21`):
  1. `Shim`, `ConfigSource` and `Service` are in the namespace `com.diamondq.tengri`, and a new types-only contract
     `Common` holds `ConfigEntryKind` and `ConfigEntryDescription`. The YAML is under the folders of the contract id
     (`com/diamondq/tengri/common/Common.yaml`), in `src/main/resources/schemas` and in the `schemas` zip.
  2. `Shim` and `ConfigSource` import `Common` and declare neither type. The generated Java has one
     `ConfigEntryKind` and one `ConfigEntryDescription`, and the conversion between the two copies in
     `Tengri.fillSettings` is removed.
  3. The contract ids change to the full id (`com.diamondq.tengri.shim.Shim`) in the descriptors, in the manifest
     headers of the Tengri JAR shim, in `@Contract`, in the host, the shims and the tests, with no alias (`EO-D22`).

- **JH-D49** *(approved; modifies JH-D31, JH-D34, JH-D36, JH-D42, JE-D4, JT-D8, JP-D17, JX-D11)* **The Java host has no child instance.**
  This is the Java side of `EO-D34`, `EO-D35` and `EO-D36` (`P-C26`):
  1. The proxy of `JH-D41` converts, at each call, an argument or a result that the host knows (`Tengri.knownInstance`),
     `this` included, into its proxy. A result of a component type that the host does not know raises `ComponentFailed`,
     and no shim registers it. This replaces `JH-D31` point 3, `JE-D4` point 2 and `JT-D8` point 2.
  2. No instance stops because another one stops or restarts: `JH-D31` point 4, the stopping of children in `JH-D42`
     points 2 to 4, and the values of a parent in `JH-D36` point 1 no longer apply. `JH-D34` point 1 stops every
     instance when the host closes, with the failures collected as before. `InstanceRef` has no `parentInstanceId`.
  3. `JP-D17` and `JX-D11` make an instance for a handle as `EO-D36` point 3 says, with no `parentInstanceId`.
  4. `@ReturnsInstance` and `instanceOf` stay.

- **JH-D50** *(approved)* **Tengri has instanceById for the handover of an instance entry.**
  `ES-D36` makes a config entry of the kind `instance` name a running instance and hands over its proxy, and a shim has
  to get that instance from the host (`P-C26`):
  1. The core API `Tengri` has `Optional<InstanceEntry<Object>> instanceById(String instanceId)`, which returns the
     reference and the proxy of the running instance with that id, and an empty `Optional` for a null, unknown or
     malformed id.
  2. The host uses it for the check of an `instance` entry (`ConfigInvalid` when it is empty or of another contract),
     and a shim calls it to get the proxy of the instance that a config entry names.

- **JH-D47** *(approved)* **The class of a generated error is never final.**
  `JH-D28` point 1 makes the class of an error `final` unless another error of the same contract extends it. Since
  `ES-D29` an error may extend an error of an imported contract, and the generator of the imported contract cannot know
  that, so a final class would make the extending class fail to compile (found in `JH-I65`):
  1. The generated class of an error is not `final`, whether or not an error of its own contract extends it. The rest
     of point 1 stays: it extends the class of its base, and an error with no base extends `Exception` or
     `RuntimeException`.

- **JH-D48** *(approved)* **The Java package of ConfigSource is the default package of its id.**
  `JH-D46` gives `ConfigSource` the id `com.diamondq.tengri.configsource.ConfigSource`, and `ES-D30` point 2 says the id
  is by default the Java fully qualified name (`P-C31`):
  1. The generated and hand-kept Java of `ConfigSource` (`ConfigSource`, `ConfigSourceCapabilities`, `Requester`,
     `RequesterKind`) is in `com.diamondq.tengri.configsource`, where it was in `com.diamondq.tengri.configuration`,
     with no alias (`EO-D22`). The manual says the same.

- **JH-D51** *(approved; modifies JH-D40; modified by JH-D68)* **A component gets a handle of its own.**
  This is the Java side of `EO-D41` (`P-C23`):
  1. The core API has `TengriHandle` (the name is to confirm) with `finder(Class)`, which gives the `ComponentFinder`
     of a contract, and `handOver(Object instance)`. It has no `close`, no embedded registration, and no
     `instanceOf` or `knownInstance`.
  2. The core API has `TengriHandleAware` with `attach(TengriHandle handle)`, which an instance may implement next to
     its contract, as `TengriReconfigurable`. The jar and embedded shims call it on the real object, after the object is
     made and before `start` returns. A constructor still takes the config only.
  3. One instance has one handle for its life. `restart` makes a new object and calls `attach` again with the same
     handle; a reconfigure in place calls nothing.
  4. The finder of a handle records the instances that it starts. `stop` and `reconfigure` check the instance as
     `EO-D41` says and raise `TengriInvalidCallException`. The handle works until the `close()` of the object returns,
     and every call after that raises `IllegalStateException` (`EO-D34` point 4).

- **JH-D52** *(approved; modifies JH-D41)* **No lock is held while the code of a component runs.**
  This is the Java side of `EO-D40` (`P-C23`):
  1. The constructor, `attach`, `reported` (`TengriCapabilityReporter`), `reconfigure` (`TengriReconfigurable`) and
     `close` of a component run outside any lock of the host or of a shim. A lock covers bookkeeping only. This changes
     `start` of the jar and embedded shims, which run the constructor under the lock of the shim.
  2. The host keeps the reserved instances, each with the handle and the thread that asked. A call chain is the calls
     of one thread; a start on another thread is another chain, and waits.
  3. The builder sets the wait of `EO-D40` point 3: 5 seconds unless set, as for a swapping proxy (`JH-D41` point 5).

- **JH-D53** *(approved; modifies JH-D34)* **The host closes consumers before providers, and a failing close surfaces.**
  This is the close of `JH-D34` point 1 (`P-C23`):
  1. `close()` stops the instances in the order of the dependencies: a consumer before the providers that it acquired
     through its handle (also one that already ran) or was given in config (`EO-D42`). The reverse of the order in which
     instances finished starting, across all shims, breaks ties and cycles.
  2. The host records each acquire through a handle and each config reference as an edge, beside the handle that
     started each instance.
  3. A `close()` of a component that throws does not keep the instance running. `stop` raises `ComponentFailed` with the
     failure, in place of the logged warning of the jar and embedded shims (`EO-D38`), and the close of the host
     collects it with the others.

- **JH-D54** *(approved)* **The host builder takes a listener for what it passes over.**
  This is the report of `EO-D39` point 3 and `JT-D10` point 3 (`P-C23`):
  1. `Tengri.Builder` takes a listener (the name is to confirm) with `startFailed(componentId, error)`, called for each
     failure that `acquire` passed over before a later candidate started, and `unreadable(source, error)`, called for a
     source that a shim cannot read now and will read again.
  2. With no listener, the host logs `startFailed` at error level and `unreadable` as a warning, which is the transient
     case of `EO-D38` point 2.
  3. The core API gives a shim a way to report to the listener (the name is to choose).

- **JH-D55** *(approved)* **A shared contract is on the host class path.**
  This states what `JT-D3` means by "the contract classes are shared with the host" (`P-C23`):
  1. A contract that components share, and every type in its signatures (records, enums, `any` types, errors), is a
     class of the host class path. The loader of a JAR looks in the host first, so all components see one `Class`.
  2. A contract class that a JAR defines in its own loader is a fault of that component (`JT-D10`).
  3. The finder raises a `TengriException` that names the contract and the loaders when a result is not an instance of
     the class that the caller passed, and not a raw `ClassCastException`.
  4. A call does not change the thread context class loader. A provider that needs its own sets it itself.

- **JH-D56** *(approved; modifies JH-D38; modified by JH-D67)* **The cross-shim tests are in a module of their own.**
  This holds the matrix of `P-C23` ("Direction on the tests"):
  1. `java/tengri-java-integration-test` depends on the implementation and both shims, with the profiles
     `type-java-21` and `junit5`, and holds the tests that use more than one shim.
  2. The component JARs of those tests are compiled at test time from source strings and a manifest map, with a helper
     in `tengri-java-test-support`. The contracts are hand-written test interfaces on the class path of the module,
     and embedded components are registered in code.
  3. Each implementation item of `P-C23` brings its rows of the matrix.

- **JH-D61** *(approved)* **Spotless formats with the Eclipse formatter.**
  This is the formatter of `P-C22`:
  1. Spotless runs the Eclipse formatter, with a pinned version, from `config/spotless/eclipse-formatter.xml`, which is
     written by hand from the `hub-next` style (2 spaces for an indent and a continuation, 120 columns, `catch` and
     `finally` on a new line). google-java-format and Palantir are not used, as they cannot put `catch` on a new line.
  2. Spotless also trims trailing whitespace, ends each file with a newline, keeps LF line endings, orders the imports
     and removes the unused ones.
  3. `spotless:check` runs in the `validate` phase of `./mvnw install`, and `./mvnw spotless:apply` fixes a finding. The
     plugin version is pinned in `tengri-masterparent`.

- **JH-D62** *(approved)* **Generated sources are excluded from the style tools.**
  Spotless, Checkstyle, Error Prone with NullAway and the Javadoc lint skip the Java that the schema generator writes.
  The generator is not changed to write code that passes them. Each tool excludes the generated path in its own
  configuration (Spotless `includes`, the Checkstyle excludes, Error Prone `-XepExcludedPaths`, and the Javadoc source
  path), and a test of the build checks that a generated file is not reported.

- **JH-D63** *(approved)* **The tools are installed off and enabled module by module, rule by rule.**
  1. Spotless, Checkstyle, Error Prone with NullAway and the Javadoc lint are installed with their configuration files
     in the shared POM, and no module runs one until its profile marker file is added.
  2. A tool is enabled in steps, each a module or a group of modules, and each step builds, fixes what the tool finds
     and passes `./mvnw -q install` before the next one starts.
  3. A tool that is enabled fails the build on a finding. The baseline is a ratchet by rule: a rule is switched on only
     when the code passes it, and a rule that cannot pass yet is left off, or suppressed for named files with a comment
     that names the item that removes the suppression.
  4. The formatter is applied once in a commit of its own, which is added to `.git-blame-ignore-revs`. Spotless
     `ratchetFrom` is not used.

- **JH-D64** *(approved)* **Fields and parameters carry the m, s and p prefixes.**
  Handwritten Java code names an instance field `m<Name>`, a static field `s<Name>` and a parameter `p<Name>`.
  Checkstyle enforces it with `MemberName`, `StaticVariableName` and `ParameterName`. Generated code is excluded
  (`JH-D62`). The rules follow `JH-D63`: they are switched on for a module when its code passes them, which needs the
  existing fields and parameters renamed first.

- **JH-D65** *(approved)* **The order of the modules for the style tools.**
  `JH-D63` enables the tools in this order, a step for each:
  1. `tengri-java-api`, with all four tools.
  2. `tengri-java-impl`.
  3. The shims: jar, embedded, http and process.
  4. `tengri-java-schema-generator`, `tengri-java-test-support` and the cross-shim test module.
  The test modules and the test sources of every module skip the Javadoc lint and the Javadoc rules of Checkstyle.
  `tengri-schemas` has no Java and runs none.

- **JH-D57** *(approved)* **The builder sets the wait limit with `waitLimit(Duration)`.**
  `JH-D52` point 3 says that the builder sets the wait, and `JH-D41` point 5 the limit of a swapping proxy, but no
  decision names the method. This adds to the public API of `P-C23`:
  1. `Tengri.Builder` has `Builder waitLimit(Duration limit)`. It is 5 seconds (`TengriProxy.DEFAULT_WAIT_LIMIT`) when
     not called, and a null or negative limit raises `TengriInvalidCallException`.
  2. One limit covers both waits: the wait of `IF_NONE` for the start of another caller (`EO-D40` point 3) and the wait
     of a call on a swapping proxy (`JH-D41` point 5), which the host passes to the handle of each proxy that a shim
     makes.

- **JH-D58** *(approved)* **A shim gets the handle of an instance from `Tengri.newHandle()`.**
  `JH-D51` says that a shim calls `attach` with the handle of an instance, but not how a shim gets the handle. A shim
  module sees only the core API, so this adds to the public API of `P-C23`:
  1. `Tengri` has `TengriHandleControl newHandle()`. `TengriHandleControl` has `handle()`, which gives the
     `TengriHandle` that the component sees, and `close()`, which ends it. `TengriHandle` has no `close`, so a
     component cannot end its own handle.
  2. A shim makes one control per instance, calls `attach` with `handle()` on the real object (`JH-D51` point 2) and
     closes the control after the `close()` of the object returns (`JH-D51` point 4). A `restart` reuses the control.
  3. A call on the handle or on its finders after `close()` raises `IllegalStateException`.

- **JH-D59** *(approved)* **The listener is `TengriListener`, and a shim reports to `Tengri.listener()`.**
  `JH-D54` leaves the names of the listener and of the way a shim reports to confirm. This adds to the public API of
  `P-C23`:
  1. The listener is the interface `TengriListener` of the core API, with the default methods
     `startFailed(String componentId, Throwable error)` and `unreadable(String source, Throwable error)`, which do
     nothing. `Tengri.Builder` has `Builder listener(TengriListener listener)`; a null listener raises
     `TengriInvalidCallException` and the default is the logging of `JH-D54` point 2.
  2. `Tengri` has `TengriListener listener()`, which gives a shim the listener of the host (the logging one when none
     was set), so a shim reports an unreadable source with `tengri.listener().unreadable(source, error)`.
  3. An error that a listener method throws is logged and does not change the call that reported it.

- **JH-D66** *(approved; modifies JH-D40, JH-D41, JH-D42)* **The typed finder lists components and restarts an instance.**
  This is the Java side of `EO-D43` to `EO-D46` (`P-C18`):
  1. `tengri-java-api` has `ConfigTexts` in `com.diamondq.tengri` with `String encode(List<String>)` and
     `List<String> decode(String)`, which raises an error for a bad escape. The host uses `decode` to check a `texts`
     value, and the shims read a list with it and with no split of their own.
  2. `tengri-java-api` has the record `ComponentEntry` with a `ComponentRef` and a `ComponentDescription`.
  3. `ComponentFinder<T>` has `List<ComponentEntry> components(String filter)` (`EO-D46`) and
     `void restart(InstanceEntry<T>)`. A null entry, or one of another contract, raises `TengriInvalidCallException`.
     A failure of the shim is a `TengriException` with the cause. The caller keeps its proxy (`JH-D41`).
  4. Through the handle of a component (`JH-D51`) `restart` works only on an instance that the handle started or was
     handed over (`EO-D41` point 1). The finder of the host restarts any instance.
  5. `restart` has no wait (`EO-D44`). This replaces the wait for the running calls in `JH-D41` point 4 and in
     `JH-D42` point 4, for `restart` only. `reconfigure` keeps the wait of `JH-D42` point 3.

- **JH-D67** *(approved; modifies JH-D56)* **The test support has a fake component and a conformance test.**
  This fills `tengri-java-test-support` (`P-C18`):
  1. It depends on the API and on JUnit 5, and not on the implementation. The author puts `tengri-java-impl` in the
     test scope, and `Tengri.builder()` finds it (`JH-D37`). The manual page of the test support says so.
  2. `FakeComponent` makes a proxy over the generated interface of any contract. Each method has a scripted answer: a
     value, an error, or a block until the test releases it. The fake records the calls that it receives, and a
     method with no script fails the test with its name. A method that returns a component or an `Any` returns the
     value that the script gives, and the fake makes no nested fake.
  3. `ComponentConformanceTest<T>` is a JUnit 5 base class. The component author subclasses it with a factory and a
     valid config, and adds the tests of their own contract. It checks what holds for every component: a bad config is
     `ConfigInvalid`, the proxy and the instance id stay across `restart` and `reconfigure` (`JH-D41`), `restart`
     works with a call that is running (`EO-D44`), a `restart` that fails after the old object is closed removes the
     instance (`JH-D69`), a call after `stop` fails (`EO-D34` point 4), a component that has a handle stops only what
     it started (`EO-D41`), and `dependency` of the handle gives the proxy of a declared instance entry (`JH-D68`,
     `JH-D70`).

- **JH-D68** *(approved; modifies JH-D51; modified by JH-D70)* **A component gets the proxy of a declared dependency from its handle.**
  This is how component code gets the proxy that `ES-D36` point 2 promises, for point 8 of `P-C39`:
  1. `ComponentConfig` stays text (`EO-D15` point 4): the value of an `instance` entry that the constructor reads is
     the instance id. The shims do not put a proxy into it.
  2. `TengriHandle` has `<T> T dependency(String entry, Class<T> contract)`. It returns the proxy of the instance that
     the entry names in the current config of this instance, whether the caller gave it or the host filled it
     (`EO-D42`). It raises `TengriInvalidCallException` when `entry` is not an `instance` entry of this component or
     `contract` is not its contract. After a `reconfigure` it gives the proxy of the new value.
  3. The handle arrives by `attach` (`JH-D51` point 2), after the constructor. A component reads its dependency in
     `attach` or later, never in its constructor.
  4. A provider that has stopped still gives its proxy, and the next call through it raises the error of an instance
     that is gone (`ES-D36` point 4, `EO-D34` point 4). The HTTP and process shims are not Tengri aware and have no
     handle.

- **JH-D69** *(approved; modifies JH-D41, JH-D42)* **A restart that fails after the old object closed removes the instance.**
  This replaces the end of `JH-D42` point 4, for the jar and embedded shims (`P-C39`):
  1. A `restart` that fails after the old object is closed raises `ComponentFailed` and removes the instance as `stop`
     does: it is no longer in `running()`, its proxy is stopped (a call raises the error of an instance that is gone,
     `EO-D34` point 4), and its handle and children are closed. `restart` and `reconfigure` of its `InstanceRef` raise
     `InstanceNotFound`, and `stop` of it raises no error (`EO-D14` point 4).
  2. The only way back is to fix the cause and acquire a new instance. There is no instance with no object, so the
     words "or on an instance with no object (`JH-D42` point 4)" of `JH-D41` point 6 no longer apply.
  3. A `restart` that fails before the old object is closed (the running calls do not finish in time) keeps the old
     object and the instance, as `JH-D42` point 4 says.

- **JH-D70** *(approved; modifies JH-D68)* **The handle resolves a dependency when the config is bound.**
  This states what `JH-D68` leaves open (`P-C39`):
  1. The handle resolves the proxy of each `instance` entry that has a value when the shim binds the config to it
     (before `attach` and before a `reconfigure`), while the host knows that the instance runs. `dependency` gives
     that proxy for as long as the config stays. A provider that stops later still gives it, and the next call through
     it raises the error of an instance that is gone (`JH-D68` point 4, `EO-D34` point 4).
  2. An `instance` entry that has no value (an optional entry with no filter, `EO-D42` point 3) gives null.

## Questions

- **JH-Q1** *(done; by EO-D35)* **Restart of a parent component and its children.**
  When a component that returned instances is restarted or reconfigured, its existing children keep running. Should they be
  stopped, restarted with it, or left, and does the answer differ for a parent that is itself a child? Found during
  `JE-I4` and `JT-I4` (`P-C13`); the design did not say.

- **JH-Q2** *(done; by EO-D21)* **A blank or null filter in ShimProvider.parse.**
  `EO-D21` says a blank filter matches every instance, but `ShimProvider.parse` still throws for a null or blank
  filter, and `manual/embedded-components.md` repeats the old rule. Should `parse` accept it (and the manual change), or
  does the blank case never reach `parse`? Found during `JH-I36` (`P-C13`).

- **JH-Q3** *(done; by JH-D35)* **The tag check on any in generated errors and parameters.**
  Generated error classes and method parameters accept `Object` for `any` but do not run the tag check of `JH-D25`, and a
  nested record with `any` fields appears raw (not as pairs) in the rules of an outer record. Should they check, and
  should the nested record be unfolded? Found during `JH-I40` (`P-C13`), which asked only for the record compact
  constructor.

- **JH-Q4** *(done; by EO-D29)* **The finder describes every matching shim before the first start.**
  Since `JH-I43` the finder describes every matching shim before it starts the first one (`EO-D24` point 2). That is a
  small change of behaviour for a finder with several shims. Is it wanted, or should a shim be described only when it
  is needed?

- **JH-Q5** *(done; by JH-D36)* **A shared helper for asking capabilities in the shims.**
  `EmbeddedShim` and `JarShim` hold a near-identical reflection routine for `askCapabilities` and
  `hasValues`. Should it become a helper of the core API (so the shims share it), or stay in each shim? Found during
  `JE-I3` and `JT-I3` (`P-C13`).

- **JH-D37** *(approved; supersedes JH-D2, JH-D9, JH-D10; modified by JH-D8, JH-D15, JH-D19, JH-D38, JH-D39; revised 2026-12-30)* **The Java core is split into an API and an implementation.**
  The artifact `tengri-java-core` ends. The Java tree has these changes (`P-C19`):
  1. `tengri-java-api` (`com.diamondq.tengri.java`, folder `java/tengri-java-api`) holds what a host, a component and a
     shim use: the contracts, records, annotations, errors, the `shim` and `configuration` packages, `RecordRules`,
     `CapabilityFilter`, and the helpers `TengriProxy`, `TengriAny`, `AnyCallCheck` and `ComponentCapabilities`. It declares no dependency on a shim or on the implementation.
  2. `tengri-java-impl` (`com.diamondq.tengri.java`, folder `java/tengri-java-impl`) holds the implementation of
     `Tengri` and the tests that exist now in the core.
  3. `Tengri` is a contract. `Tengri.builder()` loads a `TengriFactory` (a contract of the API with
     `Tengri.Builder newBuilder()`) with a `ServiceLoader`; the implementation registers it in `META-INF/services`. Each
     `build()` makes a new object, so there is still no global state (`JH-D6`).
  4. With no factory, or with more than one, `builder()` throws a `TengriException` that names the module or both
     factories. There is no silent choice.
  5. The shims, the schema generator and the test support depend on the API only.
  6. This supersedes `JH-D2`, `JH-D9` and `JH-D10`. Where another record says "the core API", it means the API
     module; its citation is corrected with the user's approval.

- **JH-D38** *(approved; modifies JH-D37; modified by JH-D56)* **The tests of a shim may have the implementation in the test scope.**
  This completes point 5 of `JH-D37` (`P-C19`):
  1. The main code of a shim, the schema generator and the test support depend on the API only.
  2. A test of a shim that builds a host with `Tengri.builder()` needs a `TengriFactory`, so its POM may declare
     `tengri-java-impl` in the `test` scope. The shim jar of a host is not changed by it.
  3. No other module depends on the implementation, and the API never does.

- **JH-D39** *(approved; modifies JH-D37)* **The factory is looked for in the context loader, then in the API loader.**
  This completes point 3 of `JH-D37` (`P-C19`): `Tengri.builder()` loads the `TengriFactory` with a `ServiceLoader` of
  the thread context class loader. When that finds none, it uses the class loader of the API classes. A factory that
  both loaders can see is one factory. The errors of point 4 apply to the loader that was used last.

- **JH-D40** *(approved; modifies JH-D19, JH-D20, JH-D31; modified by JH-D51, JH-D66; revised 2026-12-30)* **The instance operations are on the typed finder.**
  This moves `stop` and `reconfigure` from `Tengri` to `ComponentFinder<T>` (`P-C20`):
  1. `ComponentFinder<T>` has `void stop(InstanceEntry<T>)` and `void reconfigure(InstanceEntry<T>, ComponentConfig)`.
     `Tengri` has neither, and the finder has no `stop(InstanceRef)`: a caller with only an instance id finds the
     instance with `find` first.
  2. The behaviour is that of `Tengri.stop` and `Tengri.reconfigure` (`EO-D35` point 3, `EO-D14` point 4, `JH-D18`,
     `EO-D19`). Only the `InstanceRef` of the argument is used. The instance that the host holds
     stays the same after `reconfigure` (`P-C25`).
  3. An instance of another contract, or a null argument, raises `TengriInvalidCallException`.
  4. `ComponentFinder<T>` has `Optional<InstanceEntry<T>> instanceOf(Object component)`: the instance of an instance
     of its contract that the host knows, a child included. `Tengri.instanceOf` and `Tengri.knownInstance` stay.
  5. `Tengri.requireMethod` is deleted, with its test: no code calls it.

- **JH-D41** *(approved; modifies JH-D31, JH-D35; modified by JH-D52, JH-D69, JH-D66; revised 2026-12-30)* **The instance of an in-JVM instance is one stable proxy.**
  This is the Java side of `P-C25` for the jar and embedded shims. It modifies `JH-D31` and `JH-D35`:
  1. They make one proxy per instance at `start`, for every contract, marked or not, with an `any` or without.
     It implements the contract only. It keeps the handling of the marked methods and of an `any` (`JH-D31`
     point 3, `JH-D35` point 2), and replaces the real object that an unmarked contract got.
  2. It is never replaced. `restart` and `reconfigure` swap the real object behind it, so the instance, the
     `InstanceEntry` and the instance id stay the same, and `instanceOf` and `knownInstance` match through it.
  3. It is running, swapping or stopped, and the core API gives the shim the means to swap its target and set its state.
  4. A call that has begun when a swap starts finishes on the object it began on, which closes after its running calls.
  5. A call on a swapping proxy waits and tries again until the new target is in place. It raises
     `IllegalStateException` when the wait passes a limit, 5 seconds unless the host sets another.
  6. A call on a stopped proxy (a child too) or on an instance with no object (`JH-D42` point 4) raises
     `IllegalStateException` at once (`EO-D34` point 4).

- **JH-D42** *(approved; modifies JT-D7, JE-D3, EO-D14, EO-D30; modified by JH-D49, JH-D69, JH-D66; revised 2026-12-30)* **A reconfigure may be in place, and a restart closes first.**
  This is the Java side of `P-C25`, for the jar and embedded shims. It modifies `JT-D7`, `JE-D3`, `EO-D14` and `EO-D30`:
  1. The core API has `TengriReconfigurable` with `void reconfigure(ComponentConfig config) throws Exception`, which a
     instance may implement.
  2. `reconfigure` of an object that implements it checks and fills the config (`JH-D18`, `EO-D19`) and calls the
     method on the object, with no swap and no wait. The shim then asks `capabilities` and stops the children
     (`EO-D35` point 3). The object handles its own concurrent calls.
  3. `reconfigure` of any other object makes the new object, asks its `capabilities`, stops the children, swaps the new
     object in and closes the old one, as `JT-D7` point 3 says. A failure before the swap keeps the old object.
  4. `restart` sets the proxy swapping, waits for the running calls, closes the old object, makes the new one with the
     config of the instance, asks its `capabilities`, stops the children and installs it. A failure raises
     `ComponentFailed`. The instance stays in `running()` with no object, and `stop` removes it. This departs from
     `EO-D14` point 4 and `EO-D30` point 2, for `restart`: the old object is already closed.
  5. When the method of point 2 throws, or `capabilities` fails, `reconfigure` raises `ComponentFailed` and the instance
     keeps its old config and values. The object stays consistent when its method throws.

- **JH-D71** *(approved)* **A restart gives the shim no config and fills nothing.**
  This says how the host carries out point 4 of `EO-D44` (`P-C18`), which the shim contract leaves open:
  1. `Shim.restart` takes the `InstanceRef` only, and the config of an instance is held by the shim, so the host has no
     config to fill at a `restart` and passes none.
  2. `start` and `reconfigure` already fill every `instance` entry that has a `filter` and no value (`EO-D42`
     point 1, `EO-D51` point 3), so the config that the instance keeps has no such entry empty. An entry that stays
     empty has no filter (`EO-D42` point 3) and stays empty after a `restart`.
  3. A `restart` does not acquire a provider and does not start one. The values of the instance keep naming the same
     providers, and a provider that has stopped gives the error of an instance that is gone (`JH-D68` point 4).
