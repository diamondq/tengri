# P-C10 The HTTP shim uses a service that the process shim launched

Summary: P-C10 Status: done Scope: JP Desc: Let an HTTP component declare `requires`, so that the HTTP shim asks the `ComponentFinder` for the component that implements `Service`, starts it and reads `endpoints()` to fill `baseUrl`.

- *Created:* 2026-12-28
- *Spawned:* `JP-D13`, `JP-D14`, `JH-D24`, `JH-I31`, `JP-I6`
- *Outcome:* An HTTP component file may declare `requires` (JP-D13, JP-D14): the HTTP shim starts the service component through the `ComponentFinder`, reads `endpoints()` to fill `baseUrl` and stops the service with the instance. The host gives a shim the Tengri object and adds `componentId` as a capability (JH-D24, JH-I31). Built in JP-I6.

Source: the user's answer of 2026-12-28 to question 10 of `P-C9`: the `requires` entry of the HTTP binding and the use
of a service by the HTTP shim are settled in their own change.

## Why

`P-C9` builds the `service` binding and the `Service` contract (`EX-D4`). `JP-D3` says that the HTTP shim never starts
the server, so a server that the process shim launched needs an expansion of the HTTP binding and of `JP-D3`: an
HTTP component that declares `requires` asks the `ComponentFinder` for the component that implements `Service`, starts it and
reads `endpoints()` to fill `baseUrl` (`EO-D14` point 8).

## Questions to settle when accepted

1. *(done; by JP-D13)* How does the `requires` entry name the service, and how does it set `shared: false`?
2. *(done; by JP-D13)* Which `endpoints()` key fills `baseUrl`, and what happens when it is missing?
