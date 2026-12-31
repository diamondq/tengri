<!-- covers: JH-I87, JH-D67 -->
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

## ComponentJars

`ComponentJars.build(jarFile, sources, headers, classpathOf...)` compiles sources and writes a component JAR for the Tengri
JAR shim at test time.
