# P-C10 The HTTP shim uses a service that the process shim launched

Summary: P-C10 Status: open Scope: JP Desc: Let an HTTP plugin declare `requires`, so that the HTTP shim asks the `TengriProvider` for the plugin that implements `Service`, starts it and reads `endpoints()` to fill `baseUrl`.

- *Created:* 2026-12-28
- *Spawned:*

Source: the user's answer of 2026-12-28 to question 10 of `P-C9`: the `requires` entry of the HTTP binding and the use
of a service by the HTTP shim are settled in their own change.

## Why

`P-C9` builds the `service` binding and the `Service` interface (`EX-D4`). `JP-D3` says that the HTTP shim never starts
the server, so a server that the process shim launched needs an expansion of the HTTP binding and of `JP-D3`: an
HTTP plugin that declares `requires` asks the `TengriProvider` for the plugin that implements `Service`, starts it and
reads `endpoints()` to fill `baseUrl` (`EO-D14` point 8).

## Questions to settle when accepted

1. *(todo)* How does the `requires` entry name the service, and how does it set `shared: false`?
2. *(todo)* Which `endpoints()` key fills `baseUrl`, and what happens when it is missing?
