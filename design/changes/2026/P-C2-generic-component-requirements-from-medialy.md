# P-C2 Generic component requirements from medialy

Summary: P-C2 Status: done Scope: project Desc: The requirements that medialy's component-like APIs (speech engine, voice designer, translator, audio check, model manager) place on a component mechanism, boiled down to a generic set for tengri.

- *Created:* 2026-12-27
- *Spawned:* `ES-D11`, `EO-D3`, `EO-D9`, `EO-D10`, `EO-D11`, `EO-D12`, `EO-D13`, `JH-D14`
- *Outcome:* The requirements are settled as decisions in ES, EO and JH (ES-D11, EO-D3, EO-D9 to EO-D13, JH-D14), and the items that carry them are recorded under P-C3 and P-C4.

Source: the design of `C:\DQGitHub\medialy`, read on 2026-12-27: the speech engine API (`medialy-VS-D5`, `medialy-VS-D7`,
`medialy-VS-D8`, `medialy-VS-D13` to `medialy-VS-D22`, `medialy-P-C109`), the voice designer API (`medialy-VC-D12`,
`medialy-VC-D15`, `medialy-FC-D21`, `medialy-VC-I2`, `medialy-P-C116`, `medialy-P-C112`), the pronunciation vocabulary
translator (`medialy-SN-D17`), the audio check (`medialy-P-C114`), the engine quirks (`medialy-P-C105`), and the model
manager and its configuration (`medialy-FC-D14`, `medialy-FC-D15`, `medialy-FL-D13`, `medialy-FL-D15`,
`medialy-FL-D16`). The ids carry the prefix `medialy-`, because they are medialy's and not tengri's. The long-term goal
is that tengri becomes the component mechanism that medialy uses, so these requirements are what tengri has to cover for
that replacement to be possible. They build on `P-C1` (the concepts) and `EO-D1` (public functionality is
language-neutral). Revised on 2026-12-27 after the user's review.

## Why

medialy has several places where one API has many implementations: a speech engine (Kokoro, IndexTTS and others), a
voice designer (Qwen3-TTS VoiceDesign), a vocabulary translator (one type to another), and a planned audio check that
works with any speech engine. Each was built by hand in the same way: a contract, capabilities, a registry, a
configuration table, a module of its own, and a fake for tests. Each runs in the same JVM or as a server in a container
that a model manager starts. The pattern is stable enough to generalise, and the parts that medialy solved only for Java
and only for HTTP servers on one computer are what tengri adds. What medialy's contracts contain (a request object, a
single result, a configuration table) is medialy's own choice and is not a requirement on tengri.

## Terms

These three come from the user's direction of 2026-12-27. The requirements below use them.

- **Contract.** Tengri defines a contract that represents the contract contract: the methods of a kind
  of component, with their parameters, results and errors (requirements 1 to 4).
- **Shim.** Tengri defines a contract that represents a shim. A shim holds the code that
  communicates with a component through one transport technology: embedded in the host, a call to an executable, HTTP, and
  so on. A shim is also what defines a component of its form and how it is run: a Docker shim is a shim for component
  implementations that are stored in Docker. Tengri always has at least one shim available, which is built in, and it
  can load some form of dynamic shim, so that more shims can be installed. Other shims are loaded by that shim or by
  other shims. A shim may delegate to another shim.
- **Tengri finder.** From the host's point of view, tengri gives a language-specific way to get a `ComponentFinder`
  for each contract. The finder queries the available instances dynamically, with methods such as
  `select(filter)`. What `select` returns is the language's own type for a list of instances (in Java,
  `List<...>` of the contract or a handle to it), not a tengri type called `Instance`.

## Requirements

Each requirement is stated for any host and any component language (`EO-D1`) and for any placement (embedded, local,
distributed; `P-C1`). The medialy source is in brackets.

### The contract of a component

1. **One contract for each kind of component.** A kind (a speech engine, a designer, a translator) has one contract that
   all of its components implement, and a host that uses the kind never names a component. The contract may come with
   related read-only data types for the input parameters and the results of its methods (in Java, records). (`medialy-VS-D14`,
   `medialy-VC-D12`)
2. **The contract defines its own methods.** The contract defines its methods, and the parameters and results of each.
   Tengri sets rules on what is valid, for the names of methods, the types of parameters and the types of results, so
   that a contract is compliant with tengri, and it sets no requirement on what a contract contains. The shapes
   that medialy chose (one request object and one result) are examples, not requirements.
3. **Errors belong to the contract.** The errors of a method are part of the contract of its contract, and each
   language expresses them in its own way (in Java, exceptions; in Rust, a tuple of a flag and a nullable error, for
   example). One class of error belongs to tengri itself: a call that is invalid from tengri's point of view (a
   parameter that breaks the rules of requirement 2, or the name of a method that the contract does not have) is an
   error that is raised immediately, whatever the component would have done. (`medialy-VC-D12`)
4. **A contract descriptor lists capabilities.** The descriptor of a component says which capabilities the component
   exposes. Its expression does not require the component to be started, and does not forbid it: the capabilities may be
   kept in a configuration file or a resource that belongs to the component, for example. Tengri uses the capabilities to
   filter the available components of a contract to the set that suits the caller, in the way of an OSGi service filter.
   The host reads the capabilities and never the component's name. (`medialy-VS-D14`, `medialy-VS-D21`, `medialy-VC-D12`)

### Finding a component

5. **A finder for each contract.** The host gets a `ComponentFinder` for a contract, through a mechanism that
   is specific to its language. The finder answers `select(filter)` with the available instances, queried
   dynamically, and the filter is the capability filter of requirement 4. The host never builds a component itself.
   What a component needs in order to be configured is handled by a separate contract, not by the finder. (`medialy-VS-D13`, `medialy-VC-D15`)
6. **Several ways to define a component.** Each shim (see requirement 9) says whether a component must be named explicitly,
   or may also be found by scanning, either statically (at build or start) or dynamically (while running). Tengri does
   not force one rule on all of them. (`medialy-VC-D15`)
7. **Packaging.** A component is a module of its own that depends on the host's core API; the core does not depend on any
   component, and the application that uses it does. One module may hold components of several kinds for one model family.
   (`medialy-VS-D18`, `medialy-VC-D15`)

### Placement and lifecycle

8. **One API whatever the placement.** The host calls an embedded component, a component in a separate local executable and a
   component on another computer in the same way, and its code does not define where a component runs. How the placement is
   decided is not yet defined. (`P-C1`)
9. **Many shims.** A shim is a contract of tengri itself (see Terms). Each form of component has a shim that knows
   how to run it and talk to it, and there may be more than one shim for one technology. For example, one Docker shim
   runs a component as a single execution (`docker run --rm <image> <args>`, with the result read from the output), and
   another starts the container and then talks to the component over a TCP socket, delegating the talking to a TCP shim
   that other shims can also use. A shim handles starting and stopping a component that needs it, with its settings
   (image, ports, volumes, environment, entry point), and leaves alone a component that the user starts. A component that is
   not running reports a message that names what defines it. (`medialy-VS-D15`, `medialy-FL-D13`, `medialy-FL-D15`)
   1. One shim is built in, in every language binding. It can load some form of dynamic shim, so that more shims can be
      installed. How it does so depends on the language. For Java it might be an embedded shim that goes through the
      JAR files in a given folder and loads them, taking the metadata from their `MANIFEST.MF`.`medialy-VS-D15`, `medialy-FL-D13`, `medialy-FL-D15`)
10. **Heavy resources are leased.** A component that holds a scarce resource (GPU memory) is loaded through a lease. Other
    components are unloaded to make room, one at a time, and a lease may cover several instances of one component.
    (`medialy-FL-D7`, `medialy-FL-D16`, `medialy-P-C84`)
11. **Readiness.** A component is used only when it is ready (a health path or call), within a limit, and a load that fails
    ends the work with a message. (`medialy-FC-D15`)

### Reliability and concurrency

12. **A component that does not answer is restarted.** A call that does not finish within a time limit, or whose
    connection fails, is a component that does not answer: that instance is restarted and the call is tried again. The
    tries are counted for each call (a configured number plus one) with no limit on the restarts of a run, and the
    last failure stops the work with a message that names the call, the instance and the number of tries. An error
    that the contract itself defines, and an error answer from a component, is not "does not answer": it stops at once
    and is not retried. (`medialy-VS-D7`, `medialy-VC-D12`)
13. **Concurrency.** A component says how many calls it runs at once. A kind may run a pool of instances, each with at
    most one call at a time, and the host runs that many workers. Progress calls from workers are thread-safe, and
    results are applied on one thread. On cancel or failure the host waits for the calls in flight to finish or pass
    their limit, so no call is left running. (`medialy-VS-D8`)
14. **Cancellation and progress** reach the component and the host in every placement. (`medialy-AP-I71`)

### Data and results

15. **Big payloads.** Binary results (audio) are carried in the reply, and a component may also take a large input (a
    reference clip) by a shared path when both sides can read it, with the component declaring in its capabilities
    whether it can. The path on the host is turned into the path on the component side. A component that cannot share a
    folder says so. (`medialy-VS-D16`, `medialy-VC-D15`)
16. **Repeatable, cacheable calls.** An identical call can be recognised: the identity of a call covers the method and
    each parameter that the component takes and none that it does not, and a result records the component, its version and
    its model digest, so that a result cache can be keyed on them. Whether a seed makes a result repeatable is a
    capability. (`medialy-VS-D14`, `medialy-FL-D18`, `medialy-FR-D6`, `medialy-VC-I2`)

### Components that depend on other components

17. **A component may use another contract.** A component may need a service of another contract (a quirks component that
    renders a short text and listens to it with a recogniser). The mechanism offers this as an optional bridge: a
    component that needs none works without it, and a fake bridge exists for tests. A check that works for any component of
    another contract (the audio check for any speech engine) uses only that contract's capabilities. (`medialy-P-C105`,
    `medialy-P-C114`)

### Testing and documentation

18. **A fake component for every contract**, which records the calls, so that a host and a component are built and tested
    apart. A set of conformance tests that any component of a contract runs. (`medialy-VC-I2`, `medialy-P-C116`)
19. **A guide for component authors** for each contract: how to write a component, which module holds it, and what it
    needs. (`manual/designers.md`)

## What is new for tengri (not in medialy)

medialy solved these for Java and for HTTP on one computer only. tengri has to add:

- **Language neutrality** (`EO-D1`): the contracts, their data types, capabilities and errors are described once,
  outside any one language, with bindings for the major languages, for the host and for the component.
- **The rules of compliance** for method names, parameter types and result types (requirement 2).
- **Shims** (requirement 9), with their own rules for being explicit or scanned (requirement 6), and a built-in shim
  that can load others.
- **Shims for components that are not embedded**, local or distributed, with the same API above. The wire form and the
  transport belong to each shim (a Protobuf shim, a WIT shim), not to tengri.
- **Discovery across computers**, security (who may call a component and who may be trusted as one) and versioning of the
  API of a contract, which medialy never needed because host and components were built together.

## Not in this change

- The design of any of these (a decision for each requirement is made when the change is accepted).
- Which contracts tengri itself defines, if any. medialy's contracts are examples, and medialy keeps their meaning.
- How a component is configured: that is a separate contract, and medialy's configuration tables (`medialy-FC-D21`) are
  medialy's own.
- Moving medialy to tengri. That is the long-term goal and a change of its own, once tengri can carry these
  requirements.

## Questions to settle when accepted

1. *(done; by ES-D1)* How is a contract described in a language-neutral way? The user decided on 2026-12-27 that tengri has a contract
   model of its own, kept generic so that it maps to OpenAPI for HTTP shims and to Protobuf for distributed shims. Its
   first version is `P-C3`, whose schema is built; its last item, `JH-I12`, waits for this change.
2. *(done; by ES-D2)* Moved to `P-C3` (questions 2 and 3): the rules for the names of methods, the types of parameters and the types of
   results (requirement 2), which types are allowed, and whether the read-only data types are a fixed set of shapes.
3. *(done; by ES-D11)* How is a capability expressed and a filter written (requirement 4): in what language, is it close to the OSGi
   filter, and where is the descriptor kept for a component that is not started? (`P-C3` answers what a descriptor lists
   and where it is kept; the filter is left to this change.)
4. *(done; by JH-D6)* Which languages must have a binding first, as host and as component? The user decided on 2026-12-27 that Java is the
   first, as host and as component (`P-C4`).
5. *(done; by EO-D12)* Not a question for tengri. The user decided on 2026-12-27 that the wire form and the transport are an implementation
   detail of a specific shim (there might be a Protobuf shim and also a WIT shim). What stays here is only that a shim
   must be able to carry large binary payloads and the shared path of requirement 15.
6. *(done; by EO-D10)* Which shims come first (requirement 9)? What does the contract of a shim contain (starting, stopping, readiness,
   restarting, leasing, delegating to another shim)?
7. *(done; by EO-D3)* How is the placement of a component decided, if the host code does not decide it (requirement 8)?
8. *(done; by JT-D1)* What is the built-in shim of each language, and what form of dynamic shim loading does it have, with what metadata?
   (For Java: JAR files in a folder, with the metadata in `MANIFEST.MF`.)
9. *(done; by EO-D9, JH-D14)* What do the `filter` of `select` look like (requirement 4), and what does `select` return in each language? Does
   the finder also report instances that come and go while the host runs?
10. *(done; by EO-D11)* How is the API of a contract versioned, and how does a host learn that a component implements a different version?
11. *(done; by EO-D12)* What are the security needs of a component on another computer (authentication, encryption, trust of a component's
    output)?
12. *(done; by ES-D9)* Does a call need streaming (a partial result, progress) in addition to a call and one result?
13. *(done; by EO-D13)* Which requirements are decisions for tengri (and in which subsystem), and which are left to the host or to a shim?
