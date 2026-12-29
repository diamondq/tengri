# P-C18 Test support, config forms, a list of available plugins and a host restart

Summary: P-C18 Status: open Scope: project Desc: Give the Java test support a fake plugin and conformance tests, give config entries a decimal kind and an encoding for a list, list the available plugins and not only the running ones, and give the Tengri object a restart of an instance, which medialy's voice designer needs.

- *Created:* 2026-12-28
- *Spawned:*
- *Outcome:*

Source: the run of medialy's `medialy-AP-I76` (the voice designer on Tengri), where the user chose "add to Tengri" for these four needs (`medialy-AP-D108`, tracked by `medialy-P-C119`).

## Why

1. **Test support.** `tengri-java-test-support` holds only a `package-info.java`. A host that writes a plugin needs a fake plugin helper and conformance tests that a plugin of any interface can run, so that each project does not write its own.
2. **Config forms.** `PluginConfig` is a `Map<String, String>`, and `ConfigEntryKind` has `flag`, `number` (whole numbers, checked with `Long.parseLong`), `text` and `texts`, with no stated encoding for `texts` in a string map. Medialy's settings have decimal numbers and lists of strings. Look for a decimal kind and a defined encoding for a list.
3. **A list of the available plugins.** `TengriProvider.find` lists running instances only, so a host cannot give a message that lists the names it could start. Look for a way to list the plugins that the descriptors name, with their capabilities, whether or not they run.
4. **A host restart.** The shim interface has `restart` and the `Tengri` object has `reconfigure` and `stop`, but no restart. A host that finds a plugin not answering needs to restart it and try again. Look for a restart on the `Tengri` object that calls the shim, with the rules of `EO-D25` and the `NotRestartable` error for a child.

## Not in this change

- An error for a config entry that a plugin did not describe. Medialy works within the present behaviour.

## Questions to settle when accepted

1. Is the decimal kind a new `ConfigEntryKind`, and how is a list encoded in the string map?
2. Is the list of available plugins on `TengriProvider` or on `Tengri`, and does it start nothing?
