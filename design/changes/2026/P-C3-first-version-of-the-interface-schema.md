# P-C3 First version of the interface schema

Summary: P-C3 Status: done Scope: project Desc: Tengri's own, language-neutral model for describing a plugin interface (methods, read-only data types, errors, capabilities), kept generic enough to map to OpenAPI for HTTP shims and to Protobuf for distributed shims.

- *Created:* 2026-12-27
- *Spawned:* `ES-D1`, `ES-D2`, `ES-D3`, `ES-D4`, `ES-D5`, `ES-D6`, `ES-D7`, `ES-D8`, `ES-D9`, `ES-D10`, `JH-I3`, `JH-I4`, `JH-I5`, `JH-I6`, `JH-I7`, `JH-I8`, `JH-I9`, `JH-I10`, `JH-I11`, `JH-I12`
- *Outcome:* The schema is built (ES-D1 to ES-D12): the reader, the Java generator, the command line, and the two first interfaces in the `tengri-interfaces` module, with their written mappings to OpenAPI and Protobuf.

Source: the user's direction of 2026-12-27, when question 1 of `P-C2` (how an interface is described in a language-neutral
way) was settled in direction: tengri has its own interface model. `P-C2` depends on this change for the description of
an interface, and this change takes its requirements from `P-C2` (requirements 1 to 4, 15 and 16) and from `EO-D1`
(public functionality is language-neutral).

## Why

A plugin interface has to be written once and used from every major language, as host and as plugin (`EO-D1`). `P-C2`
needs one place that says what an interface may contain, so that tengri can check a call (requirement 3), generate
language-native code from it, and carry it over any shim (requirement 9). The user chose a model of tengri's own, over
adopting Protobuf, Thrift, Smithy, WIT or OpenAPI as they are, because the model must give native interfaces and
read-only records in each language and must not tie an interface to one transport.

## Direction already set

- **Tengri's own model.** The schema is defined by tengri and is not another IDL adopted whole.
- **Generic.** It is kept as generic as possible, so that it maps easily to OpenAPI for a shim that talks HTTP and to
  Protobuf for a shim that talks to a distributed plugin. Those mappings are derived from the model and do not define it.
- **Generated, native output.** From the schema, each language gets its own interface, read-only data types (records in
  Java) and errors (exceptions in Java, an error value in Rust), so an embedded plugin is called directly.
- **The wire form is separate** from the schema: it is an implementation detail of a shim (`P-C2` question 5).

## Scope

- **The model.** What a schema can say, for the first version:
  - an interface, with its methods, and for each method its parameters, its result and the errors it may raise;
  - read-only data types for parameters and results, and their fields;
  - the set of value types that are allowed, which is also the rule of compliance for parameter and result types
    (`P-C2` requirement 2), and the rule for the names of methods;
  - errors as part of the contract of an interface (`P-C2` requirement 3), and the error that tengri itself raises for
    an invalid call or an unknown method;
  - the capabilities that an interface descriptor lists, and how a descriptor is kept for a plugin that is not
    started (`P-C2` requirement 4);
  - binary data, and the large-input case that can be passed by a shared path (`P-C2` requirement 15).
- **The syntax** in which a schema is written, and the file that holds it.
- **The mappings** that show the model can become OpenAPI and Protobuf: not the generators, but the rules, checked on
  two or three example interfaces.
- **The first interfaces written in it**: the plugin shim interface and the `TengriProvider` of `P-C2`.
- **The design**: decisions for the schema, in the subsystem that the design needs.

## Not in this change

- The generators for each language and the language bindings (a change for each, once the model is settled).
- Versioning of an interface and security (`P-C2` questions 10 and 11), except that the model must not prevent them.
- The expression of the capability filter, beyond what the descriptor lists (`P-C2` question 9).

## Questions to settle when accepted

1. *(done; by ES-D1)* In what syntax is a schema written (a text format of its own, or a standard one such as YAML, JSON or TOML with a
   defined shape)?
2. *(done; by ES-D2)* Which value types does the first version allow: the primitives, text, bytes, lists, maps, optional values, enums and
   records? Are unions (one of several shapes) allowed? Are generics? Are the read-only data types a fixed set of shapes,
   or may an interface declare any record, enum or union built from the allowed types?
3. *(done; by ES-D3)* What are the rules for names (methods, parameters, fields, types), so that they fit every major language? These are
   the rules of compliance of `P-C2` requirement 2, and a call that breaks them is the error that tengri raises
   immediately (`P-C2` requirement 3).
4. *(done; by ES-D4)* How is an error declared: a name, a message and some fields? Does a method list the errors it may raise, and is there
   one tengri error type that every language maps? The user decided on 2026-12-27 (`P-C4` question 6) that a declared
   error carries an attribute that says whether it is checked or unchecked, which a language that does not make the
   distinction ignores.
5. *(done; by ES-D5)* How is a capability declared: a name and a value, or a typed set? What types may a value have, so that a filter can
   compare them?
6. *(done; by ES-D6)* Where is the descriptor kept, and how does it name the interface and the plugin, for a plugin that is not started?
7. *(done; by ES-D7)* Does a method take positional or named parameters, and may a parameter be optional with a default?
8. *(done; by ES-D8)* How is a large input passed by a shared path expressed in the schema (a type of its own, or a hint on a bytes
   parameter)?
9. *(done; by ES-D9)* Is a method allowed to stream (a partial result or progress), or is that left out of the first version
   (`P-C2` question 12)?
10. *(done; by ES-D10)* Which example interfaces prove the first version, and what mapping to OpenAPI and Protobuf must they pass?
