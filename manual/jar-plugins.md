<!-- covers: JT-I1, JT-D1, JT-D3 -->
# Writing a plugin as a JAR

The Tengri JAR shim (`tengri-java-shim-jar`) loads the plugin JARs of a folder and gives their plugins to a host. A JAR
says what it holds in the main section of its `MANIFEST.MF`, and needs no other resource.

## The headers

| Header | Meaning |
|---|---|
| `Tengri-Plugins` | a comma-separated list of plugin ids (letters, digits, `.`, `_` and `-`) |
| `Tengri-Plugin-<id>-Interface` | the fully qualified name of the plugin interface |
| `Tengri-Plugin-<id>-Class` | the entry class: it implements the interface and has a public constructor without parameters |
| `Tengri-Plugin-<id>-Capabilities` | optional: a comma-separated list of `name=value` |

A capability value is `true` or `false` (a boolean), an integer, or else text; with no header the plugin has no
capabilities. A long line is wrapped at 72 bytes with the standard manifest continuation (a new line that starts with one
space), which the `jar` tool and the Maven JAR plugin do for you.

A JAR can hold several plugins: list several ids, each with its own `Interface` and `Class`, whether they implement the
same interface or different ones.

```
Tengri-Plugins: fast,small
Tengri-Plugin-fast-Interface: com.example.Greeter
Tengri-Plugin-fast-Class: com.example.FastGreeter
Tengri-Plugin-fast-Capabilities: gpu=true,version=2
Tengri-Plugin-small-Interface: com.example.Greeter
Tengri-Plugin-small-Class: com.example.SmallGreeter
```

## What the shim skips

- A JAR with no `Tengri-Plugins` header holds no plugin and is skipped without a message.
- A plugin whose header is missing or malformed (no `Interface` or `Class`, an unknown class, a class that does not
  implement the interface, a malformed capability, a malformed or repeated id) is skipped with a logged warning. The
  other plugins of the JAR and of the folder are still loaded.

## Class loading

Each JAR gets its own class loader whose parent is the class loader of the shim, so the plugin interface classes are
shared with the host. Put the interface on the host class path, not in the plugin JAR.

## Using it

```java
try (JarPluginSource source = new JarPluginSource(Path.of("plugins"))) {
  Tengri tengri = Tengri.builder().source(source).build();
  List<Greeter> found = tengri.provider(Greeter.class).find("(gpu=true)");
}
```

The folder is read once, when the `JarPluginSource` is made, and each plugin is instantiated once. `find` matches the
capabilities with the capability filter (`capability-filter.md`).
