# P-C6 The Tengri JAR shim implements the shim contract

Summary: P-C6 Status: done Scope: project Desc: Rework the Tengri JAR shim (`JT-I1`) so that it implements the `Shim` contract (`P-C5`), configured with the folder to scan, with the new manifest headers `InterfaceId`, `AutoStart` and `Config`, and replace `TengriComponentSource` by the shim contract in the host.

- *Created:* 2026-12-27
- *Spawned:* `JT-D4`, `JT-D5`, `JT-D6`, `JT-D7`, `JT-Q1`, `JT-I2`, `JH-D16`, `JH-D17`, `JH-D18`, `JH-D19`, `JH-D20`, `EO-D17`, `EO-D18`, `JH-I18`, `JH-I19`, `JH-I21`, `JH-I22`
- *Outcome:* The Tengri JAR shim implements the shim contract (`JarShim`, JT-I2), with the `folder` entry and the headers `InterfaceId`, `Config` and `AutoStart` (JT-D4 to JT-D7). `TengriComponentSource` is gone: the Tengri object makes the shim from its config and the finder has `find`, `acquire` with a `StartPolicy` and `stop` (JH-I19; JH-D16 to JH-D20, EO-D18). An instance has its own capability values (JH-I21, EO-D17), the Java interface of a shim has `resolve` (JH-I18), and `@Contract` gives the contract id (JH-I22). The embedded shim is still not built, so the Tengri object makes only the Tengri JAR shim.

Source: the user's request of 2026-12-27 for a change that describes the Tengri JAR shim, and the user's answers on the
shape of its manifest headers and of the replacement of `TengriComponentSource`.

## Why

The Tengri JAR shim of `JT-I1` is `JarComponentSource`, a `TengriComponentSource` made with a folder and read once. `P-C5`
(`EO-D14`, `EO-D15`) gave the shim contract instances, discovery and configuration, and `Shim.yaml` is now the
only shape that a shim has. The JAR shim must implement it, with the folder that it scans as its configuration, and the
host must use it in place of `TengriComponentSource`. `JT-I1` stays as the record of what was done, and `JT-D1` and
`JT-D3` still hold, except where this change modifies `JT-D3`.

## Direction already set

1. **Implements `Shim`.** The Tengri JAR shim implements every operation of `Shim` (`EO-D14`, `EO-D15`).
2. **Shim config: the folder.** `describeShim` returns one entry, `folder` (kind text, required, no default, not
   secret): the folder whose `*.jar` files are scanned, not its sub-folders, as in `JT-I1`. `configShim` raises
   `ConfigInvalid` for `folder` when the value is absent or is not a folder. A later `configShim` gives the folder for
   later scans and starts; the shim documents what happens to the instances that run.
3. **Component identity.** The `componentId` of a `ComponentRef` is the `<id>` of the manifest (`JT-D3`). Ids are unique for a
   shim, so when two JARs list the same `<id>` the first JAR by file name wins and the other is skipped with a logged
   warning, as for any malformed component.
4. **The contract id.** Contracts are written in YAML and do not depend on a language, so the contract id of a
   component (`ES-D6`) is not the name of a Java interface. A new main-section header `Tengri-Component-<id>-ContractId`
   holds the YAML contract id, is required, and is the `contractId` of the `ComponentRef`. `Tengri-Component-<id>-Interface`
   stays the fully qualified name of the Java interface that the entry class implements. A component without
   `InterfaceId` is skipped with a logged warning, as for any malformed header.
5. **Config entries of a component.** A new optional header `Tengri-Component-<id>-Config` describes the config entries that
   `describe` returns (`ConfigEntryDescription`); with no header, the component has no entries. Its syntax is a question
   below.
6. **Auto start.** A new optional header `Tengri-Component-<id>-AutoStart` with the value `true` makes the shim start one
   instance of that component as soon as `configShim` has succeeded, with an empty config, so the defaults of its entries
   must be enough. Such an instance is listed by `running()` (`EO-D14` point 5), and has no `start` call behind it.
7. **`TengriComponentSource` goes.** `TengriComponentSource` is replaced by `Shim`: the host (`Tengri`, in
   `tengri-java-core`) takes shims, and finds the components through `discover`, `describe` and `start`. No adapter is
   kept. The part of the host that this needs is a question below.
8. **Instances.** Each `start` makes a new instance of the entry class (a new object, no longer one shared object),
   with a table of instances for `stop`, `restart`, `reconfigure` and `running`. The class loader of a JAR is opened
   with the first instance of one of its components and closed with the last (`EO-D14` point 6).
9. **Discovery.** `discover` scans the folder. Its seed stands for the JAR files seen (their names and modification
   times), so that a call with that seed returns the new or changed components in `components` and the gone ones in
   `removed`.

## Scope

- The new decisions, which modify `JT-D3` (the three headers, the `componentId` rule), and a new implementation item that
  builds on `JT-I1`.
- `JarComponentSource` and its tests (`JarComponentSourceTest`, `jt_d1_*`, `jt_d3_*`), which move to the `Shim`
  shape and gain tests for the new headers, the instances, `discover` and the auto start.
- `manual/jar-components.md`, with the new headers and the folder entry.
- `Tengri`, `ComponentFinder` and `TengriHostApiTest` in `tengri-java-core`, as far as the question on the host says.
- The evidence of `JT-I1` and of `JH-I2` (the host API), which name `TengriComponentSource`.

## Not in this change

- Asynchronous start, readiness, health, and long-term storage of instances (`P-C5` leaves them out).
- The embedded shim, which has its own design and is changed apart.
- A component written in another language.

## Questions to settle when accepted

1. *(done; by JT-D4)* What is the syntax of `Tengri-Component-<id>-Config`? The manifest holds text, so an entry needs its name,
   kind, description, required, secret and default in one line. A proposal: a comma-separated list of entry names in
   `Tengri-Component-<id>-Config`, and for each name `<n>` the headers `Tengri-Component-<id>-Config-<n>-Kind` (`flag`,
   `number`, `text` or `texts`), `-Description`, `-Required`, `-Secret` and `-Default`, which follows the style of
   `JT-D3`. Is that right, or do you prefer a single header with a different format?
2. *(done; by JT-D5)* What happens when an auto start fails, because the component does not start or because its defaults are not
   enough? A proposal: the shim logs a warning, the component stays discoverable, and `configShim` still succeeds, so one
   bad component does not stop the others (as `JT-D3` does for a malformed header).
3. *(done; by JT-D5)* Does the auto start happen only at `configShim`, or also for a component that a later `discover` finds in a
   new JAR? A proposal: only at `configShim`, because the host calls `discover` and `start` itself afterwards.
4. *(done; by JH-D16)* How much of the host is in this change? `Tengri.builder().source(...)` and `finder(Class).find(filter)`
   (`JH-I2`) are built on `TengriComponentSource`, and filter is matched on the capabilities of an object that is
   already made. With `Shim`, the host would call `discover`, match the capability values of `describe` with the
   filter, `start` the component and cast the instance. A proposal: the host rework is a part of this change, because
   direction 7 leaves no adapter; the alternative is to record it as a change of its own that this one waits for.
5. *(done; by JH-D17)* How does the host get from an `InstanceRef` to a Java object of the contract? The contract of
   `Shim` returns an instance id, not an object. A proposal: the Tengri JAR shim also offers `Object resolve(
   InstanceRef)`, which is a Java-only method outside the YAML contract, because a shim in the same process can
   return the object itself and a shim that is not in the process returns a proxy.
