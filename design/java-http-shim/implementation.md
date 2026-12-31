# HTTP Shim: implementation

*Subsystem `JP` (HTTP Shim). Design: `design.md`. Implementation item IDs are `JP-I<n>`.*

*Status:* todo

## Items

### JP-I1 The component files, the folders and discovery

Summary: JP-I1 Status: done Blocked By: Desc: The new module `tengri-java-shim-http` with `HttpShim`, configured with the list of folders, that discovers and describes the components of the `<componentId>.yaml` files.

- *Covers:* `EH-D1`, `JP-D1`
- *Deliverables:*
  - Code: the module `java/shims/tengri-java-shim-http` (added to the reactor and the bom), `HttpShim` with a public constructor without parameters, the `folders` entry of `describeShim` and `configShim`, the reading of the descriptor part of a component file (the component id, the contract id and the capabilities), `discover` with its seed over the files of all the folders, the first of two files with one id, and `describe`
  - Unit tests: the `folders` entry and `ConfigInvalid`, one file and several files in several folders, a malformed file skipped, two files with one id, a scan with a seed, a stale seed, a changed, a removed and an added file, and a folder added by a later `configShim` (`jp_d1_*`); the component file as one file (`eh_d1_*`)
- *Done when:*
  - a host given a folder of component files finds their components through `discover`, with their capability values
- *Implementation Item Dependencies:* `JH-I19`, `JH-I21`
- *Builds On:* `P-C7`, `JT-I2`
- *Evidence:* `HttpShim` (a `JavaShim`, `AutoCloseable`, public constructor without parameters) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`, with the module in the reactor and the bom; `HttpShimTest` (`jp_d1_*`, `eh_d1_*`, 21 tests) passed with `./mvnw.cmd -q install`; the `folders` text is one folder on each line, as the schema leaves the reading of `texts` to the shim; a file with no `binding` map is not a component; the instance operations are stubs until `JP-I2`
- *Manual:* none: the component file is written up by `EH-I1`

### JP-I2 The instances and the config of an instance

Summary: JP-I2 Status: done Blocked By: Desc: The instances of `HttpShim`: the config entries of a component, `start` with its health check, and `stop`, `restart`, `reconfigure` and `running`.

- *Covers:* `JP-D2`, `JP-D5`
- *Deliverables:*
  - Code: `describe` returning `baseUrl`, the entries that the binding names with `{config.name}` (secret when they hold a credential) and their defaults, `start` with the `health` request or the connect check, and the table of instances for `stop`, `restart`, `reconfigure` and `running`, with the capability values of an instance (`EO-D17`)
  - Unit tests: the entries and their secrets and defaults, `start` that succeeds and fails with a health endpoint, `start` with no health endpoint that only connects, two instances of one component, and `restart` and a failed `reconfigure` (`jp_d2_*`)
- *Done when:*
  - a host starts an instance of a component with a `baseUrl`, and a wrong `baseUrl` fails the start
- *Implementation Item Dependencies:* `JP-I1`
- *Builds On:* `EH-D4`
- *Evidence:* `HttpShim` (`describe`, the entries and the instance table) and `HttpTransport` (the `HttpClient` with the trust store and the timeout, and the health or connect check) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; `HttpShimInstanceTest` (`jp_d2_*`, `jp_d5_*`, 26 tests, against a mock `HttpServer`) passed with `./mvnw.cmd -q install`; `resolve` of a live instance throws `UnsupportedOperationException` until `JP-I3`; a config name that is no entry is ignored with a logged warning, `reconfigure` makes the health check with the new config before it keeps it, and a trust store that cannot be read fails `start` with `ComponentFailed`
- *Manual:* none: the config entries are written up by `EH-I1`

### JP-I3 The calls: the binding, the proxy, the errors and the adapter

Summary: JP-I3 Status: done Blocked By: Desc: The calls of an instance: the binding turned into requests and responses, the proxy that `resolve` returns, the errors of the shim, the transport settings and the adapter class.

- *Covers:* `EH-D2`, `EH-D3`, `EH-D4`, `EH-D6`, `JP-D3`, `JP-D4`, `JP-D7`, `JP-D8`, `JP-D9`, `JP-D10`
- *Deliverables:*
  - Code: the reading of the `binding` part of a component file, the placeholders, the request and the response of `EH-D3`, the proxy of `resolve`, `HttpShimUnavailable`, `AuthenticationFailed` and `HttpFailure`, the file reference read and sent as `bytes`, the trust store and timeout, and the `adapter` class
  - Unit tests against a mock HTTP server started in the test (`com.sun.net.httpserver.HttpServer`): the path, query, headers and body of each encoding, each result encoding, a mapped error, a 401, an unmapped status, a refused connection, a timeout and a file reference (`eh_d3_*`, `jp_d3_*`), the adapter and the proxy (`jp_d4_*`), and the example binding of `EH-D3` end to end (`eh_d2_*`)
- *Done when:*
  - a host calls a method of a test contract through the shim, and the mock server receives the request that the binding describes and the host gets the result or the error
- *Evidence:* `HttpProxy`, `BindingRequest`, `Values`, `Json`, `HttpTransport`, `HttpShimUnavailableException`, `HttpFailureException` and the `resolve` and adapter code of `HttpShim` in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; `HttpShimCallTest` (`eh_d2_*` to `eh_d6_*`, `jp_d3_*` to `jp_d10_*`, 46 tests, against a mock `HttpServer` and an `HttpsServer`) passed with `./mvnw.cmd -q install`; the example binding of `EH-D3` is `src/test/resources/kokoro-tts.yaml`
- *Implementation Item Dependencies:* `JP-I2`
- *Builds On:* `EO-D12`
- *Manual:* none: the component file and the binding are written up by `EH-I1`

### JP-I4 The tests of the folders text and of a file with no binding map

Summary: JP-I4 Status: done Blocked By: Desc: The tests that name the proposed rules that `HttpShim` already follows: the folders text is one folder on each line, and a file with no binding map is not a component.

- *Covers:* `EH-D5`, `JP-D6`
- *Deliverables:*
  - Unit tests: a folders text of several lines, with blank and padded lines and a folder name that holds a path separator character (`jp_d6_*`), and a file with no `binding` key and a file whose `binding` is not a map, each skipped with a warning (`eh_d5_*`)
- *Done when:*
  - the tests pass and `JP-D6` and `EH-D5` are approved
- *Evidence:* `HttpShimRulesTest` (`jp_d6_*`, `eh_d5_*`, 6 tests) in `java/shims/tengri-java-shim-http/src/test/java/com/diamondq/tengri/shim/http/` passed with `./mvnw.cmd -q install`
- *Implementation Item Dependencies:* `JP-I1`
- *Manual:* none: the component file is written up by `EH-I1`

### JP-I5 The trust store password and the authentication failure of the health request

Summary: JP-I5 Status: done Blocked By: Desc: The `trustStorePassword` entry and the `AuthenticationFailed` of a 401 or 403 on the health request.

- *Covers:* `JP-D11`, `JP-D12`
- *Deliverables:*
  - The `trustStorePassword` config entry and the `ConfigInvalid` for a store that does not open or holds no certificate, with tests (`jp_d11_*`)
  - `AuthenticationFailed` for a 401 or 403 on the health request, with tests (`jp_d12_*`)
- *Done when:*
  - the tests pass and `JP-D11` and `JP-D12` are approved
- *Implementation Item Dependencies:* `JP-I2`
- *Evidence:* `HttpShim` (`trustStorePassword`, secret text, after `trustStore`; `open` maps the errors), `HttpTransport` (the trust store opened with the password, `ConfigInvalid` for an unopenable store or one with no certificate entry, the 401 or 403 of the health request) and `HealthAuthenticationException` in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; `HttpShimTrustTest` (`jp_d11_*`, 9 tests, against an `HttpsServer` and keytool stores) and the `jp_d12_*` tests of `HttpShimInstanceTest` (5 tests) passed with `./mvnw.cmd -q install`; a missing trust store file still fails `start` with `ComponentFailed`; `restart`, which has no `ConfigInvalid`, raises `ComponentFailed` for a stored trust store that no longer opens
- *Manual:* `manual/http-binding.md` names the new entry

### JP-I6 The HTTP shim uses a required service

Summary: JP-I6 Status: done Blocked By: Desc: The `requires` list of a component file: the shim starts the service component, fills `baseUrl` from `endpoints()` and stops it with the instance.

- *Covers:* `JP-D13`, `JP-D14`
- *Deliverables:*
  - The `requires` key of the component file with the `javaInterface` of the service, the start, use and release of the service, and `ConfigInvalid` for a missing `baseUrl`, with tests (`jp_d13_*`, `jp_d14_*`)
- *Done when:*
  - the tests pass and `JP-D13` and `JP-D14` are approved
- *Implementation Item Dependencies:* `JP-I2`, `JH-I31`
- *Evidence:* `HttpShim` (`TengriAware`, the `Require` entries read from `requires`, `acquire`, `serviceBase`, `withBase`, and the services stopped by `stop`, `close` and a failed `start`, `restart` or `reconfigure`) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; `HttpShimRequiresTest` (`jp_d13_*` and `jp_d14_*`, 11 tests, with the service as an embedded component of a real Tengri object) passed with `./mvnw.cmd -q install`; the pom of the module has the shim-jar and shim-embedded jars as test dependencies. `shared` is passed to the service as its config entry `shared` only when it is `false`; the process shim then keeps one process for the instances whose config is equal (`JX-D8`)
- *Manual:* `manual/http-binding.md` describes `requires`

### JP-I7 Optional, enum keys, any and overloads in the HTTP shim

Summary: JP-I7 Status: done Blocked By: Desc: `Values` and the proxy of the HTTP shim handle `Optional<T>`, a map keyed by an enum, an `any` envelope and the schema name of a method.

- *Covers:* `JP-D15`
- *Deliverables:*
  - Code: in `Values.toJson` and `Values.fromJson`, an empty `Optional` written as absent and an absent value read as an empty `Optional` where the declared type is `Optional<T>`, an enum map key by name with `TengriInvalidCallException` for an unknown name, and the `any` envelope through `TengriAny`; in `HttpProxy` and the binding check, the binding found by the schema name of `@ContractMethod`, and by the Java name when there is none
  - Unit tests: a host in each mode against a component in the other, each form above, an unknown enum key, an `any` of each class, and two overloads with their own bindings (`jp_d15_*`)
  - Manual: none: the binding page is updated by `EH-I2`
- *Done when:*
  - a call between a host generated with `optional` and a component generated without it gives the same results as two hosts in one mode
- *Implementation Item Dependencies:* `JH-I34`, `JH-I37`, `JH-I38`, `JH-I40`
- *Evidence:* `Values` (`toJson` and `fromJson` by the declared type, the any envelope through `TengriAny`, the records and enums of the contract taken from its package and its nested classes) and `HttpProxy` (the binding found by `@ContractMethod`, an `Optional<T>` result) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; `HttpShimValuesTest` (`jp_d15_*`, 12 tests, with `OptionalApi` and `NullableApi` as the two modes against one mock `HttpServer`) passed with `./mvnw.cmd -q install`; bytes and a file reference in an `any` are refused with `TengriInvalidCallException`, because JSON carries neither; an empty `Optional` component is left out of an object, and a null component is still written as null
- *Manual:* none: the binding page is updated by `EH-I2`

### JP-I8 Errors with a message, a cause and a family in the HTTP shim

Summary: JP-I8 Status: done Blocked By: Desc: `HttpProxy` makes a declared error from a status with the message of the body or of the `message` path, the failure as the cause, and any member of the family of a listed error.

- *Covers:* `EH-D7`, `JP-D16`
- *Deliverables:*
  - Code: the entry of `errors` as a bare name or as `{error, message}` in the binding check and in `HttpProxy`; the constructor whose last parameter is a `Throwable` (no longer "exactly one public constructor"), with the fields read from the body, the message and the `HttpFailureException` as the cause; a message path that does not lead to text giving the declared message; a subclass of a listed error accepted
  - Unit tests: a bare name, an object with a path, a path that is missing, a body that is not JSON, a subclass of a listed error, an error that cannot be made (`eh_d7_*`, `jp_d16_*`)
  - Manual: none: the binding page is updated by `EH-I2`
- *Done when:*
  - a server that answers `{"clipId": "x", "detail": "The clip is silent"}` with `message: detail` raises the error whose `getMessage()` is that sentence
- *Implementation Item Dependencies:* `JH-I36`
- *Evidence:* `HttpProxy` (`errorEntry` for a bare name or `{error, message}`, `textAt` for the dotted message path, and `declared`, which picks the public constructor whose last two parameters are a `String` and a `Throwable`, reads the fields from the body, and passes the message and the `HttpFailureException` cause) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; the `eh_d7_*` and `jp_d16_*` tests of `HttpShimCallTest` (with the test errors `ClipSilentException`, `GoneException`, `NotFoundException` and `OldStyleException`) passed with `./mvnw.cmd -q install`; the shim has no separate binding check for `errors`, so a malformed entry (an object without `error`) is a `TengriException` when the status answers; with no `message` path the message is now the body, so the earlier tests that expected the declared message changed
- *Manual:* none: the binding page is updated by `EH-I2`

### JP-I9 The HTTP shim asks an instance for its capabilities

Summary: JP-I9 Status: done Blocked By: Desc: After `start`, `restart` and `reconfigure`, the shim calls the `capabilities` method of the binding and stores the answer in the values of the instance.

- *Covers:* `EO-D23`, `JP-D17`
- *Deliverables:*
  - Code: the call of the mapped `capabilities` method with the described values (those of the descriptor, as the shim adjusts them) before `start` returns and after `restart` and `reconfigure`, the answer converted with `toValues()`, replacing the whole set, and no answer when the binding leaves the method unmapped or the answer is absent
  - Unit tests: an answer that replaces the values, an unmapped method, an absent answer, `reconfigure` giving a new answer, and `find` seeing the answer (`eo_d23_*`, `jp_d17_*`)
  - Manual: none: the binding page is updated by `EH-I2`
- *Done when:*
  - an HTTP component of a contract with `instanceCapabilities` that answers shows its own values in `running()`
- *Implementation Item Dependencies:* `JH-I41`, `JH-I43`, `JP-I7`
- *Evidence:* `askCapabilities` of `HttpShim` in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/` (called in `start` before the instance is kept, and after `restart` and `reconfigure`; it sets the values to the described ones, then an answer replaces them); `HttpShimCapabilitiesTest` with `CapApi` (`eo_d23_*`, `jp_d17_*`, 6 tests, against a mock `HttpServer`) passed with `./mvnw.cmd -q install`; `find` is the host's filter over `running()`, which is tested in `ProviderRecheckTest`, so the shim tests check `running()`; a `capabilities` call that fails makes `start` fail with `ComponentFailed` and keeps no instance
- *Manual:* none: the binding page is updated by `EH-I2`

### JP-I10 A returned instance as a handle in the HTTP shim

Summary: JP-I10 Status: done Blocked By: Desc: The HTTP shim reads a handle from the result of a method, makes a child instance with a proxy for the nested methods, and sends the `release` request when it stops.

- *Covers:* `EH-D8`, `EO-D35`, `JP-D17`
- *Deliverables:*
  - Code: the result `encoding: handle` with its `path`; the nested `binding` with the `methods` of the child and the placeholder `{handle}`, in the binding check as well; the child registered with `parentInstanceId`; the `release` request at the stop of a child and of its parent; `NotRestartable` for `restart` and `reconfigure` of a child; the call of `capabilities` for a child
  - Unit tests: a handle read from the body, the child's calls carrying it, `release` at the stop of the child and of the parent, a second call that gives the same handle (two children), a binding with no nested `methods`, and `NotRestartable` (`eh_d8_*`, `eo_d35_*`, `jp_d17_*`)
  - Manual: none: the binding page is updated by `EH-I2`
- *Done when:*
  - a `withModel` served over HTTP returns an engine whose calls go to the model's handle and that is released on stop
- *Implementation Item Dependencies:* `JH-I44`, `JP-I7`, `JP-I9`
- *Evidence:* `HttpProxy` (the result `handle` with its `path`, the nested `binding` of the response with `methods` and `release`, `{handle}` as a value of the child's requests, the child as a proxy of the same contract that is also `AutoCloseable` and sends `release` once on close, a failed release only logged) and `HttpShim` (an `InstanceChildren` for `wrap`, `running`, `resolve`, `stop`, `requireRestartable` and `closeAll`; the instance wrapped for a contract marked `@ReturnsInstance`; `ask`, shared by the instance and the child, with the values of the parent as the described ones; a child whose `capabilities` call fails is released and not kept; a `release` with no `request` key is read as the request itself, also in the binding check) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`; `HttpShimHandleTest` with `HandleApi` (`eh_d8_*`, `eo_d35_*`, `jp_d17_*`, 14 tests, against a mock `HttpServer`) passed with `./mvnw.cmd -q install`; a contract that is not marked `@ReturnsInstance` and a method that does not return the contract itself or an `Optional` of it fail with `TengriException` on a `handle` result; a missing handle is an `HttpFailureException`, or an empty `Optional`; a component that has an `adapter` and no `javaInterface` is not wrapped
- *Manual:* none: the binding page is updated by `EH-I2`

### JP-I11 A restart or reconfigure of the HTTP shim stops the children

Summary: JP-I11 Status: done Blocked By: Desc: A successful `restart` or `reconfigure` of an instance stops its children first, running their `release` requests, and a failed one leaves them running.

- *Covers:* `EO-D35`
- *Deliverables:*
  - Code: in `HttpShim`, `restart` and `reconfigure` stop the children of the instance (deepest first, each with its `release` request) once the new transport is made and its capabilities are asked, before it serves a call; a failure keeps the old transport, its config and its children
  - Unit tests: the children of a restarted and of a reconfigured parent are stopped and released and a call on one raises the error of a gone instance, a failed reconfigure leaves the children running, and the parent can make a new child afterwards (`eo_d35_*`)
  - Manual: `manual/http-binding.md`, the section on a returned instance
- *Done when:*
  - a restart of an HTTP parent releases the child that its `withModel` returned
- *Implementation Item Dependencies:* `JP-I10`
- *Evidence:* `HttpShim.restart` and `reconfigure` in `java/shims/tengri-java-shim-http` (once the new transport is made and the instance has answered `capabilities`, each calls `InstanceChildren.stopChildrenOf` for the instance, deepest first, which sends the `release` of each child; a failure of the config, the check of the transport or the services throws before that, so the old config, transport and children stay); `HttpShimHandleTest` (`eo_d35_*`: restart, reconfigure, a failed reconfigure, and a new child afterwards) and the section "A method that returns an instance" of `manual/http-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/http-binding.md`

### JP-I12 The HTTP shim uses the capabilities helper

Summary: JP-I12 Status: done Blocked By: Desc: `HttpShim` asks capabilities through the helper of the core API, and its own routine is removed.

- *Covers:* `JH-D36`
- *Deliverables:*
  - Code: the reflection routine of `HttpShim` that finds the `capabilities` method and its `hasValues` replaced by the helper of the core API
  - Unit tests: the tests of `JP-I9` and `JP-I10` pass unchanged (`jh_d43_*` for any new one)
  - Manual: none: no change of behaviour
- *Done when:*
  - the shim has no reflection routine of its own for capabilities
- *Implementation Item Dependencies:* `JH-I48`
- *Evidence:* `HttpShim` in `java/shims/tengri-java-shim-http` calls `ComponentCapabilities.ask` of the core API at its two places (an instance, and the child of a parent), after a check that a binding maps `capabilities`, and its own `ask` and `hasValues` are removed; the tests of `JP-I9` and `JP-I10` pass unchanged, with `./mvnw.cmd -q install`
- *Manual:* none: no change of behaviour

### JP-I13 A failed capabilities call rolls back a restart or a reconfigure of the HTTP shim

Summary: JP-I13 Status: done Blocked By: Desc: When the `capabilities` call fails after a `restart` or a `reconfigure`, the HTTP shim keeps the old config, transport and capability values and raises `ComponentFailed`.

- *Covers:* `EO-D30`
- *Deliverables:*
  - Code: in `HttpShim`, `restart` and `reconfigure` ask for the capabilities before the new config, transport and services replace the old ones, or put the old ones back when the call fails; the new transport and the services that the call acquired are closed; `start` keeps failing with `ComponentFailed` and releasing the instance
  - Unit tests: a failing `capabilities` at `start`, at `restart` and at `reconfigure` raises `ComponentFailed`; after a failed `restart` or `reconfigure` the instance still has its old config and capability values and still answers calls; an answer that does not fit the typed record is the same failure (`eo_d30_*`)
  - Manual: `manual/http-binding.md`, where it describes `capabilities`
- *Done when:*
  - a `reconfigure` whose `capabilities` call fails leaves the instance on its old config
- *Implementation Item Dependencies:* `JP-I9`
- *Evidence:* `HttpShim.restart` and `reconfigure` in `java/shims/tengri-java-shim-http` call `switchTo`: it swaps in the new config, services and transport, asks `capabilities`, and when that fails puts the old config, services, transport and capability values back, closes the new transport and the new services, and raises `ComponentFailed`; on success the children stop (their `release` goes to the transport that issued the handle, which `HttpProxy` keeps) and then the old transport closes; `HttpShimCapabilitiesTest` and `HttpShimHandleTest` (`eo_d30_*`, `eo_d35_the_release_of_a_child_goes_to_the_transport_that_issued_its_handle`) and the section "The capabilities of an instance" of `manual/http-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/http-binding.md`

### JP-I14 A record rule that a value read from a binding breaks is the invalid-call error

Summary: JP-I14 Status: done Blocked By: Desc: `Values.fromJson` of the HTTP shim lets the `TengriInvalidCallException` of a record constructor out, in place of wrapping it in `IllegalArgumentException`.

- *Covers:* `ES-D15`
- *Deliverables:*
  - Code: in `Values.fromJson`, a record constructor that raises `TengriInvalidCallException` (a violated rule, `JH-D25`) has that error reach the caller, with the message that names the rule; a failure of any other kind keeps its current error
  - Unit tests: a response whose record breaks a rule raises `TengriInvalidCallException` that names the rule, for a result, a nested record and a record in a list; a record that is made well and a value that does not fit the type behave as before (`es_d15_*`)
  - Manual: `manual/http-binding.md`, where it describes the errors of a result
- *Done when:*
  - a response that breaks a record rule gives the caller `TengriInvalidCallException`
- *Implementation Item Dependencies:* `JH-I32`
- *Evidence:* `Values.fromJson` in `java/shims/tengri-java-shim-http` rethrows the `TengriInvalidCallException` of a record constructor, and keeps the `IllegalArgumentException` for any other failure; `ValuesRecordRuleTest` (`es_d15_*`: a result, a nested record, a record in a list, a record made well, a value that does not fit, another failure) and the text on the errors of a `json` result in `manual/http-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/http-binding.md`

### JP-I15 One form of release, and no parameter named handle in the HTTP shim

Summary: JP-I15 Status: done Blocked By: Desc: The HTTP shim accepts `release` only as `{request, ok}` and skips a binding whose nested method has a parameter named `handle`.

- *Covers:* `EH-D9`
- *Deliverables:*
  - Code: in the binding check of the HTTP shim, a `release` that is a bare request, or a nested method whose interface method has a parameter named `handle`, makes the file be skipped with a logged warning; the code that accepted the bare request is removed
  - Unit tests: `{request, ok}` with and without `ok` is accepted, a bare request is skipped, and a nested method with a `handle` parameter is skipped, also in a grandchild (`eh_d9_*`; the tests that used the bare form are changed)
  - Manual: `manual/http-binding.md` drops the bare form of `release` and says that a parameter named `handle` is refused
- *Done when:*
  - a binding with a bare `release`, and one with a `handle` parameter in a nested method, are not loaded
- *Evidence:* `BindingCheck` (new, the check of the nested bindings at load) in `java/shims/tengri-java-shim-http/src/main/java/com/diamondq/tengri/shim/http/`, called by `read` of `HttpShim`; the bare form of `release` is removed from `HttpShim.collect` and `HttpProxy.release`; `HttpShimReleaseFormTest` (`eh_d9_*`, 6 tests, with `HandleParamApi`) and the changed `SECRET` binding of `HttpShimHandleTest` passed with `./mvnw.cmd -q install`; the `handle` parameter is checked only when the `javaInterface` of the file can be loaded
- *Implementation Item Dependencies:* `JP-I10`
- *Manual:* `manual/http-binding.md`

### JP-I16 The HTTP shim checks the tag of an any in a call

Summary: JP-I16 Status: done Blocked By: Desc: The HTTP shim checks the tag of the `any` parameters and result of a call, when it writes and reads the envelope, so that a remote component behaves as an embedded one.

- *Covers:* `JH-D35`
- *Deliverables:*
  - Code: in the HTTP shim, the arguments of a call are checked before they are written, and the result after it is read, with `AnyCallCheck` of the core API (`JH-I46`); a bad value raises `TengriInvalidCallException`
  - Unit tests: a bad `any` argument and a bad `any` result raise the invalid-call error, also inside a list, a map, a record and an optional, and a call with no `any` is unchanged (`jh_d35_*`)
  - Manual: `manual/http-binding.md`
- *Done when:*
  - an HTTP component called with an `Object` that is not an allowed type raises the invalid-call error
- *Implementation Item Dependencies:* `JH-I46`
- *Evidence:* `HttpProxy.invoke` in `java/shims/tengri-java-shim-http` (for a contract that `AnyCallCheck.hasAny` finds an any in, it runs `AnyCallCheck.arguments` before the envelope is written and the new `AnyCallCheck.resultRead` after the answer is read); `AnyCallCheck.resultRead` in `java/tengri-java-api` (the envelope check of a result: the value was already checked against its tag as it was read, where a map keyed by an enum is allowed, which the direct-call check refuses, so only a null where the any is not nullable is left); the records and enums nested in the contract are declared for `AnyCallCheck` as for the shim; `HttpShimAnyCheckTest` (`jh_d35_*`, with `AnyCheckApi`) and the section "An any in a call" of `manual/http-binding.md`; passed with `./mvnw.cmd -q install`
- *Manual:* `manual/http-binding.md`

### JP-I17 The HTTP shim reads the report entry of a binding

Summary: JP-I17 Status: done Blocked By: Desc: The HTTP shim asks an instance through the `report` entry of its binding, and a nested binding may have its own, in place of a mapped method `capabilities`.

- *Covers:* `EO-D33`, `EH-D10`
- *Deliverables:*
  - Code: the binding reader takes `binding.report` (and the one of a nested binding), as a method entry with the parameter `described`; the shim sends it after `start`, `restart` and `reconfigure`, and after the start of a child, with the described values (those of the parent for a child), and replaces the set with the answer; a binding with no `report` gives no answer; the check `bindingMapsCapabilities` and the method `capabilities` of the proxy are removed
  - Unit tests: an answer that replaces the values, no `report`, a failed response, an answer that breaks a rule of the contract, a child with its own `report`, and `restart` and `reconfigure` (`eh_d10_*`, `eo_d33_*`, `eo_d30_*`)
  - Manual: none: the page is changed by `EH-I3`
- *Done when:*
  - an HTTP component with a `report` shows its reported values in `running()` and in `find`
- *Implementation Item Dependencies:* `JH-I60`, `JH-I61`
- *Evidence:* `HttpProxy` in `java/shims/tengri-java-shim-http` reads `binding.report` (and the one of a nested binding) as a method entry with the parameter `described`; a proxy of a binding with a `report` also implements `TengriCapabilityReporter`, so `ComponentCapabilities.ask` sends the request after `start`, `restart` and `reconfigure` and after the start of a child (with the values of the parent), and the answer replaces the set; a binding with no `report` gives no answer; `bindingMapsCapabilities`, `HttpProxy.maps` and the method `capabilities` of the fixtures `CapApi`, `HandleApi` and `RuleApi` are gone, and the fixtures of the tests have `report` entries. `HttpShimCapabilitiesTest` (`eo_d33_*`, `eh_d10_*`, `eo_d30_*`), `HttpShimHandleTest` (`eh_d10_*`, with a child with its own `report` and one with none) and `HttpShimRulesTest` (`es_d25_*`) pass. HTTP shim result with `./mvnw.cmd -q install -fae -Dmaven.test.failure.ignore=true`: 192 tests, none failing (191 before, plus the child with no `report`). The process shim has 259 tests, none failing (2 skipped as before). The only failing tests of the reactor are the 23 expected ones, fixed by `JT-I9` and `JE-I9`: `tengri-java-shim-jar` (11: `JarShimCapabilitiesTest` 6, `JarShimChildrenTest` 1, `JarShimRulesTest` 4) and `tengri-java-shim-embedded` (12: `EmbeddedShimCapabilitiesTest` 5, `EmbeddedShimChildrenTest` 2, `EmbeddedShimRulesTest` 5), the names being those listed in the Evidence of `JH-I61` for those two modules; no other test fails
- *Manual:* `manual/http-binding.md`

### JP-I18 The HTTP shim resolves the error names of a binding against the contract

Summary: JP-I18 Status: done Blocked By: Desc: The HTTP shim reads a name in `errors` as the contract writes it, bare or qualified, and raises the class of the contract that declares the error.

- *Covers:* `EH-D11`, `JH-D45`
- *Deliverables:*
  - Code: the binding reader resolves a name in `errors` (an entry of a status, or of a family) against the contract: a bare name that the contract declares or imports with a list, or `Contract.Name` for another error of an imported contract; the proxy raises `<package of the contract that declares it>.<name>Exception` (`JP-D10`); the `contractId` of a file is the full id (`ES-D30`) and a file with another form is skipped with a logged warning
  - Unit tests: a bare declared error, a bare imported error, a qualified imported error, an unknown name, and a file with a short contract id (`eh_d11_*`, `jh_d45_*`)
  - Manual: `manual/http-binding.md`
- *Done when:*
  - an HTTP component whose binding maps a status to an error of an imported contract raises that error
- *Implementation Item Dependencies:* `JH-I65`
- *Evidence:* `HttpProxy.errorClassName` in `java/shims/tengri-java-shim-http` resolves a name of `errors` against the contract: the generator lists every error that a method raises, declared or imported, checked or not, in the `throws` of the Java method, each in the package of the contract that declares it, so the shim finds `<Name>Exception` among the exception types of the method, a qualified `Contract.Name` also by the last segment of the package (the contract name in lower case), and a member of a family that the method does not list in the package of each listed error and of the contract; no match is an `HttpFailureException`. `HttpShim.read` takes only a full contract id (`ES-D30`), and a file with another form is skipped with a logged warning. `HttpShimErrorNamesTest` (`eh_d11_*`, `jh_d45_*`, with `ImportedErrorsApi` and `lib.BoomException`) and the existing tests, whose contract ids are now full ids (`com.diamondq.tengri.test.*`); the section "The errors of a method" of `manual/http-binding.md`; passed with `./mvnw.cmd -q install` (whole reactor)
- *Known gaps:*
- *Manual:* `manual/http-binding.md`

### JP-I19 The HTTP shim reads an imported error that the method does not list by its full id

Summary: JP-I19 Status: done Blocked By: Desc: A name in `errors` that is not a bare name of the contract is the full id of an imported error, and the shim finds its class from the id and no longer searches packages or reads `Contract.Name`.

- *Covers:* `EH-D12`
- *Deliverables:*
  - Code: `HttpProxy.errorClassName` reads a bare name as before and any other name as a full id (`ES-D30`), finds the class of the error from it, and refuses `Contract.Name`; the search of the package of each listed error and of the contract for a family member is removed
  - Unit tests: a family member of an imported contract that the method does not list, named by its full id, is raised; `Contract.Name` is refused; an unknown id gives the `HttpFailureException` (`eh_d12_*`)
  - Manual: `manual/http-binding.md`, section "The errors of a method"
- *Done when:*
  - an HTTP component whose binding maps a status to a family member that the method does not list raises that error
- *Implementation Item Dependencies:* `JP-I18`
- *Evidence:* `HttpProxy.errorClassName` in `java/shims/tengri-java-shim-http` reads a bare name among the exception types of the Java method (otherwise in the package of the contract) and any other name as a full id (`ES-D30`), whose class is `<id>Exception`; the search of packages and the `Contract.Name` form are gone. `HttpShimErrorNamesTest` (`eh_d12_*`: a family member of an imported contract that the method does not list is raised by its full id, `Lib.Boom` is refused, an unknown id gives the `HttpFailureException`, with `lib.BoomChildException`); the section "The errors of a method" of `manual/http-binding.md`; passed with `./mvnw.cmd -q install` (whole reactor)
- *Known gaps:*
  - the shim finds the class of an error by its full id as a Java package and class name, so it does not find it when the generator option `packages` puts the contract in another package [accepted: `EH-D12` says the shim finds the class from the id, which is the generator default package]
- *Manual:* `manual/http-binding.md`

### JP-I20 The HTTP shim makes an ordinary instance for a handle

Summary: JP-I20 Status: done Blocked By: Desc: The HTTP shim makes an ordinary, independent instance for a returned handle, with no `parentInstanceId`, and no longer stops it when the component that returned it stops, restarts or reconfigures.

- *Covers:* `EO-D35`, `EO-D36`, `JH-D49`
- *Deliverables:*
  - Code: an instance for a handle has no `parentInstanceId`, is found by `find` and `acquire`, and is restarted and reconfigured as any other; `release` is sent when it stops; a stop, restart or reconfigure of the component that returned it stops no instance, and the old transport is no longer kept for its release (`EO-D36` point 3)
  - Unit tests: the tests of children, of the stop of children and of their release are rewritten to the rules of `EO-D35` and `EO-D36` (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`)
  - Manual: `manual/http-binding.md` says who stops a handle instance and no longer says "child"
- *Done when:*
  - `./mvnw.cmd -q install` passes for the HTTP shim
  - nothing in the shim or its page names a child or `parentInstanceId`
- *Implementation Item Dependencies:* `JH-I73`
- *Evidence:* `HttpShim.newHandleInstance` in `java/shims/tengri-java-shim-http` makes an `Instance` for a handle (its own id, its own `HttpTransport` made from the config of the instance that returned the handle, the component id `<component>/<method>`, no `parentInstanceId`) that `HttpProxy` asks for through its `HandleMaker`; it is in `running()`, is wrapped by `TengriProxy.wrap` with `TengriProxy.known`, sends `release` to its current transport when it stops or the shim closes, and is restarted and reconfigured as any other; `InstanceChildren` is no longer used and the old issuer transport is gone. `HttpShimHandleTest` is rewritten (`eo_d35_*`, `eo_d36_*`, `jh_d49_*`, `eh_d8_*`, `eh_d10_*`, with the test helper `com.diamondq.tengri.TestHost`); the section "A method that returns an instance" of `manual/http-binding.md`. 197 of the 208 tests of the module pass; the 11 of `HttpShimRequiresTest` fail only because the Tengri JAR shim, which `Tengri.builder()` loads, does not build until `JT-I11`
- *Manual:* `manual/http-binding.md`

### JP-I21 A handle instance of the HTTP shim has the lifecycle of any instance

Summary: JP-I21 Status: done Blocked By: Desc: The HTTP shim restarts and reconfigures an instance made for a handle as any other instance, with the health check of its component.

- *Covers:* `EO-D37`
- *Deliverables:*
  - Code: `restart` and `reconfigure` of a handle instance run the same steps as for any instance
  - Unit tests: the restart and reconfigure of a handle instance with its health check (`eo_d37_*`)
  - Manual: `manual/http-binding.md` states the rule
- *Done when:*
  - `./mvnw.cmd -q install` passes for the HTTP shim
- *Implementation Item Dependencies:* `JP-I20`
- *Evidence:* No code change was needed: `HttpShim.restart` and `HttpShim.reconfigure` already run `open` (the health request of the binding of the component) and `askCapabilities` through `switchTo` for an instance made for a handle, with no service steps; `JP-I20` had made the instance ordinary. `HttpShimHandleTest` has the new tests `eo_d37_*` (restart and reconfigure with the health request and the capabilities call, and the instance kept as it was when the health check or the capabilities call fails); the section "A method that returns an instance" of `manual/http-binding.md` states the rule. `./mvnw.cmd -q install` passes from the root.
- *Known gaps:*
- *Manual:* `manual/http-binding.md`

### JP-I22 The folders of the HTTP shim use ConfigTexts

Summary: JP-I22 Status: done Blocked By: Desc: `folders` is read with `ConfigTexts.decode`, a Windows path is written with a forward slash or a doubled backslash, and the manual, tests and examples change with it.

- *Covers:* `JP-D18`, `EO-D43`
- *Deliverables:*
  - Code: `HttpShim` reads `folders` with `ConfigTexts.decode`
  - Unit tests: `C:/data` and `C:\\data` give the same folder, and a single backslash before a non-escape is `ConfigInvalid` for `folders` (`jp_d18_*`)
  - Manual: `manual/http-binding.md` and the examples
- *Done when:*
  - `./mvnw.cmd -q install` passes for the whole reactor
- *Implementation Item Dependencies:* `JH-I83`
- *Evidence:* `HttpShim.configShim` reads `folders` with `ConfigTexts.decode`: a line is not trimmed, an empty line is ignored, and a text that `decode` refuses (a single backslash before a non-escape or at the end) is `ConfigInvalid` for `folders`. Tests in `HttpShimFolderRulesTest`: `jp_d18_a_forward_slash_and_a_doubled_backslash_give_the_same_folder`, `jp_d18_a_line_is_not_trimmed`, `jp_d18_a_single_backslash_before_a_non_escape_is_config_invalid_for_folders`; `jp_d6_each_line_is_one_folder_*` no longer pads its lines. The other tests of the module write their folders with a forward slash. `manual/http-binding.md` (section "Config entries") is updated; no example file names a folder. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/http-binding.md`

Coverage rows:
| `JP-D18` | `JP-I22` | `jp_d18_*` |

### JP-I23 The HTTP shim keeps a broken file as a failing candidate

Summary: JP-I23 Status: done Blocked By: Desc: The HTTP shim lists a broken component file and fails its `describe` and `start`, raises `DiscoverFailed` when no component can be named, and reports and rereads an unreadable file, in place of skipping and ignoring with a logged warning.

- *Covers:* `JP-D19`, `EH-D13`, `EO-D47`
- *Deliverables:*
  - Code: a file that gives a component id and a contract id and is broken (no `binding` map, a bare `release`, a nested method with a parameter named `handle`, a name in `defaults` that is no entry, a duplicate id that loses with another contract id) is listed, and `describe` and `start` raise `ComponentFailed` that names the file, the component and the fault; a file with no component id or contract id, and a `*.yaml` file with no descriptor, make `discover` raise `DiscoverFailed` that names the file; an unreadable file or folder goes to the listener (`JH-D54`) and is read again at the next scan
  - Unit tests: each fault above (`jp_d19_*`, `eh_d13_*`); the existing tests of the shim that expect a skip or an ignore now expect a failing candidate or a raise (to list in the Evidence)
  - Manual: `manual/http-binding.md` says that a broken file is a failing candidate and what makes `discover` raise
- *Done when:*
  - `./mvnw.cmd -q install` passes for the HTTP shim
- *Implementation Item Dependencies:* `JT-I13`
- *Evidence:* `HttpShim` keeps a `fault` text on a `ComponentDef` and keys components by component id and contract id (the seed too). A file that gives a valid component id and a full contract id and is broken (no `binding` map, a bare or non-map `release` and a nested method with a parameter named `handle` through `BindingCheck`, a `defaults`, `capabilities`, `requires`, `javaInterface` or `adapter` of the wrong form, capabilities that break a contract rule, a name in `defaults` that is no config entry with the name in the reason, a duplicate id that loses with another contract id) is listed, and `describe` and `start` raise `ComponentFailed` with a reason that names the file, the component and the fault. A file with no usable component id or contract id (also a short contract id), a YAML file that is not valid, not a map or not UTF-8 text, and a duplicate YAML key are collected and make `discover` raise `DiscoverFailed` naming each file; `describe` and `start` do not raise it. A folder or file that throws `IOException` (the read failure that the YAML reader wraps is unwrapped) goes to `tengri.listener().unreadable` at `discover` (a logged warning with no Tengri attached), is not cached and is read again at the next scan. A duplicate with the same id and contract id keeps the first with a logged warning (P-C39). The old `warnUnknownDefaults` is removed. Tests: `HttpShimTest` (`jp_d19_*`, `eo_d47_*`, `eh_d13_a_file_without_the_binding_is_a_failing_candidate`: each fault, `DiscoverFailed` for each unnamed file, a file that is not UTF-8, a losing duplicate with another contract id, an unreadable file and an unreadable folder that become readable), `HttpShimReleaseFormTest` (`eh_d13_*`), `HttpShimFolderRulesTest` (`eh_d13_*`), and these tests now expect a failing candidate or a raise instead of a skip: `HttpShimTest.jp_d1_a_malformed_file_is_skipped_and_the_others_stay` (now `jp_d19_a_broken_file_with_an_id_and_a_contract_is_a_failing_candidate` and `jp_d19_a_file_with_no_component_id_or_no_contract_id_makes_discover_raise`), `jp_d1_two_files_with_one_id_the_first_folder_wins` (now `jp_d19_two_files_with_one_id_and_two_contracts_the_loser_is_a_failing_candidate`, with `jp_d1_two_files_with_one_id_and_one_contract_the_first_folder_wins`), `jp_d1_a_file_that_becomes_malformed_is_removed`, `eh_d1_a_file_without_the_binding_is_not_a_component`, `HttpShimFolderRulesTest.eh_d5_*` (two tests), `HttpShimReleaseFormTest.eh_d9_*` (four tests), `HttpShimErrorNamesTest.jh_d46_a_file_with_a_short_contract_id_is_skipped`, `HttpShimCallTest.jp_d7_a_key_that_is_not_text_makes_the_file_skipped`, `HttpShimInstanceTest.jp_d5_a_default_that_is_no_entry_is_ignored` and `jp_d5_malformed_defaults_make_a_malformed_file`, `HttpShimRequiresTest.jp_d14_a_requires_class_that_is_missing_* (renamed to say a failing candidate)`, and `HttpShimRulesTest.es_d25_a_descriptor_that_breaks_a_rule_is_not_offered`. `manual/http-binding.md` is updated. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/http-binding.md`

### JP-I24 A component file whose capabilities break a contract rule is a failing candidate

Summary: JP-I24 Status: done Blocked By: Desc: The HTTP shim lists a component file whose capability values break a rule of the contract and fails its `describe` and `start`, in place of leaving it out with a logged warning.

- *Covers:* `ES-D39`
- *Deliverables:*
  - Code: a file that gives a component id and a contract id and whose capabilities break a rule of the contract (`ES-D25` point 3) is listed, and `describe` and `start` raise `ComponentFailed` whose reason names the file, the component and the rule
  - Unit tests: a file that breaks a capability rule is listed and fails `describe` and `start` (`es_d39_*`); the existing test that expects the file to be left out changes (to list in the Evidence)
  - Manual: `manual/http-binding.md` says what a descriptor that breaks a capability rule does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the HTTP shim
- *Implementation Item Dependencies:* `JP-I23`
- *Evidence:* No code change was needed: `HttpShim.readFile` already checks the capabilities of a file that gives a valid component id and a full contract id with `ComponentCapabilities.check` and lists a file that breaks a rule of the contract as a failing candidate (made with `JP-I23`), so `describe` and `start` raise `ComponentFailed` and the reason names the file, the component and the rule. The test `HttpShimRulesTest.es_d25_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` is renamed `es_d39_a_descriptor_that_breaks_a_rule_is_a_failing_candidate` and now checks that the reasons of both `describe` and `start` name the file, the component and the rule `ordered`; the section "A broken file" of `manual/http-binding.md` lists a capability that breaks a rule. `./mvnw.cmd -q install` passes from the root.
- *Known gaps:*
- *Manual:* `manual/http-binding.md`

### JP-I25 A duplicate component id with the same contract id is a failing candidate

Summary: JP-I25 Status: done Blocked By: Desc: The HTTP shim lists a ref that two files define once, and `describe` and `start` of it raise `ComponentFailed` that names every file, in place of dropping the second file with a logged warning.

- *Covers:* `EO-D52`
- *Deliverables:*
  - Code: a component id and contract id that two or more files give is listed once; `describe` and `start` of it raise `ComponentFailed` whose reason names every file that defines it, a broken one too; no file wins; the warning that drops the second file goes
  - Unit tests: `eo_d52_*` in the HTTP shim tests: two files, three files, a broken first file, and the same id with another contract id (a separate ref, as `EO-D47` says)
  - Manual: `manual/http-binding.md` says what a duplicate does
- *Done when:*
  - `./mvnw.cmd -q install` passes for the HTTP shim
- *Implementation Item Dependencies:* `JP-I23`
- *Evidence:* `HttpShim.scan` collects every definition of a ref (component id and contract id) and lists a ref with two or more files once, as a failing candidate whose fault names every file, a broken one too; `describe` and `start` raise `ComponentFailed`. No file wins, whatever the order of the folders. The logged warning that dropped the second file is gone. The same id with another contract id stays a separate ref (a failing loser, EO-D47). Tests in `HttpShimTest`: `eo_d52_two_files_with_one_id_and_one_contract_are_listed_once_and_fail` (both folder orders), `eo_d52_two_files_in_one_folder_fail`, `eo_d52_three_files_are_all_named`, `eo_d52_a_broken_first_file_is_named_too`, `eo_d52_the_same_id_with_another_contract_is_a_separate_ref`; they replace `jp_d1_two_files_with_one_id_and_one_contract_the_first_folder_wins` and `jp_d1_two_files_with_one_id_in_one_folder_the_first_file_name_wins`. `manual/http-binding.md` is updated. `./mvnw.cmd -q install` passes for the whole reactor.
- *Known gaps:*
- *Manual:* `manual/http-binding.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `ES-D39` | `JP-I24` | `es_d39_*` |
| `JP-D19` | `JP-I23` | `jp_d19_*` |
| `EH-D13` | `JP-I23` | `eh_d13_*` |
| `EO-D47` | `JP-I23` | `eo_d47_*` |
| `EO-D37` | `JP-I21` | `eo_d37_*` |
| `EO-D35` | `JP-I10`, `JP-I11`, `JP-I20` | `eo_d35_*` |
| `EO-D36` | `JP-I20` | `eo_d36_*` |
| `JH-D49` | `JP-I20` | `jh_d49_*` |
| `EH-D12` | `JP-I19` | `eh_d12_*` |
| `EH-D11` | `JP-I18` | `eh_d11_*` |
| `JH-D45` | `JP-I18` | `jh_d45_*` |
| `EO-D33` | `JP-I17` | `eo_d33_*` |
| `EH-D10` | `JP-I17` | `eh_d10_*` |
| `EH-D1` | `JP-I1` | `eh_d1_*` |
| `JP-D1` | `JP-I1` | `jp_d1_*` |
| `JP-D6` | `JP-I4` | `jp_d6_*` |
| `EH-D5` | `JP-I4` | `eh_d5_*` |
| `JP-D2` | `JP-I2` | `jp_d2_*` |
| `JP-D5` | `JP-I2` | `jp_d5_*` |
| `EH-D2` | `JP-I3` | `eh_d2_*` |
| `EH-D3` | `JP-I3` | `eh_d3_*` |
| `EH-D4` | `JP-I3` | `eh_d4_*` |
| `JP-D3` | `JP-I3` | `jp_d3_*` |
| `JP-D4` | `JP-I3` | `jp_d4_*` |
| `JP-D7` | `JP-I3` | `jp_d7_*` |
| `JP-D8` | `JP-I3` | `jp_d8_*` |
| `JP-D9` | `JP-I3` | `jp_d9_*` |
| `JP-D10` | `JP-I3` | `jp_d10_*` |
| `JP-D11` | `JP-I5` | `jp_d11_*` |
| `JP-D12` | `JP-I5` | `jp_d12_*` |
| `JP-D13` | `JP-I6` | `jp_d13_*` |
| `JP-D14` | `JP-I6` | `jp_d14_*` |
| `JP-D15` | `JP-I7` | `jp_d15_*` |
| `EH-D7` | `JP-I8` | `eh_d7_*` |
| `JP-D16` | `JP-I8` | `jp_d16_*` |
| `JP-D17` | `JP-I9`, `JP-I10` | `jp_d17_*` |
| `JH-D36` | `JP-I12` | `jh_d43_*` |
| `JH-D35` | `JP-I16` | `jh_d35_*` |
| `EO-D30` | `JP-I13` | `eo_d30_*` |
| `EH-D9` | `JP-I15` | `eh_d9_*` |
| `ES-D15` | `JP-I14` | `es_d15_*` |
| `JP-D18` | `JP-I22` | `jp_d18_*` |

| `EO-D52` | `JP-I25` | `eo_d52_*` |
