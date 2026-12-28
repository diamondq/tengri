<!-- covers: JE-I2, JE-I3, JE-I4, JE-I5, JE-D1, JE-D2, JE-D3, JE-D4, EO-D23, EO-D25, EO-D26, EO-D28, JH-I44, JE-I6, JH-D35 -->
# Embedded plugins

An embedded plugin is a plugin that runs in the host process and that the host registers in code. Nothing is scanned: the
host names each plugin. The embedded shim (`tengri-java-shim-embedded`) holds the registrations and gives them to the
Tengri object as a plugin shim (`EmbeddedPluginShim`). The Tengri object makes the shim itself, so a host only puts the
shim JAR on its class path next to `tengri-java-core` and `tengri-java-shim-jar`. The record `EmbeddedPlugin` and the
interface `EmbeddedPluginRegistry` are in the core API, so a host and a plugin author need no dependency on the shim to
compile.

## The EmbeddedPlugin record

| Part | Meaning |
|---|---|
| `pluginId` | the id of the plugin, unique among the embedded plugins of one Tengri object |
| `interfaceId` | the id of the YAML interface that the plugin implements |
| `capabilities` | a map of capability names to `CapabilityValue` (a flag, a number, text or a list of texts); `null` means none |
| `entries` | the `ConfigEntryDescription`s of the config the plugin takes; `null` means none |
| `autoStart` | `true` starts one instance with an empty config (see below) |
| `ownsObject` | `true` closes the plugin object when its instance stops (see below) |
| `factory` | a `Function<PluginConfig, Object>` that makes the plugin object, which implements the plugin interface |

`EmbeddedPlugin.of(pluginId, Greeter.class, capabilities, entries, autoStart, ownsObject, factory)` takes the
`interfaceId` from the `@TengriInterface` of the interface class; the canonical constructor takes it as text. An empty
plugin id or interface id, or a missing factory, is a `TengriInvalidCallException`.

## Registering and removing

The builder takes any number of plugins, and the Tengri object takes and drops them later:

```java
Tengri tengri = Tengri.builder()
  .jarShimConfig(new PluginShimConfig(Map.of("folder", pluginFolder.toString())))
  .embeddedPlugin(friendly)
  .build();

tengri.embeddedPlugin(german);          // a later registration
tengri.removeEmbeddedPlugin("german");  // stops its running instances first, then removes it
```

- A plugin id that is already registered is a `TengriException`: at `build()` for the builder, at the call for a later
  registration. Removing an id that is not registered does nothing.
- `build()` makes the shim, calls `register` for each plugin of the builder and then configures the shim. A later
  registration or removal calls the `EmbeddedPluginRegistry` of the shim. A Tengri object whose class path has no
  embedded shim raises a `TengriException` that names the missing class when a plugin is registered.
- The shim keeps a `seed` that changes with each registration or removal, so a `discover` call with the seed of an
  earlier result returns only the plugins added and removed since then. An unknown seed gives a full result.

## The factory and the config

`start` calls the factory with the `PluginConfig` of the call and makes a new object each time. A host that wants one
object returns that same object from the factory. `restart` calls the factory again with the config that the instance
had, and `reconfigure` calls it with the new config under the same instance id; if the factory throws, the instance
keeps its old object and config and the call fails. `describe` returns the entries and the capability values of the
registration; the shim itself has no entries, so `configShim` of an empty config succeeds.

## Capabilities of an instance

An instance starts with the capability values of its registration. When the interface of the plugin has
`instanceCapabilities`, the plugin object has a method `capabilities(described)`, where `described` is the typed record
of the capabilities, filled with the values of the registration. The shim calls it on the new object after `start`
(before `start` returns), `restart` and `reconfigure`, and after the start of a child (with the values of its parent as `described`). The answer replaces the whole set
of the values of the instance, with no merge; `running()`, `find` and the capability filter then see the answer. When
the method returns `null` or an empty `Optional`, or the object does not override it, the values of the registration
stand, also after an earlier answer. The host adds `pluginId` itself, so an answer never holds it. If the call throws,
`start` fails with `PluginFailedException` and no instance is made, and a failed `restart` or `reconfigure` keeps the old
object, config and values.

## Auto start

A plugin with `autoStart` is started once with an empty `PluginConfig`, so the defaults of its entries must be enough:
when the shim is configured at `build()`, or, for a plugin registered later, when it is registered. The instance is in
`running()`. A factory that fails is a logged warning, and the plugin stays registered.

## Closing the object

`stop` closes the plugin object only when it implements `AutoCloseable` and the registration has `ownsObject`. A host
that hands out an object that it owns itself leaves `ownsObject` `false`. Removing a plugin stops its instances, so it
closes the objects in the same way.

## The order of the shims

The Tengri object has two shims, and the embedded shim comes first, so `find` lists the embedded instances before those
of the JAR shim. A plugin id that is in both shims is no clash, because the instance id carries the name of the shim.

## Worked example

The interface and the plugin class of the author, which has one config entry and is closed when its instance stops:

```java
@TengriInterface("Greeter")
public interface Greeter {
  String greet();
}

final class FriendlyGreeter implements Greeter, AutoCloseable {
  private final String name;

  FriendlyGreeter(PluginConfig config) {
    this.name = config.settings().getOrDefault("name", "world");
  }

  public String greet() { return "Hello, " + name; }

  public void close() { /* release what the object holds */ }
}
```

The host registers it, starts it and asks for it by capability:

```java
EmbeddedPlugin friendly = EmbeddedPlugin.of("friendly", Greeter.class,
  Map.of("language", new CapabilityValue(null, null, "en", null)),
  List.of(new ConfigEntryDescription("name", "Who to greet", ConfigEntryKind.text, false, false, "world")),
  false, true, FriendlyGreeter::new);

Tengri tengri = Tengri.builder()
  .jarShimConfig(new PluginShimConfig(Map.of("folder", pluginFolder.toString())))
  .embeddedPlugin(friendly)
  .build();

TengriProvider<Greeter> provider = tengri.provider(Greeter.class);
Optional<TengriInstance<Greeter>> got = provider.get("(language=en)", StartPolicy.IF_NONE,
  new PluginConfig(Map.of("name", "Tengri")));
got.orElseThrow().plugin().greet();     // "Hello, Tengri"

tengri.embeddedPlugin(friendly);        // TengriException: the id is already registered

tengri.embeddedPlugin(EmbeddedPlugin.of("german", Greeter.class,
  Map.of("language", new CapabilityValue(null, null, "de", null)), null, true, false,
  config -> (Greeter) () -> "Hallo"));
provider.find("(language=de)").size();  // 1: the plugin started by itself

tengri.stop(got.get().instance());      // closes the FriendlyGreeter, which the registration owns
tengri.removeEmbeddedPlugin("german");  // stops its instance, then removes the plugin
```

The test `EmbeddedPluginManualExampleTest` in `tengri-java-shim-embedded` runs this example.

## A plugin that returns plugins

An interface whose schema has a method that returns a plugin of the interface itself, `plugin(Name)` (ES-D20), is
generated with the annotation `@TengriReturnsPlugin`, and the factory of an embedded plugin for it returns an object whose
method returns another object of that interface (`interface-schema-mappings.md` has the schema form). What the core API
gives a shim for this (JH-I44) is `TengriProxy`, `PluginChildren` and `Tengri.instanceOf`: a plugin that such a method
returns is a child instance, which the host does not list in `find` and `get`, which the caller stops with
`Tengri.stop` (after `Tengri.instanceOf` has given its instance), and which ends with its parent. A method that returns
the plugin itself, or an instance that it got from the provider, makes no child.

The embedded shim does this for an embedded plugin (JE-D4). It finds the marked plugin interface from the interface id
of the plugin and the interfaces of the object that the factory made, and gives the host the proxy of the core API
around that object. A plugin whose interface is not marked and has no `any` gets the real object, as before. Then:

- A method that returns a new object makes a child instance. Its plugin id is `<pluginId>/<method>` (for example
  `translator/withModel`), its interface is that of its parent, its `parentInstanceId` is the instance that made it, and
  its capability values start as those of its parent. When the interface has `instanceCapabilities`, the new object is
  asked `capabilities(parentValues)` and its answer replaces them. The caller gets the object, wrapped.
- A method that returns the plugin itself, or an object that the host already knows (an instance from the provider,
  `Tengri.instanceOf`), returns that instance as it is: no child, no `parentInstanceId`, still listed by `find`, and the
  stop of the producer does not stop it.
- `Tengri.stop` of a child closes its object when it is an `AutoCloseable`, whether or not the plugin has
  `ownsObject`, and a call on the stopped child raises `IllegalStateException`. The stop of a parent, the removal of its
  plugin and the close of the host stop its children first.
- `restart` and `reconfigure` of a child raise `NotRestartable`. A child is private: `find` and `get` skip it.
- A successful `restart` or `reconfigure` of a parent stops its children, deepest first, once the new object is made and
  has answered `capabilities`, and before it serves a call (EO-D28). A call on a stopped child raises
  `IllegalStateException`, and the caller makes a new child by calling the method again. A `restart` or `reconfigure`
  that fails (a factory error, a bad config, a failed `capabilities` call) leaves the old object, its config and its
  children as they were.

```java
HandleApi translator = provider.get("(pluginId=translator)", StartPolicy.IF_NONE).orElseThrow().plugin();
HandleApi french = translator.withModel("fr");           // a new object: a child instance
PluginInstance childInstance = tengri.instanceOf(french).orElseThrow();   // its parentInstanceId is the translator's
provider.find("(pluginId=translator)").size();            // 1: the child is not listed
tengri.stop(childInstance);                               // closes the object of french if it is AutoCloseable
```

The test `EmbeddedPluginShimChildrenTest` in `tengri-java-shim-embedded` runs these cases.

## A plugin with an any

An `any` of the schema is an `Object` in Java (JH-D32). The embedded shim checks its tag on each call, so that an
embedded plugin refuses what a remote one refuses (JH-D35 point 2). When a method of the plugin interface has an `any` in
a parameter or in the result (also inside a list, a map, an optional or a record), the host gets the proxy of the core
API around the object, also when the interface is not marked `@TengriReturnsPlugin`. The proxy checks the arguments before
the call and the result after it with the tag check of the core API (`AnyCallCheck`): an `Object` that is not a `Long`, a
`Double`, a `Boolean`, a `String`, a `byte[]`, a `Path`, a `List`, a `Map` or a generated record or enum (and a null where
the type is not `@Nullable`) raises a `TengriInvalidCallException` that names the argument or the result. An interface
with no `any` and no mark gets the real object.

The test `EmbeddedPluginShimAnyTest` in `tengri-java-shim-embedded` runs these cases.

## Notes for a host and its tests

- `provider.find` and `provider.get` reject a null or blank filter; there is no call that matches everything. A filter
  that matches every plugin is a negation of a capability that none has, such as `(!(zz=true))`. The capability filter is
  described in `capability-filter.md`.
- `Tengri.builder()` always makes the Tengri JAR shim too (`jar-plugins.md`), so `tengri-java-shim-jar` must be on the
  class path, and `jarShimConfig` needs a `folder` that exists, even when the host has no JAR plugin; the JAR shim's
  configuration fails otherwise. In a test, use a temporary folder.
