# P-C8 A Configuration store interface in tengri-interfaces

Summary: P-C8 Status: done Scope: project Desc: Define a Configuration store interface in tengri-interfaces that a host queries to fill the config of shims and plugins, so that the host no longer has to provide every value, and define how several Configuration implementations are merged.

- *Created:* 2026-12-27
- *Spawned:* `ES-D14`, `EO-D19`, `JH-D21`, `JH-I23`, `JH-I24`
- *Outcome:* The `Configuration` interface (`lookup(requester, entries)` and a `priority` capability) is in `tengri-interfaces` with its mappings and the generated Java (`ES-D14`, `JH-I23`). The Tengri object fills the entries that a caller left without a value from the running Configuration instances, merged by priority, before the check of `JH-D18` in `configShim`, `start` and `reconfigure`, and a builder option turns the lookup off (`EO-D19`, `JH-D21`, `JH-I24`).

Source: the user's request of 2026-12-27.

## Why

A shim and a plugin say which config entries they need (`EO-D15`: `describeShim` and `describe`), and the host checks
the required ones before it calls them (`JH-D18`). Today the host must supply every value itself, in the
`PluginShimConfig` or the `PluginConfig`. A host that uses many shims and plugins must know all their entries. If a
Configuration implementation is available as a plugin, the host can query it for the values, and the host's own code is
simpler.

## Direction

1. **A Configuration interface in `tengri-interfaces`.** It is a plugin interface written in the interface schema
   (`ES-` subsystem), as the plugin shim interface is. It is not a host API like the `TengriProvider` (`EO-D16`),
   because an implementation is a plugin that is found, started and selected like any other (a file, environment
   variables, a vault, a remote service).
2. **Querying.** Given the config entries of a shim or a plugin (name, type, secret, default) and the identity of the
   one that asks (shim id or plugin id, interface id, instance id when there is one), the store returns a value for
   the entries that it knows. An entry it does not know is absent from the answer, which is not an error.
3. **When it is queried.** The host queries it for the entries that the caller left without a value, before the
   check of `JH-D18`: the value that the caller gave wins, then the store, then the default of the entry. A
   required entry still without a value is `ConfigInvalid`, as before. The cases are: `configShim`, `start`, and
   `reconfigure`.
4. **Several implementations.** The host finds all the available Configuration instances (`EO-D9`), and merges their
   answers entry by entry. Which one wins when two have a value for the same entry is an ordered precedence.

## Not in this change

- A particular Configuration plugin (files, environment, vault), which belongs to later changes.
- Writing a config value back to the store.
- Watching the store for changes and calling `reconfigure` on its own.

## Questions to settle when accepted

1. *(done; by ES-D14)* How is a value looked up: by the plugin's own entry name, by a key that is made from the plugin id and the entry
   name (`<pluginId>.<entry>`), or by a key that the entry may declare? A proposal: a key made from the id of the one
   that asks and the entry name, so that two plugins with an entry `url` do not clash, and a store may also keep a
   value for the entry name alone as a default for all.
2. *(done; by ES-D14)* Does the store return text, as the `settings` of a config do (`EO-D15`), or typed values? A proposal: text, then
   the shim checks the type as it does now (`ConfigInvalid`).
3. *(done; by ES-D14, EO-D19)* How is a secret entry handled? A proposal: the store answers a secret entry as any other, the host passes it on
   and never logs it, and a store may mark its own answers as secret.
4. *(done; by ES-D14, EO-D19)* What is the precedence among several implementations? A proposal: a priority capability (`ES-D13`) on each
   Configuration plugin, the highest first, and for equal priority the order of discovery.
5. *(done; by EO-D19)* Does merging take the first value found (the highest priority wins), or does it combine values of structured
   entries (a list or a map from several stores)? A proposal: the first value wins, with no combining, in the first
   version.
6. *(done; by EO-D19)* Can a Configuration implementation itself need config (a vault URL, a token)? A proposal: yes, and that config is
   given by the host directly, never read from a store, which avoids a loop.
7. *(done; by EO-D19)* Is the store queried once per call and not cached by the host, or cached? A proposal: not cached in the first
   version, so that a change of the store is seen by the next `start` or `reconfigure`.
8. *(done; by EO-D19)* Is the host's use of the store optional for a host? A proposal: yes, a host with no Configuration instance behaves
   as it does today, and a host option turns the lookup off even when one is available.
9. *(done; by ES-D14, JH-D21)* Which subsystem owns the interface: `ES-` (the interface schema) with the YAML in `tengri-interfaces`, with the
   host's use of it in `EO-` and `JH-`? A proposal: yes, with the interface in `ES-`.
10. *(done; by ES-D14)* What is the name of the interface and its operations? A proposal: `Configuration`, with one operation
    `lookup(requester, entries)` that returns the `values` found.
