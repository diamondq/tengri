# P-C4 Java as the first supported language

Summary: P-C4 Status: done Scope: project Desc: Java is the first language that tengri supports, as a host and as a component, with the Java binding of the contract schema, the two always-available shims and the `ComponentFinder`.

- *Created:* 2026-12-27
- *Spawned:* `JH-D1`, `JH-D2`, `JH-D3`, `JH-D4`, `JH-D5`, `JH-D6`, `JH-D7`, `JT-D1`, `EO-D2`, `JH-I1`, `JH-I2`, `JH-I14`, `JH-I15`, `JT-I1`, `JH-D15`, `ES-D12`
- *Outcome:* Java is built as host and component: the multi-module build, the schema binding for Java, the host API (`Tengri`, `ComponentFinder.find`), the capability filter, the shim contract, the Tengri JAR shim, and the `tengri-schemas` module with the first two schemas (JH-I1, JH-I2, JH-I12, JH-I14, JH-I15, JT-I1; JH-D15, ES-D12, JT-D3). The embedded shim, the fake component with conformance tests, and the voice designer proof are not yet built.

Source: the user's direction of 2026-12-27. It settles question 4 of `P-C2` (which languages must have a binding first,
as host and as component). The long-term goal is that tengri becomes the component mechanism that medialy uses, and medialy is
a Java application, so Java comes first. `EO-D1` still holds: the model and the public functionality stay
language-neutral, and Java is the first binding of them, not the centre of them.

## Why

tengri has to be used from every major language (`EO-D1`), but a mechanism that is designed for many languages and
built for none proves nothing. One language has to be built end to end first, to show that the contract schema
(`P-C3`), the shim contract, the built-in shim and the finder (`P-C2`) work together. Java is the language of the
first consumer, medialy, whose component-like contracts (the speech engine, the voice designer and others, `P-C2`) are
Java interfaces with records and exceptions today.

## Scope

- **The Java binding of the contract schema** (`P-C3`): the Java interface, the read-only records (Java records) and
  the exceptions that are generated from a schema, with tengri's compliance rules for names and types.
- **The Java host side.** The Java way to get a `ComponentFinder` for a contract and to call `find(filter)`
  (`P-C2` requirement 5), and the error that tengri raises at once for an invalid call or an unknown method
  (`P-C2` requirement 3), as a Java exception.
- **The Java component side.** How a component written in Java implements a contract and is packaged as a module of its own
  that depends only on the core API (`P-C2` requirement 7).
- **The two always-available Java shims** (`P-C2` requirement 9):
  - **The Tengri JAR shim** (`JT-`). It goes through the JAR files in a given folder and loads them as components, taking
    what it needs from specific `MANIFEST.MF` headers. It is the built-in shim that can load further shims, so that more
    shims can be installed dynamically.
  - **The embedded shim** (`JE-`). It also is always available, but it only loads components that are embedded in the
    host, so it cannot have new shims added dynamically and does not meet that requirement on its own.
- **The build and the publication** of the Java artifacts of tengri.
- **A Java fake component and the conformance tests** (`P-C2` requirement 18), and a guide for a Java component author
  (`P-C2` requirement 19).
- **The first Java interface through it**: one of medialy's contracts (the voice designer, the smallest), as the test
  that the Java binding carries a real one. Moving medialy itself is not part of this change.

## Not in this change

- The contract schema and its generic mappings (`P-C3`), and the shims for components that are not embedded, whose wire
  form and transport are each shim's own (`P-C2` question 5). A Java component that runs in another process needs such a
  shim, and that is a later change.
- Any other language: the next ones are decided in their own changes.
- Moving medialy to tengri, the long-term goal, once tengri can carry its contracts.

## Questions to settle when accepted

1. *(done; by JH-D1)* Which Java version is the minimum, given that the schema produces records (Java 16 or later)?
   Are virtual threads used for the concurrency of `P-C2` requirement 13? Java 21, and virtual threads are allowed.
2. *(done; by JH-D2)* What is the build tool and the layout of the modules (core API, the Tengri JAR shim, the embedded
   shim, the schema generator, the test support)? Does it follow the DiamondQ multi-module Maven layout? Yes.
3. *(done; by JH-D4)* Do the Java artifacts use the Java module system (JPMS), OSGi, or the plain class path? The
   Tengri JAR shim loads JARs from a folder, so which loader isolation does it need? It depends on the shim, and the
   host part is as agnostic as possible.
4. *(done; by JH-D5, JH-D6)* How does a Java host get a `ComponentFinder`: a static factory, a builder, or an injected
   object? The registry of medialy refuses `ServiceLoader` and class-path scanning (`medialy-VC-D15`): does tengri keep
   that rule for the Tengri JAR shim, or does its folder of JARs replace it? A builder that makes an object to pass
   around, and the rule is dropped because discovery is provided by the shims.
5. *(done; by JT-D1)* Which metadata does a component JAR carry in its `MANIFEST.MF` (the contract it implements, its
   capabilities, its entry class), and may a component carry its capability descriptor as a resource instead (`P-C2`
   requirement 4)? A JAR may define several implementations, and for now everything is in the `MANIFEST.MF`.
6. *(done; by JH-D7)* Are tengri errors that the contract does not declare checked or unchecked exceptions in Java?
   Are the errors that the contract declares checked? Tengri's own errors are unchecked. Whether a declared error is
   checked is an attribute of the error in the schema (`P-C3`), which a language that does not distinguish ignores.
7. *(done; by JH-D3)* Which package and module names does Java use (`com.diamondq.tengri...`)? `com.diamondq.tengri.*`.
8. *(done; by EO-D2)* Does the Java binding need to be compatible with how medialy has built its APIs so far, so that
   moving medialy is a small change, or does medialy adapt to tengri? medialy adapts to tengri.
