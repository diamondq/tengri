<!-- covers: JH-I84, JE-I2, JE-I3, JE-I4, JE-I5, JE-D1, JE-D2, JE-D3, JE-D4, EO-D23, EO-D35, EO-D26, JH-I44, JE-I6, JH-D35, JH-I27, EO-D21, JH-I56, JE-I8, JH-D41, JH-D42, JH-I55, JH-D40, JE-I9, EO-D33, JH-D43, JE-I10, JE-D5, JE-I11, EO-D36, JH-D49, JE-I12, JE-D6, JE-I13, JE-D7, JE-I15, JE-D8, JE-I16, JE-D9, JE-I17, JE-D10, JE-I18, JH-D69, JH-I91, JH-D68, JH-I93, JH-D70, JE-I14, EO-D44, JH-I85, EO-D46, JH-D66 -->
# Embedded components

An embedded component is a component that runs in the host process and that the host registers in code. Nothing is scanned: the
host names each component. The embedded shim (`tengri-java-shim-embedded`) holds the registrations and gives them to the
Tengri object as a shim (`EmbeddedShim`). The Tengri object makes the shim itself, so a host only puts the
shim JAR on its class path next to `tengri-java-api`, `tengri-java-impl` and `tengri-java-shim-jar`. The record `EmbeddedComponent` and the
contract `EmbeddedComponentRegistry` are in the core API, so a host and a component author need no dependency on the shim to
compile.

## The EmbeddedComponent record

| Part | Meaning |
|---|---|
| `componentId` | the id of the component, unique among the embedded components of one Tengri object |
| `contractId` | the full id of the YAML contract that the component implements (`ES-D30`) |
| `capabilities` | a map of capability names to `CapabilityValue` (a flag, a number, text or a list of texts); `null` means none |
| `entries` | the `ConfigEntryDescription`s of the config the component takes; `null` means none |
| `autoStart` | `true` starts one instance with an empty config (see below) |
| `ownsObject` | `true` closes the instance when its instance stops (see below) |
| `factory` | a `Function<ComponentConfig, Object>` that makes the instance, which implements the contract |

`EmbeddedComponent.of(componentId, Greeter.class, capabilities, entries, autoStart, ownsObject, factory)` takes the
`contractId` from the `@Contract` of the interface class; the canonical constructor takes it as text. An empty
component id or contract id, or a missing factory, is a `TengriInvalidCallException`.

## Registering and removing

The builder takes any number of components, and the Tengri object takes and drops them later:

```java
Tengri tengri = Tengri.builder()
  .jarShimConfig(new ShimConfig(Map.of("folder", componentsFolder.toString())))
  .embeddedComponent(friendly)
  .build();

tengri.embeddedComponent(german);          // a later registration
tengri.removeEmbeddedComponent("german");  // stops its running instances first, then removes it
```

- A component id that is already registered is a `TengriException`: at `build()` for the builder, at the call for a later
  registration. Removing an id that is not registered does nothing.
- `build()` makes the shim, calls `register` for each component of the builder and then configures the shim. A later
  registration or removal calls the `EmbeddedComponentRegistry` of the shim. A Tengri object whose class path has no
  embedded shim raises a `TengriException` that names the missing class when a component is registered.
- The shim keeps a `seed` that changes with each registration or removal, so a `discover` call with the seed of an
  earlier result returns only the components added and removed since then. An unknown seed gives a full result.

## The factory and the config

`start` calls the factory with the `ComponentConfig` of the call and makes a new object each time. A host that wants one
object returns that same object from the factory. `restart` closes the old object first and then calls the factory again
with the config that the instance had; `reconfigure` calls the factory with the new config under the same instance id,
unless the object takes the config in place (see "A component that takes its config in place"). Both swap the object
behind the stable proxy, so the host keeps the same instance (see "The stable proxy"). If the factory throws in
`reconfigure`, the instance keeps its old object and config and the call fails. If it throws in `restart`, the old
object is already closed: the call fails with `ComponentFailed` and the instance is removed as `stop` removes it (JH-D69): it leaves `running()`,
a call on its object raises `IllegalStateException` at once, its handle and children are closed, `restart` and
`reconfigure` of its `InstanceRef` raise `InstanceNotFound`, and `stop` of it raises no error. Acquire a new instance
after you fix the cause. A `restart` that fails before the old object is closed (the running calls do not finish in
time) keeps the old object and the instance. A factory that returns one object
gives that object again after a `reconfigure` and it is not closed; a `restart` has closed it before it asked the
factory. One object is behind one instance at a time (see "Exporting an object"): a factory that returns an object that
another running instance holds fails the call. `describe` returns the entries and the capability values of the
registration; the shim itself has no entries, so `configShim` of an empty config succeeds.

## Capabilities of an instance

An instance starts with the capability values of its registration. An instance that reports its own values implements
the interface `TengriCapabilityReporter<C>` next to its contract, where `C` is the typed record of the capabilities of
the contract (the class `<Contract>Capabilities`). Its method `reported(described)` gets `described`, the typed record
filled with the values of the registration. The shim calls it on the new object after `start` (before `start`
returns), `restart` and `reconfigure`. An instance that another component made through the finder is asked like any other,
with its own registered values as `described`.
The contract of the component has no method for it, and a method named `capabilities` is never called. The answer
replaces the whole set of the values of the instance, with no merge; `running()`, `find` and the capability filter then
see the answer. When the method returns `null`, or the object does not implement the interface, the values of the
registration stand, also after an earlier answer. The host adds `componentId` itself, so an answer never holds it. If the call throws,
`start` fails with `ComponentFailedException` and no instance is made, and a failed `reconfigure` keeps the old object,
config and values (a failed `restart` removes the instance, see "The factory and the config").

## Listing the components

`finder(Contract.class).components(filter)` lists the components of the contract that the shims could start, running or
not, as `ComponentEntry` values (the `ComponentRef` and the `ComponentDescription` of each). It starts nothing and does not
say whether an instance runs: use `find` for that. A null or blank filter lists every component; any other filter is the
capability filter applied to the described values of each component, as `acquire` applies it. The order is the shims in
order, then the components of a shim by their ids.

`describe` runs for each component at each call, with no cache, so a component whose description changes is listed with
its new description at the next call. A component that cannot be described (its `describe` raises `ComponentFailed`, as a
failing candidate does) is left out of the list and reported to the listener of the host. A shim whose `discover` fails
fails the call.

## Auto start

A component with `autoStart` is started once with an empty `ComponentConfig`, so the defaults of its entries must be enough:
when the shim is configured at `build()`, or, for a component registered later, when it is registered. The instance is in
`running()`.

A failed auto start does not stop `build()`, and the component stays registered and listed. What happens next depends
on the failure:

- A fault, such as a factory that throws or a config that is not valid with the empty config, makes the component a failing
  candidate. It is logged as a warning, and `describe` and `start` of it raise `ComponentFailed` with the cause. Remove
  the component and register a fixed one to replace it.
- An I/O failure (an `IOException` or an `UncheckedIOException` in the cause) is transient. It is logged as a warning,
  the component stays as it is, and the next `start` tries again.

`register` of a component whose capabilities break the rules of its contract raises `TengriInvalidCallException` at the
registration, and the component is not registered.

## Closing the object

`stop` closes the instance only when it implements `AutoCloseable` and the registration has `ownsObject`. A host
that hands out an object that it owns itself leaves `ownsObject` `false`. Removing a component stops its instances, so it
closes the objects in the same way.

## Exporting an object

A host that already has an object registers it in one call, with no wrapper. The contract is a generated one with
`@Contract`; a plain interface is not exported (`TengriInvalidCallException`):

```java
Tengri.Builder builder = Tengri.builder();
TengriExport export = builder.export(Greeter.class, greeter);
Tengri tengri = builder.build();

tengri.export(Greeter.class, otherGreeter, "other", Map.of("origin", new CapabilityValue(null, null, "other", null)));
tengri.export(Greeter.class, config -> new PerUserGreeter(config), List.of(entry));
```

- The first two forms are `autoStart` (so that `find` sees the export), with `ownsObject` false (the host owns the object
  and a stop never closes it) and no config entries. The factory returns the object.
- An object has one instance (`JE-D9`). The export is started by itself, so a second `start` of it, such as an `acquire`
  with `StartPolicy.ALWAYS`, raises `ComponentFailed` that names the component, the object and the running instance, and
  no instance is made. The end of the instance of an exported object ends the export (`JE-D10`): the component is
  removed as `removeEmbeddedComponent` removes it, so a later `start` of it raises `ComponentNotFound`, and the same
  object can be exported afresh under its id, which is free again. The stop of an instance of a factory component keeps
  the component. Exporting an object that another export already holds raises
  `TengriInvalidCallException` at the call, on the builder and on the Tengri object. The same rule holds for a factory of
  any component: a `start`, a `restart` or a `reconfigure` whose factory returns an object that is behind another running
  instance raises `ComponentFailed` that names that instance (a failed `restart` removes the instance as any failed
  `restart` does, and a failed `reconfigure` keeps the old object).
- The optional name is the component id, otherwise the contract id. The optional map gives capability values, which tell
  apart two exports of one contract. A taken id raises a `TengriException`.
- The factory form is for an object made per user: each `start` calls the factory, `autoStart` is false and `ownsObject`
  true, and the component id is the contract id. A factory that returns an object that others hold uses
  `embeddedComponent` directly.
- The result is an ordinary embedded component: `find` and `acquire` see it, a declared entry (`EO-D42`) can name it, and a
  consumer gets a proxy of it. Nothing is scanned.
- `export` checks at the call, as a fault of the host's code: a contract without `@Contract`, an object that is not an
  instance of the contract, an empty name, a taken id and an object that another export holds each raise `TengriInvalidCallException`. The result of a factory
  is checked at each `start`, which raises `ComponentFailed`.
- `export` (on the builder and on the Tengri object) returns a `TengriExport` with the `componentId()` and a `close()` that raises no checked error. `close()`
  removes the component: it stops the running instances first, so a consumer that holds a proxy gets the error of an
  instance that is gone. It does not close the object of the first form, which the host owns. A second call does nothing.
  On the builder, `close()` takes the component out of the list before `build()`, and after it withdraws the component from
  each Tengri object that the builder made.
- A consumer cannot stop an export: only the host, which holds the `TengriExport`, stops what it started.
- Close the Tengri object before the resources that were exported. A consumer's `close()` may still call an export, and
  the host registers no order, so closing an exported object first would leave that call with a closed object.

## The order of the shims

The Tengri object has two shims, and the embedded shim comes first, so `find` lists the embedded instances before those
of the JAR shim. A component id that is in both shims is no clash, because the instance id carries the name of the shim.

## Worked example

The contract and the component class of the author, which has one config entry and is closed when its instance stops:

```java
@Contract("com.diamondq.tengri.test.Greeter")
public interface Greeter {
  String greet();
}

final class FriendlyGreeter implements Greeter, AutoCloseable {
  private final String name;

  FriendlyGreeter(ComponentConfig config) {
    this.name = config.settings().getOrDefault("name", "world");
  }

  public String greet() { return "Hello, " + name; }

  public void close() { /* release what the object holds */ }
}
```

The host registers it, starts it and asks for it by capability:

```java
EmbeddedComponent friendly = EmbeddedComponent.of("friendly", Greeter.class,
  Map.of("language", new CapabilityValue(null, null, "en", null)),
  List.of(new ConfigEntryDescription("name", "Who to greet", ConfigEntryKind.text, false, false, "world")),
  false, true, FriendlyGreeter::new);

Tengri tengri = Tengri.builder()
  .jarShimConfig(new ShimConfig(Map.of("folder", componentsFolder.toString())))
  .embeddedComponent(friendly)
  .build();

ComponentFinder<Greeter> finder = tengri.finder(Greeter.class);
Optional<InstanceEntry<Greeter>> got = finder.get("(language=en)", StartPolicy.IF_NONE,
  new ComponentConfig(Map.of("name", "Tengri")));
got.orElseThrow().component().greet();     // "Hello, Tengri"

tengri.embeddedComponent(friendly);        // TengriException: the id is already registered

tengri.embeddedComponent(EmbeddedComponent.of("german", Greeter.class,
  Map.of("language", new CapabilityValue(null, null, "de", null)), null, true, false,
  config -> (Greeter) () -> "Hallo"));
finder.find("(language=de)").size();  // 1: the component started by itself

finder.stop(got.get());      // closes the FriendlyGreeter, which the registration owns
tengri.removeEmbeddedComponent("german");  // stops its instance, then removes the component
```

The test `EmbeddedComponentManualExampleTest` in `tengri-java-shim-embedded` runs this example.

## A component that returns a component

A method of a contract may return a value of the types of its schema, or a component (`ES-D20`). A contract whose
schema has a method that returns an instance of the contract itself, `instance(Name)`, is generated with the annotation
`@ReturnsInstance`, and the factory of an embedded component for it returns an object whose method returns a component
(`contract-schema-mappings.md` has the schema form). The embedded shim finds the contract from the contract id of the
component and the contracts of the object that the factory made, and gives the host the proxy of the core API around
that object. Every contract gets this proxy, marked or not (JH-D41): it is the one object of the instance for its whole
life, and the core API gives the shim the handle that swaps the real object behind it (`TengriProxy.handle`; see "The
stable proxy" below). Then:

- A result is data or a component. A component result is the proxy of an instance that the host knows (EO-D36 point 1):
  the instance itself (`this` is turned into its proxy), or an instance that the component got from the finder. The
  caller gets that proxy, and `Tengri.instanceOf` gives its instance.
- Any other object is not a component. The call raises `ComponentFailed` (seen through the generated interface as an
  `UndeclaredThrowableException` whose cause is `ComponentFailedException`, unless the method declares it), and the shim
  makes no instance of the object (EO-D36 point 2, JH-D49 point 1).
- A creator owns what it made. A component that asks the finder for another component (`acquire` with
  `StartPolicy.ALWAYS`) gets an ordinary instance, with its own instance id: `running()` lists it, and `find` and
  `acquire` find it. The creator stops it with `finder.stop` (EO-D35 points 2 and 3).
- No instance stops because another one stops, restarts or reconfigures. The stop, `restart` and `reconfigure` of the
  creator leave the instance that it made running. Only its own `stop`, or the close of the host, which stops every
  instance, ends it. A call on a stopped instance raises `IllegalStateException`.

```java
HandleApi translator = finder.get("(componentId=translator)", StartPolicy.IF_NONE).orElseThrow().component();
HandleApi same = translator.withModel("self");     // the object returns itself: the result is the proxy of translator
translator.withModel("fr");                         // a new plain object: ComponentFailed, and no instance is made
```

The test `EmbeddedShimResultTest` in `tengri-java-shim-embedded` runs these cases.

## A component gets the proxy of a declared dependency

An embedded component may declare an `instance` entry (with a `contractId` and a `filter`) in its `entries`. The value in
the `ComponentConfig` that the factory gets is the instance id, as text (JH-D68). To use the provider, the object that the
factory makes implements `TengriHandleAware` and asks its handle for the proxy:

```java
EmbeddedComponent.of("consumer", Api.class, null, List.of(dependencyEntry), false, true, config -> new Consumer(config));
// in Consumer, which implements TengriHandleAware:
public void attach(TengriHandle handle) {
  greeter = handle.dependency("dep", Greeter.class);   // the entry name and the contract of the entry
}
```

- `dependency(entry, contract)` gives the proxy of the instance that the entry names in the current config, whether the
  caller gave the value or the host filled it. Read it in `attach` or later, never in the factory.
- It raises `TengriInvalidCallException` for a name that is not an `instance` entry of the component, and for a class that
  is not the contract of the entry. It gives null for an entry that has no value in the config.
- After a `reconfigure` it gives the proxy of the new value. An object that takes its config in place
  (`TengriReconfigurable`) asks again; one that the factory makes again gets `attach` with the new config.
- The handle takes the proxy of each `instance` entry that has a value when the host binds the config to it, before
  `attach` and before a `reconfigure`, and `dependency` gives that proxy until the next bind. A provider that stops later
  still gives its proxy, and the next call through it raises `IllegalStateException`, the error of an instance that is gone.

The test `DependencyHandleTest` in `tengri-java-integration-test` runs these cases with a consumer of this shim.

## A component with an any

An `any` of the schema is an `Object` in Java (JH-D32). The embedded shim checks its tag on each call, so that an
embedded component refuses what a remote one refuses (JH-D35 point 2). When a method of the contract has an `any` in
a parameter or in the result (also inside a list, a map, an optional or a record), the host gets the proxy of the core
API around the object, also when the contract is not marked `@ReturnsInstance`. The proxy checks the arguments before
the call and the result after it with the tag check of the core API (`AnyCallCheck`): an `Object` that is not a `Long`, a
`Double`, a `Boolean`, a `String`, a `byte[]`, a `Path`, a `List`, a `Map` or a generated record or enum (and a null where
the type is not `@Nullable`) raises a `TengriInvalidCallException` that names the argument or the result. A contract
with no `any` and no mark gets the same proxy, which checks nothing and only holds the swappable object.

The test `EmbeddedShimAnyTest` in `tengri-java-shim-embedded` runs these cases.

## The stable proxy

The instance that a host gets for an instance is one proxy of the core API, `TengriProxy`, for the whole life of the
instance (JH-D41). It implements the contract only. `restart` and `reconfigure` of the shim swap the real object
behind it, so the object that the host holds, its `InstanceEntry` and the instance id stay the same, and
`Tengri.instanceOf` and `Tengri.knownInstance` find the instance through it. `TengriProxy.unwrap` gives the real object
that is behind a proxy now.

The proxy is running, swapping or stopped (`TengriProxy.State`), and the shim sets it through the `TengriProxy.Handle`
that `TengriProxy.handle(object)` gives:

- A call that has begun when a swap starts finishes on the object it began on. In a `reconfigure` the shim closes that
  object after its running calls (`beginSwap`, `awaitDrained`, then `install`; `swap` does the three). A `restart` does
  not wait: the shim calls `beginSwap` and closes the old object at once, with the running calls still on it.
- A call on a swapping proxy waits until the new object is in place, and raises `IllegalStateException` when the wait
  passes the limit, 5 seconds unless the host sets another (`Handle.waitLimit`).
- A call on a stopped proxy, or on an instance that has no object, raises `IllegalStateException` at once.

The tests `TengriProxyTest` (`jh_d41_*`) in `tengri-java-api` run these cases.

### Restarting an instance

`ComponentFinder<T>.restart(InstanceEntry<T>)` restarts an instance (EO-D44, JH-D66). It does not wait for the running
calls: the old object is closed at once, so **`close()` may run while a call is still running** on that object, and the
component has to allow it (a call that had begun stays on the old object and is not interrupted). The host passes no
config, fills no entry and acquires or starts no provider at a restart (JH-D71): the shim keeps the config of the
instance, and the values of the instance keep naming the same providers. The proxy that the caller holds stays the same.
A null entry or an entry of another contract raises `TengriInvalidCallException`; through the finder of a handle only
an instance that the handle started, or was handed over, can be restarted. When the restart fails after the old
object closed, the instance is removed (JH-D69) and the call raises a `TengriException` with the error of the shim as
its cause.

## A component that takes its config in place

An instance may implement `TengriReconfigurable` of the core API next to its contract (JH-D42):

```java
public final class Translator implements TranslatorApi, TengriReconfigurable {
  @Override
  public void reconfigure(ComponentConfig config) throws Exception {
    // take the new values; the config is checked and filled by the host
  }
}
```

`reconfigure` of the instance then checks and fills the config (JH-D18, EO-D19) and calls this method on the object, with
no swap and no wait, so the object handles its own concurrent calls. The shim then asks `reported`. When the method throws, or `reported` fails, `reconfigure` raises `ComponentFailed` and the instance
keeps its old config and values, so the object must stay consistent when its method throws. An object that does not
implement the contract is replaced: the factory makes a new object with the new config, the shim swaps it in behind the
stable proxy and closes the old one. The proxy does not implement `TengriReconfigurable`; the shim asks the real object
(`TengriProxy.unwrap`). `restart` always makes a new object.

The tests `TengriProxyTest` (`jh_d42_*`) in `tengri-java-api` run the core API side, and `EmbeddedShimSwapTest`
(`jh_d41_*`, `jh_d42_*`) in `tengri-java-shim-embedded` runs the embedded shim: the same object after `restart` and
`reconfigure`, a running call that finishes on the old object before it closes, `restart` that closes first and removes the
instance when it fails (`jh_d69_*`), and `reconfigure` in place.

## Notes for a host and its tests

- `finder.find` and `finder.get` take a null or blank filter to mean every instance (`EO-D21`); the rule is in
  `capability-filter.md`, section "A null or blank filter".
- `Tengri.builder()` always makes the Tengri JAR shim too (`jar-components.md`), so `tengri-java-shim-jar` must be on the
  class path, and `jarShimConfig` needs a `folder` that exists, even when the host has no JAR component; the JAR shim's
  configuration fails otherwise. In a test, use a temporary folder.
