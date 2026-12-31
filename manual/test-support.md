<!-- covers: JH-I87, JH-I88, JH-D67 -->
# Test support

The module `tengri-java-test-support` (`com.diamondq.tengri.java:tengri-java-test-support`) holds helpers for the authors of
components and hosts. Put it in the test scope of your build.

## Which implementation runs

The test support depends on the API (`tengri-java-api`) and not on the implementation. A test that needs a real Tengri object
puts `tengri-java-impl` in the test scope as well, and `Tengri.builder()` finds it, as in production (`JH-D37`). The host
chooses the implementation by what is on its class path, not by the test support.

## FakeComponent

`FakeComponent.of(Greeter.class)` makes a proxy over the generated interface of any contract. Give the proxy to the code
under test with `proxy()`.

| Call | Effect |
|---|---|
| `returns("greet", "hi")` | the method returns the value (`null` for a `void` method) |
| `throwing("greet", error)` | the method throws the error |
| `blocking("greet", "hi")` | the method waits until `release()` of the returned block, then returns the value; `awaitEntered(millis)` waits until a call is blocked |
| `calls()` / `calls("greet")` | the recorded calls, each a `Call` of the method name and its arguments |

- A script applies to every overload of a method name. Scripting a name that the contract does not have is an
  `IllegalArgumentException`.
- A method with no script fails the test with an `AssertionError` that names the method. The call is still recorded.
- A method that returns a component or an `Any` returns the value that the script gives. The fake makes no nested fake: script
  the value with another `FakeComponent`'s `proxy()` when you need one.
- A value that does not fit the return type of the method fails with an `AssertionError`.

## ComponentConformanceTest

`ComponentConformanceTest<T>` is a JUnit 5 base class (the module has a compile dependency on `junit-jupiter-api`). Subclass
it for your component, and add the tests of your own contract beside the inherited ones. Each check makes its own host with
`Tengri.builder()`, so `tengri-java-impl` must be in the test scope.

Give it:

| Method | Meaning |
|---|---|
| `contract()` | the generated interface of the contract |
| `create(config)` | makes the object of an instance, as the factory of an embedded component does (required) |
| `validConfig()` | a config that the component accepts (required) |
| `call(instance)` | one call of any method that works on a running instance (required) |
| `entries()` | the config entries that the component declares; the host checks a config against them (none by default) |
| `invalidConfig()` | a config that the host must refuse, such as one that lacks a required entry (an empty config by default) |
| `runningCall()` | a call that stays inside the component until released (`call`, `awaitStarted`, `release`); none by default |
| `dependency()` | an `instance` entry that `entries()` declares and a provider component for it; none by default |
| `componentId()` | the id of the component in the host (`component-under-test` by default) |
| `open(factory, extra)` and `usesFactory()` | how the host is made; a subclass that registers the component another way (a component JAR) overrides `open` and returns false from `usesFactory()` |

The checks, which are the public test methods:

| Check | Rule |
|---|---|
| `badConfigIsConfigInvalid` | `invalidConfig()` is refused as `ConfigInvalid` and starts no instance |
| `proxyAndInstanceIdStayAcrossRestart`, `proxyAndInstanceIdStayAcrossReconfigure` | the proxy and the instance id stay (`JH-D41`) |
| `restartWorksWithARunningCall` | `restart` returns while `runningCall()` is inside the component, so `close()` must work while a call runs (`EO-D44`) |
| `failedRestartRemovesTheInstance` | a `restart` that fails after the old object is closed removes the instance (`JH-D69`) |
| `callAfterStopFails` | a call on the proxy after `stop` raises `IllegalStateException` (`EO-D34`) |
| `handleStopsOnlyWhatItStarted` | for a component that implements `TengriHandleAware`: the handle cannot stop an instance of the host, and stopping the component leaves the instances that it did not start running (`EO-D41`) |
| `dependencyGivesTheProxyOfADeclaredEntry` | `dependency` of the handle gives the proxy of the provider that the config names, and of the new value after a `reconfigure` (`JH-D68`, `JH-D70`) |

A check that needs what the subclass does not give (a running call, a dependency, a component that takes a handle, the
factory) is skipped, not passed.

## ComponentJars

`ComponentJars.build(jarFile, sources, headers, classpathOf...)` compiles sources and writes a component JAR for the Tengri
JAR shim at test time.
