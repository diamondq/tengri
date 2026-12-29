<!-- covers: JT-I1, JT-I2, JT-I3, JT-I4, JT-I5, JT-D1, JT-D3, JT-D4, JT-D5, JT-D6, JT-D7, JT-D8, EO-D23, EO-D25, EO-D26, EO-D28, JH-I44, JT-I6, JH-D35, JH-I56, JT-I8, JH-D41, JH-D42 -->
# Writing a plugin as a JAR

The Tengri JAR shim (`tengri-java-shim-jar`) loads the plugin JARs of a folder and gives their plugins to a host. A JAR
says what it holds in the main section of its `MANIFEST.MF`, and needs no other resource. The shim is a plugin shim
(`JarPluginShim`): the Tengri object makes it itself, so a host only names the folder and puts the shim JAR on its class
path.

## The headers

| Header | Meaning |
|---|---|
| `Tengri-Plugins` | a comma-separated list of plugin ids (letters, digits, `.`, `_` and `-`) |
| `Tengri-Plugin-<id>-Interface` | the fully qualified name of the Java plugin interface |
| `Tengri-Plugin-<id>-InterfaceId` | required: the id of the YAML interface that the plugin implements |
| `Tengri-Plugin-<id>-Class` | the entry class: it implements the interface and has a public constructor with one `PluginConfig` parameter |
| `Tengri-Plugin-<id>-Capabilities` | optional: a comma-separated list of `name=value` |
| `Tengri-Plugin-<id>-Config` | optional: a comma-separated list of the names of the config entries of the plugin |
| `Tengri-Plugin-<id>-AutoStart` | optional: `true` starts one instance when the shim is configured |

The plugin id of the plugin is the `<id>`. When two JARs list the same `<id>`, the first JAR by file name wins and the
other is skipped with a logged warning.

A capability value is `true` or `false` (a boolean), an integer, or else text; with no header the plugin has no
capabilities. A long line is wrapped at 72 bytes with the standard manifest continuation (a new line that starts with one
space), which the `jar` tool and the Maven JAR plugin do for you.

A JAR can hold several plugins: list several ids, each with its own headers, whether they implement the same interface
or different ones.

```
Tengri-Plugins: fast,small
Tengri-Plugin-fast-Interface: com.example.Greeter
Tengri-Plugin-fast-InterfaceId: Greeter
Tengri-Plugin-fast-Class: com.example.FastGreeter
Tengri-Plugin-fast-Capabilities: gpu=true,version=2
Tengri-Plugin-small-Interface: com.example.Greeter
Tengri-Plugin-small-InterfaceId: Greeter
Tengri-Plugin-small-Class: com.example.SmallGreeter
Tengri-Plugin-small-AutoStart: true
```

## Config entries

`Tengri-Plugin-<id>-Config` names the entries. For each name `<n>`, these headers describe the entry:

| Header | Meaning |
|---|---|
| `Tengri-Plugin-<id>-Config-<n>-Kind` | required: `flag`, `number`, `text` or `texts` |
| `Tengri-Plugin-<id>-Config-<n>-Description` | required: what the entry is |
| `Tengri-Plugin-<id>-Config-<n>-Required` | `true` or `false` (`false` when absent) |
| `Tengri-Plugin-<id>-Config-<n>-Secret` | `true` or `false` (`false` when absent) |
| `Tengri-Plugin-<id>-Config-<n>-Default` | the default, as text (none when absent) |

With no `Config` header the plugin has no entries. The shim checks the value of an entry that is given (a `flag` is
`true` or `false`, a `number` is a whole number) and that a required entry with no default has a value; a failure is a
`ConfigInvalid` that names the entry.

## The entry class

The entry class has a public constructor with one parameter, a `PluginConfig`. A constructor without parameters is not
used, and a class that has only that is skipped with a logged warning. `start` makes a new object with the config of the
call; `restart` closes the old object first and then makes a new one with the config that the instance had; `reconfigure`
makes a new object with the new config under the same instance id, unless the object takes the config in place (see "A
plugin that takes its config in place"). Both swap the object behind the stable proxy, so the host keeps the same plugin
object (see "The stable proxy"). If the constructor fails in `reconfigure`, the instance keeps its old object and config
and the call fails. If it fails in `restart`, the old object is already closed: the call fails with `PluginFailed`, the
instance stays in `running()` with no object (a call on its plugin object raises `IllegalStateException` at once), and
`stop` removes it. A plugin that starts automatically gets an empty `PluginConfig`, so the defaults of its entries must
be enough. An object that implements `AutoCloseable` is closed when it is replaced or stopped.

## Capabilities of an instance

An instance starts with the capability values of the `Capabilities` header. When the interface of the plugin has
`instanceCapabilities`, the plugin object has a method `capabilities(described)`, where `described` is the typed record
of the capabilities, filled with the values of the header. The shim calls it on the new object after `start` (before
`start` returns), `restart` and `reconfigure`, and after the start of a child (with the values of its parent as
`described`). The answer replaces the whole set of the values of the instance, with no merge; `running()`, `find` and
the capability filter then see the answer. When the method returns `null` or an empty `Optional`, or the object does not
override it, the values of the header stand, also after an earlier answer. The host adds `pluginId` itself, so an answer
never holds it. If the call throws, `start` fails with `PluginFailedException` and no instance is made, and a failed
`reconfigure` keeps the old object, config and values (a failed `restart` leaves the instance with no object, see "The
entry class").

## Auto start

A plugin whose `AutoStart` is `true` is started once, when the shim is configured for the first time, with an empty
config. Its instance is in `running()`. If it does not start, a warning is logged and the plugin stays discoverable. Any
other value, or no header, means no auto start, and so does a JAR that a later `discover` finds.

## What the shim skips

- A JAR with no `Tengri-Plugins` header holds no plugin and is skipped without a message.
- A plugin whose header is missing or malformed (no `Interface`, `InterfaceId` or `Class`, an unknown class, a class that
  does not implement the interface or has no `PluginConfig` constructor, a malformed capability or config entry, a
  malformed or repeated id) is skipped with a logged warning. The other plugins of the JAR and of the folder are still
  loaded.

## Class loading

Each JAR gets its own class loader whose parent is the class loader of the shim, so the plugin interface classes are
shared with the host. Put the interface on the host class path, not in the plugin JAR. The class loader of a JAR is opened
with the first instance of one of its plugins and closed with the last.

## Using it

The shim has one config entry, `folder` (text, required): the folder whose `*.jar` files, and not those of its
sub-folders, are scanned. `discover` rescans the folder and, given the seed of an earlier result, returns only the new or
changed plugins and the removed ones. A later `configShim` replaces the folder, starts no auto-start instance again and
leaves the running instances as they are.

```java
Tengri tengri = Tengri.builder().jarShimConfig(new PluginShimConfig(Map.of("folder", "plugins"))).build();
Optional<TengriInstance<Greeter>> greeter = tengri.provider(Greeter.class).get("(gpu=true)", StartPolicy.IF_NONE);
```

The capabilities are matched with the capability filter (`capability-filter.md`).

## A plugin that returns plugins

An interface whose schema has a method that returns a plugin of the interface itself, `plugin(Name)` (ES-D20), is
generated with the annotation `@TengriReturnsPlugin` (`interface-schema-mappings.md` has the schema form). What the core
API gives a shim for this (JH-I44) is `TengriProxy`, `PluginChildren` and `Tengri.instanceOf`: a plugin that such a
method returns is a child instance, which the host does not list in `find` and `get`, which the caller stops with
`Tengri.stop` (after `Tengri.instanceOf` has given its instance), and which ends with its parent. A method that returns
the plugin itself, or an instance that it got from the provider, makes no child.

The Tengri JAR shim does this for a plugin of a JAR (JT-D8). It finds the marked plugin interface from the `InterfaceId`
header and the interfaces of the plugin object, and gives the host the proxy of the core API around the object. Every
plugin interface gets this proxy, marked or not (JH-D41): it is the one plugin object of the instance for its whole life,
and the core API gives the shim the handle that swaps the real object behind it (`TengriProxy.handle`; see "The stable
proxy" below). Then:

- A method that returns a new object makes a child instance. Its plugin id is `<pluginId>/<method>` (for example
  `a/withModel`), its interface is that of its parent, its `parentInstanceId` is the instance that made it, and its
  capability values start as those of its parent. When the interface has `instanceCapabilities`, the new object is asked
  `capabilities(parentValues)` and its answer replaces them. The caller gets the object, wrapped. The object comes from
  the class loader of the JAR, which stays open until the parent has stopped, because the stop of a parent stops its
  children first.
- A method that returns the plugin itself, or an object that the host already knows (an instance from the provider,
  `Tengri.instanceOf`), returns that instance as it is: no child, no `parentInstanceId`, still listed by `find`, and the
  stop of the producer does not stop it.
- `Tengri.stop` of a child closes its object when it is an `AutoCloseable`, and a call on the stopped child raises
  `IllegalStateException`. The stop of a parent (also the last instance of its JAR, which then closes the class loader)
  and the close of the host stop the children first.
- `restart` and `reconfigure` of a child raise `NotRestartable`. A child is private: `find` and `get` skip it.
- A `restart` or `reconfigure` of a parent that succeeds stops its children first, the deepest first (EO-D28), once the
  new object is made and has answered its capabilities and before it serves a call. A call on a stopped child raises
  `IllegalStateException`, and the caller makes a new child by calling the method again on the parent. A `reconfigure`
  that fails before the swap leaves the old object, its config and its children running. A `restart` that fails has
  closed the old object already (JH-D42 point 4): the instance has no object, and its children, which the failure did not
  stop, run until `stop` of the instance stops them.

```java
HandleApi translator = provider.get("(pluginId=translator)", StartPolicy.IF_NONE).orElseThrow().plugin();
HandleApi french = translator.withModel("fr");           // a new object: a child instance
PluginInstance childInstance = tengri.instanceOf(french).orElseThrow();   // its parentInstanceId is the translator's
provider.find("(pluginId=translator)").size();            // 1: the child is not listed
tengri.stop(childInstance);                               // closes the object of french if it is AutoCloseable
```

The test `JarPluginShimChildrenTest` in `tengri-java-shim-jar` runs these cases.

## A plugin with an any

An `any` of the schema is an `Object` in Java (JH-D32). The Tengri JAR shim checks its tag on each call, so that a JAR
plugin refuses what a remote one refuses (JH-D35 point 2). When a method of the plugin interface has an `any` in a
parameter or in the result (also inside a list, a map, an optional or a record), the host gets the proxy of the core API
around the object, also when the interface is not marked `@TengriReturnsPlugin`. The proxy checks the arguments before the
call and the result after it with the tag check of the core API (`AnyCallCheck`): an `Object` that is not a `Long`, a
`Double`, a `Boolean`, a `String`, a `byte[]`, a `Path`, a `List`, a `Map` or a generated record or enum (and a null where
the type is not `@Nullable`) raises a `TengriInvalidCallException` that names the argument or the result. An interface
with no `any` and no mark gets the same proxy, which checks nothing and only holds the swappable object.

The test `JarPluginShimAnyTest` in `tengri-java-shim-jar` runs these cases.

## The stable proxy

The plugin object that a host gets for an instance is one proxy of the core API, `TengriProxy`, for the whole life of the
instance (JH-D41). It implements the plugin interface only. `restart` and `reconfigure` of the shim swap the real object
behind it, so the object that the host holds, its `TengriInstance` and the instance id stay the same, and
`Tengri.instanceOf` and `Tengri.knownInstance` find the instance through it. `TengriProxy.unwrap` gives the real object
that is behind a proxy now.

The proxy is running, swapping or stopped (`TengriProxy.State`), and the shim sets it through the `TengriProxy.Handle`
that `TengriProxy.handle(object)` gives:

- A call that has begun when a swap starts finishes on the object it began on, and the shim closes that object after its
  running calls (`beginSwap`, `awaitDrained`, then `install`; `swap` does the three).
- A call on a swapping proxy waits until the new object is in place, and raises `IllegalStateException` when the wait
  passes the limit, 5 seconds unless the host sets another (`Handle.waitLimit`).
- A call on a stopped proxy (a child too), or on an instance that has no object, raises `IllegalStateException` at once.

The tests `TengriProxyTest` (`jh_d41_*`) in `tengri-java-api` run these cases.

## A plugin that takes its config in place

The entry class of a plugin (it has a constructor that takes the `PluginConfig`, JT-D7) may also implement
`TengriReconfigurable` of the core API (JH-D42):

```java
public final class Translator implements TranslatorApi, TengriReconfigurable {
  public Translator(PluginConfig config) { /* first config */ }

  @Override
  public void reconfigure(PluginConfig config) throws Exception {
    // take the new values; the config is checked and filled by the host
  }
}
```

`reconfigure` of the instance then checks and fills the config (JH-D18, EO-D19) and calls this method on the object, with
no swap and no wait, so the object handles its own concurrent calls. The shim then asks `capabilities` and stops the
children (EO-D28). When the method throws, or `capabilities` fails, `reconfigure` raises `PluginFailed` and the instance
keeps its old config and values, so the object must stay consistent when its method throws. A class that does not
implement the interface is replaced: the shim makes a new object with the new config, swaps it in behind the stable
proxy and closes the old one. The proxy does not implement `TengriReconfigurable`; the shim asks the real object
(`TengriProxy.unwrap`). `restart` always makes a new object.

The tests `TengriProxyTest` (`jh_d42_*`) in `tengri-java-api` run the core API side, and `JarPluginShimTest`
(`jh_d41_*`, `jh_d42_*`) in `tengri-java-shim-jar` runs the Tengri JAR shim: the same object after `restart` and
`reconfigure`, a `restart` that closes first and leaves no object when it fails, a stopped instance whose proxy raises,
and `reconfigure` in place.
