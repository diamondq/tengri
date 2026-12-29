# tengri design

This file names the layers and subsystems that the whole tool is built on: the status overview, the id prefixes and the checks all read it. The first layer is the lowest, and a layer builds on the ones before it. A subsystem's prefix is its layer's letter plus one or two letters, and its folder holds `design.md`. The grammar is in `dq-design skill --reference readme-format.md`.

## E: Ecosystem

The component ecosystem as a whole: what tengri is, the concepts that every other part builds on, and the rules that hold across all of it.

| Prefix | Name | Folder |
|---|---|---|
| `EO-` | Overview | `overview/` |
| `ES-` | Contract Schema | `schema/` |
| `EH-` | HTTP Binding | `http-binding/` |
| `EX-` | Process Binding | `process-binding/` |

## Languages

Each language that tengri supports is represented by a layer of its own, after the layer `E` that it builds on. The
layer has a subsystem for the host implementation in that language, and a subsystem for each shim of that language.
The subsystem of a shim also holds the details of how a component is implemented under that shim.

## J: Java

The first supported language (`P-C4`): the Java host and the shims of Java. Two shims are always available. `JT-` is the
Tengri JAR shim: a shim for components that are JARs in a folder, whose `MANIFEST.MF` headers hold what is needed to load
the component dynamically, so it can load further shims. `JE-` is the embedded shim, which loads only embedded components and
so cannot have new shims added dynamically.

| Prefix | Name | Folder |
|---|---|---|
| `JH-` | Host | `java-host/` |
| `JE-` | Embedded Shim | `java-embedded-shim/` |
| `JT-` | Tengri JAR Shim | `java-tengri-jar/` |
| `JP-` | HTTP Shim | `java-http-shim/` |
| `JX-` | Process Shim | `java-process-shim/` |
