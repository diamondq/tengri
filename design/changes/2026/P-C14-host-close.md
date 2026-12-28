# P-C14 A close for the Tengri host

Summary: P-C14 Status: done Scope: JH Desc: Give the Tengri object a close that stops every running instance, as `JH-D31` point 4 and `EO-D25` point 4 say, and settle what the host gives beyond `instanceOf` (`knownInstance`) and the error of a gone instance.

- *Created:* 2026-12-28
- *Outcome:* `Tengri` implements `AutoCloseable`: `close()` stops every instance, children first, then closes the shims that are `AutoCloseable`, and raises the failures at the end (`JH-D34`, `JH-I45`). `knownInstance` is public, and a call on a gone instance raises `IllegalStateException`.
- *Spawned:* `JH-D34`, `JH-I45`

Source: an observation of the run of `P-C13` (`JH-I44`, 2026-12-28), which the user asked to be recorded as a change.

## Why

`JH-D31` point 4 and `EO-D25` point 4 say that closing the host stops everything, children included. `Tengri` has no `close()` of its own: only the shims close, so no decision or code covers closing the host. While building `JH-I44` the run also added a public `Tengri.knownInstance` beside `Tengri.instanceOf`, and made the error of a call on a gone instance an `IllegalStateException`. Those were choices inside the item that no decision records.

## Questions to settle when accepted

1. *(done; by JH-D34)* Does `Tengri` implement `AutoCloseable`, and what does `close()` do in order (children before parents, then the shims)? Yes: it stops every instance, children first, then closes the shims that are `AutoCloseable`; failures are collected.
2. *(done; by JH-D34)* Is `Tengri.knownInstance` part of the public API, or only `instanceOf`? Public.
3. *(done; by JH-D34)* Is `IllegalStateException` the error of a call on a gone instance, or a Tengri error type? `IllegalStateException`.
