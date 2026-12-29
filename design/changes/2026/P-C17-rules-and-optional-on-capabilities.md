# P-C17 Rules and optional values on a capabilities record

Summary: P-C17 Status: done Scope: project Desc: Let the interface schema say a rule on a capabilities record and an optional capability, which medialy needs for its speech engine and its voice designer.

- *Created:* 2026-12-28
- *Spawned:* `ES-D25`, `ES-D26`, `JH-I49`, `JH-I50`, `JH-I51`
- *Outcome:* ES-D25 and ES-D26 were approved by the user, and their three items are done: `JH-I49` (reader, generator and typed record), `JH-I50` (the filter) and `JH-I51` (the helper and the four shims).

Source: the run of medialy's `medialy-AP-I75` (first integration of Tengri), where the user chose "add to Tengri" for both requests (medialy's `medialy-P-C118`).

## Why

Medialy's capability records had checks that the Tengri schema cannot say, and a value that may be absent.

1. **A rule on a capabilities record.** A record can have `rules:` (`ES-D15`), but the capabilities record of an interface takes none. Medialy's records require at least one voice kind, `parallelism` of 1 or more and `maxDescriptionLength` of 1 or more. Without a rule, each plugin and each host must check again.
2. **An optional capability.** A capability value is a boolean, an integer, text, a list of text or an enum (`ES-D5`), and cannot be absent. Medialy's speech engine has a `pronunciationType` that some engines do not have, and is forced to use an empty text for none. Look for an optional capability, and how the filter of `ES-D11` treats an absent value.

## The design in brief

- `capabilityRules:` beside `capabilities:`, in the form of the `rules:` of a record, over the bare capability names (`ES-D25`). The typed `<Interface>Capabilities` record enforces them, on a descriptor and on the answer of an instance.
- An optional capability is written `name: text?` and is a name left out (`ES-D26`). The filter is false for a comparison on it, and `(name=*)` tests that a value is there.
- The items are `JH-I49` (reader, generator, typed record), `JH-I50` (the filter) and `JH-I51` (the four shims and the helper). The decisions are `proposed` until the user approves them.

## Not in this change

- A default body for a method. Medialy works within the schema for it.
- A rule on the wire of the plugin shim interface: `CapabilityValue` does not change, and the receiver checks the rules with the interface (`ES-D25` point 4).
- A wildcard other than the presence test `(name=*)` in the filter.

## Questions to settle when accepted

1. *(done; by ES-D25, ES-D26)* How is a rule on a capabilities record said, and what does an absent capability do in the filter? A `capabilityRules:` key; an optional capability written with `?` and left out; a comparison on it is false, and `(name=*)` is a presence test. The rules are checked on the descriptor and on the answer of an instance.
