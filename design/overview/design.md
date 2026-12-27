# Overview

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **EO-D1** *(approved)* **Language-neutral public functionality.**
  All public functionality of tengri is language-neutral, not centred on any one language. Each public function works
  in every major programming language, as a host and as a plugin.

- **EO-D2** *(approved; settles P-C4 question 8)* **medialy adapts to tengri.**
  The model and the Java API of tengri are designed on their own terms, and are not shaped to match the APIs that
  medialy built. medialy is moved to tengri later, in a change of its own.

- **EO-D3** *(approved; settles P-C2 question 7)* **The shim decides the placement.**
  Where a plugin runs (embedded, a local process, another computer) is what its shim does, so the host code does not
  define it. The user chooses a placement by installing or configuring the shim. There is no separate placement
  policy.

- **EO-D9** *(approved; settles P-C2 question 9; modified by ES-D12)* **A provider selects instances of an interface.**
  A provider is for one plugin interface. Its `select` takes the criteria (`ES-D11`) and returns the language's list of
  the available instances of that interface, not a tengri type. The list is a snapshot of what is available when `select` is called.
  The provider does not report instances that come and go, and a host calls `select` again to see changes. A listener
  may be added later without changing `select`.

- **EO-D10** *(approved; settles P-C2 question 6)* **The first shims and the shim interface.**
  The first shims are the Tengri JAR shim and the embedded shim (`P-C4`). The plugin shim interface has these
  operations:
  1. start a plugin;
  2. stop a plugin;
  3. report whether a plugin is ready;
  4. restart a plugin;
  5. delegate to another shim.

  Leasing of heavy resources (`P-C2` requirement 10) is not in the first version.

- **EO-D11** *(approved; settles P-C2 question 10)* **Versioning is not in the first version.**
  The first version of tengri does not version the API of an interface. A plugin may list a version as a capability,
  which the filter of `ES-D11` can compare. The model must not prevent adding versioning later.

- **EO-D12** *(approved; settles P-C2 question 11)* **Security belongs to the shim.**
  Tengri defines no authentication, encryption or trust model. Each shim for a plugin that is not embedded owns the
  security of its transport. Tengri only requires that a shim can report a failure to authenticate as an error. The
  question is reopened when the first shim for a plugin on another computer is made.

- **EO-D13** *(approved; settles P-C2 question 13)* **What this change leaves to later changes.**
  Tengri decides the requirements of `P-C2` that its questions raise. The others (leasing, readiness limits,
  restarting of a plugin that does not answer, concurrency, cancellation and progress, repeatable calls, plugins that
  use other plugins, fake plugins and conformance tests, and guides for plugin authors) are left to the shims and to
  later changes, which record their decisions when they are taken on.

## Questions
