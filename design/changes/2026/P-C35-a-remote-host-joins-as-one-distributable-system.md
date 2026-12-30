# P-C35 A remote host joins as one distributable system

Summary: P-C35 Status: open Scope: project Desc: Explore a remote Tengri host, a running process of its own with its own shims and components, that takes part with the local host as one distributable system, so that a component on either side finds, creates and uses a component on the other.

- *Created:* 2026-12-30
- *Spawned:*
- *Outcome:*

Source: the user's request of 2026-12-30, made when `P-C23` dropped the remote shims from its scope: the HTTP and process shims bind systems that do not know Tengri, so the case of a component that asks Tengri for another component is not theirs. It belongs to a remote host that is itself Tengri.

## Why

1. **The remote shims are not this.** The HTTP shim (`JP-`, `EH-`) and the process shim (`JX-`, `EX-`) bind a method to an HTTP call or to process arguments. What is behind them is a system that is not Tengri aware, so it never asks to find or create a component. The two shims make an instance for a handle that it returns (`EO-D36` point 3), and nothing more is asked of them.
2. **A distributable system is another thing.** A remote host is a running Tengri host with its own shims and its own components. It takes part with the local host as one system: a component of one finds and uses a component of the other through the same finder and the same proxies as in one JVM.
3. **The in-JVM design leaves room for it.** `P-C23` (the narrow handle of a component, the finder rules, the host that holds no lock while component code runs) and `P-C26` (every reference is a proxy, the creator owns what it made, a config entry may be a component reference) are written so that a bridge does not change them. What a bridge adds is recorded here and not there.

## What to explore

1. **The bridge shim.** From the local host, a shim whose components are those of the remote host: `discover` lists them, and `describe`, `start`, `stop`, `restart` and `reconfigure` go to the remote host. Whether one shim is made for each remote host, and how the local finder sees its components as ordinary ones (`EO-D18`).
2. **The reverse channel.** A component of the remote host asks the local host to find or create a component, and gets a proxy back. This is the narrow handle of `P-C23`, carried over the channel, with the creator recorded in the host that holds the instance. The remote handle of `EH-D8` and `EX-D11` is replaced by a Tengri reference where both sides are Tengri.
3. **Authentication of the channel,** in both directions, and what a host may ask of the other.
4. **How a proxy crosses.** A reference to an instance that lives in the other host: its identity, how a call on it is carried (the data types of the schema, the `any` tag of `JH-D35`), and how one host hands a proxy of its own instance to the other (`EO-D34` point 3).
5. **Life and ownership across hosts.** `EO-D35` says the creator owns what it made. Across hosts: what happens to what the remote host created when the channel closes or its process dies, what happens to what a local component created on the remote host, and whether `P-C26`'s "close of a remote transport ends what that remote created" is kept.
6. **One process with several components,** and whether the restart of one ends the others.
7. **Failure.** A lost connection, a timeout and a host that comes back, set against the "instance gone" error of `EO-D34` point 4. What `IF_NONE` means across hosts (the reservation and the wait of `P-C23`), and when two hosts hold the same component id.
8. **The contract on both sides.** The schema is the contract (`JH-D15`), so each host has the types that it generates. Class loading is a matter of each host (`P-C23`), and what remains is the version of the contract between hosts.
9. **The transport.** The design has no concrete transport. Which one a bridge uses first is a choice for this change.

## The design in brief

- **Depends on `P-C23` and `P-C26`.** The handle, the finder rules and the ownership of the in-JVM case first.
- **A test first,** as in `P-C23`: two hosts, a component on one that finds and calls a component on the other, and the failures that this shows.
- **Then the records:** a `*(proposed)*` decision for each gap, a question when no answer can be recommended, and an implementation item for each approved decision.

## Not in this change

- The HTTP shim and the process shim: they bind systems that are not Tengri aware, and are not changed (`JP-`, `JX-`, `EH-`, `EX-`).
- Finding and using a component inside one JVM: `P-C23`.
- Components in a language other than Java.

## Questions to settle when accepted

1. Are the two hosts peers (each can find and create in the other), or one a client of the other?
2. Which transport does the bridge use first?
3. When the channel closes, is what a host created on the other one stopped, or does it stay until stopped?
4. Is a remote component addressed by the same component id as a local one, and how are the ids of two hosts kept apart?
