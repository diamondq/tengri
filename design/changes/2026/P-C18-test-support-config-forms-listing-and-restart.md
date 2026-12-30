# P-C18 Test support, config forms, a list of available components and a host restart

Summary: P-C18 Status: open Scope: project Desc: Give the Java test support a fake component and conformance tests, give config entries a decimal kind and an encoding for a list, list the available components and not only the running ones, and give the Tengri object a restart of an instance, which medialy's voice designer needs.

- *Created:* 2026-12-28
- *Spawned:*
- *Outcome:*

Source: the run of medialy's `medialy-AP-I76` (the voice designer on Tengri), where the user chose "add to Tengri" for these four needs (`medialy-AP-D108`, tracked by `medialy-P-C119`).

## Why

1. **Test support.** `tengri-java-test-support` holds only a `package-info.java`. A host that writes a component needs a fake component helper and conformance tests that a component of any contract can run, so that each project does not write its own.
2. **Config forms.** `ComponentConfig` is a `Map<String, String>`, and `ConfigEntryKind` has `flag`, `number` (whole numbers, checked with `Long.parseLong`), `text` and `texts`, with no stated encoding for `texts` in a string map. Medialy's settings have decimal numbers and lists of strings. Look for a decimal kind and a defined encoding for a list.
3. **A list of the available components.** `ComponentFinder.find` lists running instances only, so a host cannot give a message that lists the names it could start. Look for a way to list the components that the descriptors name, with their capabilities, whether or not they run.
4. **A host restart.** The shim contract has `restart` and the `Tengri` object has `reconfigure` and `stop`, but no restart. A host that finds a component not answering needs to restart it and try again. Look for a restart on the `Tengri` object that calls the shim, with the rules of `EO-D35`: a restart of an instance does not stop what that instance created.

## Settled in discussion

These are the outcomes of the discussion with the user (2026-12-28). They are not yet decisions: when the change is accepted, each becomes one or more decisions and implementation items.

### Config forms (why 2)

- **A decimal kind.** `ConfigEntryKind` gets a new kind `decimal`. `number` stays a whole number, because components read it with `Long.parseLong`. The value of a `decimal` is a plain decimal point, no locale and no exponent, checked with `BigDecimal`, so `NaN` and `Infinity` are errors. This part waits for `P-C21`, which is done first and makes `ConfigEntryKind` and `ConfigEntryDescription` one shared type, so the kind is added once and not to the two copies (`shim` and `configuration`).
- **A list is one item on each line.** This is what the process and HTTP shims already do for their `folders` entry (`value.split("\\R")`), and it is now the rule for every `texts` entry.
- **A newline in an item is escaped with a backslash.** `\n` is a newline, `\r` a carriage return and `\\` a backslash. A backslash before any other character is an error, so that a later escape can be added without changing the meaning of a value that exists. The line terminator of the list is a `\n`, and a reader accepts `\r\n` and `\r` as well.
- **Empty list and empty item.** Each item ends with a newline when it is written, so the empty list is the empty text and a list of one empty item is `"\n"`. A reader accepts a last item with no newline, so a list written by hand (`a\nb`) reads as two items, and a single trailing newline is not an extra empty item.
- **A helper in the API.** One class of the core API, `ConfigTexts` in `com.diamondq.tengri`, has `String encode(List<String>)` and `List<String> decode(String)`, so the rule is written once and a host or a component does not split strings itself. `ComponentConfig` is a generated record and cannot hold the methods. `decode` raises an error for a bad escape, and the host uses it to check a `texts` value (as it uses `BigDecimal` for a `decimal`). The helper goes into the API module that `P-C19` makes.
- **The host checks the kind.** `checkConfig` now checks only that a required entry has a value. It also checks that a `flag`, `number`, `decimal` or `texts` value reads as its kind, for every shim, and the check in the embedded and JAR shims for `number` moves to the host.
- **The `folders` entry of the process and HTTP shims uses the same rule.** Both shims read `folders` with `ConfigTexts.decode`, and not with their own split on newlines. A Windows path then needs its backslashes doubled (`C:\\data`). This is a change of behaviour for a config that holds a single-backslash path, so the manuals (`manual/process-binding.md`, `manual/http-binding.md`), the tests and the examples that write a Windows `folders` value change with it, and a single backslash before a character that is not an escape is an error that names the entry, so a path written the old way fails at once and is not read wrongly.
- **A path may use a forward slash on every system.** `C:/data` is accepted on Windows as well as `C:\\data`, and `/opt/components` on Windows reads as it does on Unix. Java's `Path` already accepts a forward slash on Windows, so the shims only have to keep that and not reject or rewrite it. The manuals recommend the forward slash, because it needs no escape. A test on each of the two shims reads `C:/data` and the doubled backslash form and gets the same folder.
- **To check when it is done.** Whether any other `texts` entry (in the JAR manifest, in a shim of the embedded kind, or in a test component) is read with its own split, so that every `texts` entry follows the rule.

## Not in this change

- An error for a config entry that a component did not describe. Medialy works within the present behaviour.

## Questions to settle when accepted

1. *(settled in discussion, see above; waits for `P-C19`)* Is the decimal kind a new `ConfigEntryKind`, and how is a list encoded in the string map?
2. Is the list of available components on `ComponentFinder` or on `Tengri`, and does it start nothing?
