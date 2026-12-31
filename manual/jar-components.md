<!-- covers: JT-I12, JT-D9, JT-I11, JT-I17, JT-D13, EO-D36, JH-D49, JT-I1, JT-I2, JT-I3, JT-I4, JT-I5, JT-D1, JT-D3, JT-D4, JT-D5, JT-D6, JT-D7, JT-D8, EO-D23, EO-D35, EO-D26, JH-I44, JT-I6, JH-D35, JH-I56, JT-I8, JH-D41, JH-D42, JH-I55, JH-D40, JT-I9, EO-D33, JH-D43, JH-I68, JH-D46, ES-D30, JT-I18, ES-D39, JH-I91, JH-D68, JH-I93, JH-D70, JT-I19, EO-D52, JT-D14, JT-I20, JH-D69, JH-I86, JT-I15, EO-D44, JH-D66, JT-I16, JT-D12 -->
# Writing a component as a JAR

The Tengri JAR shim (`tengri-java-shim-jar`) loads the component JARs of a folder and gives their components to a host. A JAR
says what it holds in the main section of its `MANIFEST.MF`, and needs no other resource. The shim is a shim
(`JarShim`): the Tengri object makes it itself, so a host only names the folder and puts the shim JAR on its class
path.

## The headers

| Header | Meaning |
|---|---|
| `Tengri-Components` | a comma-separated list of component ids (letters, digits, `.`, `_` and `-`) |
| `Tengri-Component-<id>-Interface` | the fully qualified name of the Java contract |
| `Tengri-Component-<id>-ContractId` | required: the full id of the YAML contract that the component implements, the namespace and the name (`com.diamondq.tengri.shim.Shim`, `ES-D30`); a component with another form, such as a short name, makes `discover` raise `DiscoverFailed` |
| `Tengri-Component-<id>-Class` | the entry class: it implements the contract and has a public constructor with one `ComponentConfig` parameter |
| `Tengri-Component-<id>-Capabilities` | optional: a comma-separated list of `name=value` |
| `Tengri-Component-<id>-Config` | optional: a comma-separated list of the names of the config entries of the component |
| `Tengri-Component-<id>-AutoStart` | optional: `true` starts one instance when the shim is configured |

The component id of the component is the `<id>`. When two or more JARs give the same `<id>` and the same contract id (the
same ref), the ref is listed once and fails: its `describe` and `start` raise `ComponentFailed`, whose reason names every
JAR that defines it, a broken one too. No JAR wins (EO-D52). The same `<id>` with another contract id is another ref.

A capability value is `true` or `false` (a boolean), an integer, or else text; with no header the component has no
capabilities. A long line is wrapped at 72 bytes with the standard manifest continuation (a new line that starts with one
space), which the `jar` tool and the Maven JAR component do for you.

A JAR can hold several components: list several ids, each with its own headers, whether they implement the same contract
or different ones.

```
Tengri-Components: fast,small
Tengri-Component-fast-Interface: com.example.Greeter
Tengri-Component-fast-ContractId: com.diamondq.tengri.test.Greeter
Tengri-Component-fast-Class: com.example.FastGreeter
Tengri-Component-fast-Capabilities: gpu=true,version=2
Tengri-Component-small-Interface: com.example.Greeter
Tengri-Component-small-ContractId: com.diamondq.tengri.test.Greeter
Tengri-Component-small-Class: com.example.SmallGreeter
Tengri-Component-small-AutoStart: true
```

## Config entries

`Tengri-Component-<id>-Config` names the entries. For each name `<n>`, these headers describe the entry:

| Header | Meaning |
|---|---|
| `Tengri-Component-<id>-Config-<n>-Kind` | required: `flag`, `number`, `decimal`, `text`, `texts` or `instance` (JT-D12); any other name makes the component a failing candidate |
| `Tengri-Component-<id>-Config-<n>-ContractId` | the id of the contract of the instance that the entry takes; required for the kind `instance` (a component without it is a failing candidate), ignored for any other kind |
| `Tengri-Component-<id>-Config-<n>-Interface` | required for the kind `instance` (a missing one makes the component a failing candidate, JT-D14): the fully qualified name of the Java contract class of the instance; a class that is not found, is not an interface with `@Contract`, or has another contract id than the `-ContractId` makes the component a failing candidate (JT-D11) |
| `Tengri-Component-<id>-Config-<n>-Filter` | for the kind `instance`: the capability filter of the dependency; with no value of the caller, the host starts or finds a matching instance first (EO-D42) |
| `Tengri-Component-<id>-Config-<n>-Shared` | for the kind `instance`: `true` (when absent) takes a running instance, `false` always starts a new one |
| `Tengri-Component-<id>-Config-<n>-Description` | required: what the entry is |
| `Tengri-Component-<id>-Config-<n>-Required` | `true` or `false` (`false` when absent) |
| `Tengri-Component-<id>-Config-<n>-Secret` | `true` or `false` (`false` when absent) |
| `Tengri-Component-<id>-Config-<n>-Default` | the default, as text (none when absent); it is handed over as written and the host reads it as the kind says: for `decimal` the decimal text, for `texts` the list encoding of EO-D43 (one item on each line, `\n`, `\r` and `\\` as escapes), so one item is written as that item alone and a backslash in it is doubled (JT-D12) |

With no `Config` header the component has no entries. The host checks the value of an entry that is given against its kind (EO-D43; see
`contract-schema-mappings.md`), and the shim checks that a required entry with no default has a value; a failure is a
`ConfigInvalid` that names the entry.

## The entry class

The entry class has a public constructor with one parameter, a `ComponentConfig`. A constructor without parameters is not
used, and a class that has only that is a failing candidate. `start` makes a new object with the config of the
call; `restart` closes the old object first and then makes a new one with the config that the instance had; `reconfigure`
makes a new object with the new config under the same instance id, unless the object takes the config in place (see "A
component that takes its config in place"). Both swap the object behind the stable proxy, so the host keeps the same instance (see "The stable proxy"). If the constructor fails in `reconfigure`, the instance keeps its old object and config
and the call fails. If it fails in `restart`, the old object is already closed: the call fails with `ComponentFailed` and the
instance is removed as `stop` does (JH-D69): it leaves `running()`, a call on its proxy raises `IllegalStateException`
at once, its handle and children are closed, `restart` and `reconfigure` of its `InstanceRef` raise
`InstanceNotFoundException`, and `stop` of it raises nothing. The way back is to fix the cause and start a new instance.
A `restart` does not wait for the running calls (EO-D44, JH-D66): the old object is closed at once, so **`close()` may run
while a call is still running** on that object, and the component has to allow it. A call that had begun stays on the old
object and is not interrupted (`eo_d44_*`). A component that starts automatically gets an empty `ComponentConfig`, so the defaults of its entries must
be enough. An object that implements `AutoCloseable` is closed when it is replaced or stopped.

## Capabilities of an instance

An instance starts with the capability values of the `Capabilities` header. An instance that reports its own values
implements the interface `TengriCapabilityReporter<C>` next to its contract, where `C` is the typed record of the
capabilities of the contract (the class `<Contract>Capabilities`). Its method `reported(described)` gets `described`, the
typed record filled with the values of the header. The shim calls it on the new object after `start` (before `start`
returns), `restart` and `reconfigure`, each time with the described values of its own component.
The contract of the component has no method for it, and a method named `capabilities` is never called. The answer
replaces the whole set of the values of the instance, with no merge; `running()`, `find` and the capability filter then
see the answer. When the method returns `null`, or the object does not implement the interface, the values of the
header stand, also after an earlier answer. The host adds `componentId` itself, so an answer
never holds it. If the call throws, `start` fails with `ComponentFailedException` and no instance is made, and a failed
`reconfigure` keeps the old object, config and values (a failed `restart` removes the instance, see "The
entry class").

## Auto start

A component whose `AutoStart` is `true` is started once, when the shim is configured for the first time, with an empty
config. Its instance is in `running()`. If it does not start because of a fault of the component (its constructor throws, or an empty config is not valid), the
component stays listed and `configShim` still succeeds, but `describe` and `start` of it raise `ComponentFailedException`
with the cause, as for any broken component. If it does not start because the JAR cannot be opened (an I/O failure), a
warning is logged, the component stays as it is and the next `start` tries again. Any
other value, or no header, means no auto start, and so does a JAR that a later `discover` finds.

## What the shim skips or reports

- A JAR with no `Tengri-Components` header holds no component and is skipped without a message.
- A JAR that cannot be read now (it may be being copied) is reported to the listener of the host (`unreadable`), is not
  listed, and is read again at the next scan. Nothing raises.

## What a broken component does

- A component whose `ContractId` is given but that is broken (no `Interface` or `Class`, an unknown class, a class that
  does not implement the contract or has no `ComponentConfig` constructor, a malformed capability or config entry,
  `Capabilities` values that break a rule of the contract (`capabilityRules`, ES-D25, ES-D39; the reason names the rule), a
  contract class that the JAR defines in its own loader, or an `instance` config entry with no `-Interface`, JT-D14) is
  still listed by `discover`. A ref that two JARs define is listed once and fails the same way. Its `describe` and `start` raise `ComponentFailed`, whose reason names the JAR, the component and the
  fault, so `acquire` goes on to the next candidate.
- A malformed list of ids in `Tengri-Components` (a malformed or repeated id), or a component with no `ContractId` or one
  that is not a full id, makes `discover` raise `DiscoverFailed`, whose reason names the JAR. The other components of the
  JAR can still be described and started.
- `discover` lists the components by JAR file name, then by component id.

## Class loading

Each JAR gets its own class loader whose parent is the class loader of the shim, so the contract classes are
shared with the host. Put the contract on the host class path, not in the component JAR. The class loader of a JAR is opened
with the first instance of one of its components and closed with the last.

## Using it

The shim has one config entry, `folder` (text, required): the folder whose `*.jar` files, and not those of its
sub-folders, are scanned. `discover` rescans the folder and, given the seed of an earlier result, returns only the new or
changed components and the removed ones. A later `configShim` replaces the folder, starts no auto-start instance again and
leaves the running instances as they are.

```java
Tengri tengri = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", "components"))).build();
Optional<InstanceEntry<Greeter>> greeter = tengri.finder(Greeter.class).get("(gpu=true)", StartPolicy.IF_NONE);
```

The capabilities are matched with the capability filter (`capability-filter.md`).

## A component that returns a component

The result of a method is data (a value of the types of the schema) or a component (ES-D20, EO-D36). A component result
is the proxy of an instance that the host knows (EO-D34): the instance itself, or one that the component made through the
finder. Any other object is not a component. A contract whose schema has a method that returns an instance of the
contract itself, `instance(Name)`, is generated with the annotation `@ReturnsInstance` (`contract-schema-mappings.md`
has the schema form).

The Tengri JAR shim gives the host the proxy of the core API around the object of every instance, marked or not (JT-D8,
JH-D41, JH-D49). It is the one object of the instance for its whole life, and the core API gives the shim the handle that
swaps the real object behind it (`TengriProxy.handle`; see "The stable proxy" below). At each call the proxy turns an
argument or a result that the host knows (`Tengri.knownInstance`) into its proxy. Then:

- A method that returns a new object that the host does not know raises `ComponentFailed`, and the shim makes no
  instance of it. A component that needs another component asks the finder for it (`acquire` with
  `StartPolicy.ALWAYS`).
- A method that returns the instance itself, or an instance that the host already knows (one from the finder), returns
  the proxy of that instance, and the stop of the producer does not stop it.
- A component that another component made through the finder is an ordinary instance: its own `instanceId`, listed by
  `running()` and found by `find` and `acquire`. Its creator owns it and stops it with `finder.stop`. Only that stop, or
  the close of the host, ends it.
- No instance stops because another one stops, restarts or is reconfigured. A `restart` or `reconfigure` of an instance
  touches only that instance (JH-D42), and the close of the host stops every instance. A call on a stopped instance
  raises `IllegalStateException`.
- An instance is asked for its capabilities with the described values of its own component.

```java
HandleApi translator = finder.get("(componentId=translator)", StartPolicy.IF_NONE).orElseThrow().component();
HandleApi french = finder.acquire("(componentId=french)", StartPolicy.ALWAYS).orElseThrow().instance();   // an ordinary instance
translator.withModel("fr");                                // returns data or a known instance, never a new object
finder.stop(finder.instanceOf(french).orElseThrow());      // the creator stops what it made
```

The test `JarShimResultTest` in `tengri-java-shim-jar` runs these cases.

## A component gets the proxy of a declared dependency

The value of an `instance` entry in the `ComponentConfig` that the constructor reads is the instance id, as text (JH-D68).
To use the provider, the component implements `TengriHandleAware` and asks its handle for the proxy:

```java
public class Consumer implements Api, TengriHandleAware {
  private Greeter greeter;
  public Consumer(ComponentConfig config) { }
  @Override
  public void attach(TengriHandle handle) {
    greeter = handle.dependency("dep", Greeter.class);   // the entry name and the contract of the entry
  }
}
```

- `dependency(entry, contract)` gives the proxy of the instance that the entry names in the current config, whether the
  caller gave the value or the host filled it from the `filter` of the entry. Read it in `attach` or later, never in the
  constructor, because the handle arrives after it.
- It raises `TengriInvalidCallException` for a name that is not an `instance` entry of the component, and for a class that
  is not the contract of the entry. It gives null for an entry that has no value in the config.
- After a `reconfigure` it gives the proxy of the new value. A component that takes its config in place
  (`TengriReconfigurable`) asks again; one that is made again gets `attach` with the new config.
- The handle takes the proxy of each `instance` entry that has a value when the host binds the config to it, before
  `attach` and before a `reconfigure`, and `dependency` gives that proxy until the next bind. A provider that stops later
  still gives its proxy, and the next call through it raises `IllegalStateException`, the error of an instance that is gone.

The test `DependencyHandleTest` in `tengri-java-integration-test` runs these cases with a consumer of this shim.

## A component with an any

An `any` of the schema is an `Object` in Java (JH-D32). The Tengri JAR shim checks its tag on each call, so that a JAR
component refuses what a remote one refuses (JH-D35 point 2). When a method of the contract has an `any` in a
parameter or in the result (also inside a list, a map, an optional or a record), the host gets the proxy of the core API
around the object, also when the contract is not marked `@ReturnsInstance`. The proxy checks the arguments before the
call and the result after it with the tag check of the core API (`AnyCallCheck`): an `Object` that is not a `Long`, a
`Double`, a `Boolean`, a `String`, a `byte[]`, a `Path`, a `List`, a `Map` or a generated record or enum (and a null where
the type is not `@Nullable`) raises a `TengriInvalidCallException` that names the argument or the result. A contract
with no `any` and no mark gets the same proxy, which checks nothing and only holds the swappable object.

The test `JarShimAnyTest` in `tengri-java-shim-jar` runs these cases.

## The stable proxy

The instance that a host gets for an instance is one proxy of the core API, `TengriProxy`, for the whole life of the
instance (JH-D41). It implements the contract only. `restart` and `reconfigure` of the shim swap the real object
behind it, so the object that the host holds, its `InstanceEntry` and the instance id stay the same, and
`Tengri.instanceOf` and `Tengri.knownInstance` find the instance through it. `TengriProxy.unwrap` gives the real object
that is behind a proxy now.

The proxy is running, swapping or stopped (`TengriProxy.State`), and the shim sets it through the `TengriProxy.Handle`
that `TengriProxy.handle(object)` gives:

- A call that has begun when a swap starts finishes on the object it began on. A `reconfigure` closes that object after
  its running calls (`beginSwap`, `awaitDrained`, then `install`; `swap` does the three); a `restart` closes it at once
  (EO-D44).
- A call on a swapping proxy waits until the new object is in place, and raises `IllegalStateException` when the wait
  passes the limit, 5 seconds unless the host sets another (`Handle.waitLimit`).
- A call on a stopped proxy, or on an instance that has no object, raises `IllegalStateException` at once.

The tests `TengriProxyTest` (`jh_d41_*`) in `tengri-java-api` run these cases.

## A component that takes its config in place

The entry class of a component (it has a constructor that takes the `ComponentConfig`, JT-D7) may also implement
`TengriReconfigurable` of the core API (JH-D42):

```java
public final class Translator implements TranslatorApi, TengriReconfigurable {
  public Translator(ComponentConfig config) { /* first config */ }

  @Override
  public void reconfigure(ComponentConfig config) throws Exception {
    // take the new values; the config is checked and filled by the host
  }
}
```

`reconfigure` of the instance then checks and fills the config (JH-D18, EO-D19) and calls this method on the object, with
no swap and no wait, so the object handles its own concurrent calls. The shim then asks `reported`. When the method throws, or `reported` fails, `reconfigure` raises `ComponentFailed` and the instance
keeps its old config and values, so the object must stay consistent when its method throws. A class that does not
implement the contract is replaced: the shim makes a new object with the new config, swaps it in behind the stable
proxy and closes the old one. The proxy does not implement `TengriReconfigurable`; the shim asks the real object
(`TengriProxy.unwrap`). `restart` always makes a new object.

The tests `TengriProxyTest` (`jh_d42_*`) in `tengri-java-api` run the core API side, and `JarShimTest`
(`jh_d41_*`, `jh_d42_*`) in `tengri-java-shim-jar` runs the Tengri JAR shim: the same object after `restart` and
`reconfigure`, a `restart` that closes first and removes the instance when it fails (`jh_d69_*`), a `restart` with a call stuck in the old object that succeeds (`eo_d44_*`), a stopped instance whose proxy raises,
and `reconfigure` in place.
