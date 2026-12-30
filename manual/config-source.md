<!-- covers: JH-I24, EO-D19, JH-D21, ES-D14 -->
# Configuration stores

A host can keep the values of config entries in a store instead of passing them in code. A store is a component that
implements the `ConfigSource` contract (`tengri-schemas`, `ConfigSource.yaml`). The Tengri object finds the
running `ConfigSource` instances through its shims and asks them for the entries that a caller left without a value.

## When it happens

The lookup runs before the check of the required entries, on:

- `configShim` of each shim, which `build()` calls;
- `start` of a component, which `ComponentFinder.get` calls;
- `reconfigure` of an instance, which `ComponentFinder.reconfigure` calls.

A start that a shim makes itself (an auto start) is not made by the host and does not use the lookup.

Only a running instance is asked. The host starts no store for a lookup. During `build()` a shim is asked for its
instances only after its own `configShim`, so the store for the config of a shim must run in a shim that comes earlier
(the embedded shim comes first, then the Tengri JAR shim).

## The keys

The host gives the store a requester and the entries that have no value (not the ones the caller gave).

| Requester kind | `id` | Key that the store makes for an entry |
|---|---|---|
| `shim` | the name of the shim (`embedded`, `jar`) | `shim.<shimId>.<entry>` |
| `component` | the component id | `<componentId>.<entry>` |

How a store finds the value for a key (a file, an environment, a vault) is its own business. An entry that the store does
not know is left out of the answer, which is not an error. A value is text, as the `settings` of a config are, and a
secret entry is answered as any other.

## The order of a value

1. The value that the caller gave.
2. The value of a store.
3. The default of the entry.

An entry that is required, has no default and still has no value is a `ConfigInvalid` that names the entry, as it is
without a store.

## The merge

The host asks every instance and merges the answers. The instance with the highest `priority` capability is first
(an instance with no value has priority 0), and for equal priority the order in which the instances were found (the
order of the shims, then the order of each shim's list of running instances). For each entry the first value wins. Values
are not combined, and an answer for an entry that was not asked is ignored.

## What the host does not do

- It does not cache an answer: the stores are asked at each `configShim`, `start` and `reconfigure`.
- It does not log a secret value. Its debug log, on the logger `com.diamondq.tengri.Tengri`, names the filled entries and
  never a value.
- It never looks up the config of a `ConfigSource` component, which the host gives itself.

## Turning it off

The lookup is on by default. `Tengri.builder().configurationLookup(false)` turns it off, and the host then queries no
store even when an instance exists. With no `ConfigSource` instance running, the host behaves as it did without the
lookup.
