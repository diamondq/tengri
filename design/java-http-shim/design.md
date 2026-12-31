# HTTP Shim

The Java shim for components that are servers reached over HTTP(S). It reads the component files of its folders, and calls
the server by the binding of each component (`EH-`).

*Depends on:* HTTP Binding.
*Used by:* nothing.

## Decisions

- **JP-D1** *(approved; settles P-C7 question 1; modified by JP-D19)* **The shim is configured with a list of folders.**
  The shim implements the shim contract (`EO-D14`, `EO-D15`). Its config has one entry, `folders`, of kind
  `texts` and required, the folders to read. `describeShim` returns it, and `configShim` raises `ConfigInvalid` for
  `folders` when it is empty or when an item is not a folder. `discover` reads the `*.yaml` files in each folder, not
  its sub-folders, and each valid file is one component (`EH-D1`). A file that is malformed is skipped with a logged
  warning. The component id is unique across the folders: when two files have the same id, the first by the order of
  `folders` and then by file name wins, and the other is skipped with a logged warning. The seed of `discover` stands
  for the files seen (their names and modification times), so a changed, added or removed file, and a folder added or
  removed by a later `configShim`, appear in `components` and `removed`.

- **JP-D2** *(approved; settles P-C7 questions 2 and 4)* **The base URL and the credentials are config entries of the instance.**
  `describe` returns the config entries of a component: `baseUrl` (text, required), the entries that its binding names
  with `{config.name}` (secret when they hold a credential, `EO-D15`), and the settings of the transport (`JP-D3`).
  They are given to `start`, changed by `reconfigure`, and never kept in the component file. A component file may give a
  default for an entry, such as a default `baseUrl`. `start` makes the `health` request of the binding (`EH-D4`) and fails when
  it does not get the `ok` status. When the binding has no `health`, `start` only checks that it can connect to the
  base URL, and any HTTP status counts as reachable. One file and one `baseUrl` make one instance, so two servers of
  one type are two instances with their own capability values (`EO-D17`).

- **JP-D3** *(approved; modified by JP-D13)* **Security, lifecycle, errors and types of the HTTP shim.**
  1. The shim owns the security of its transport (`EO-D12`). The config entries of a component include `trustStore`
     (optional) for TLS and `timeoutSeconds` (a number, 30 by default). A binding sends a credential in a header with
     `{config.name}`, so that bearer, a named header and basic are all written in the binding.
  2. The shim does not own the server. `stop` drops the instance and does not touch the server, `restart` makes the
     `start` check again and keeps the instance id and the config (`EO-D14`), and `running()` lists the instances
     started by this shim. The shim never starts or stops the server process.
  3. A connection failure or a timeout raises `HttpShimUnavailable`. A status of 401 or 403 that the binding does not
     map to a declared error raises `AuthenticationFailed`, the failure that `EO-D12` requires. Any other status that
     the binding does not map raises `HttpFailure` with the status and the body as text. These are errors of the shim,
     not of the contract.
  4. A `bytes` parameter or result is a body (`EH-D3`). A file reference (`ES-D8`) is a path of the host and does not
     cross HTTP: the shim reads the file and sends it as `bytes`, or raises `InvalidCall` (`ES-D4`) for a path it
     cannot read. A response is read whole, because there is no streaming (`ES-D9`).

- **JP-D4** *(approved)* **The module, the proxy, the adapter and the tests.**
  1. The shim is the module `tengri-java-shim-http` (`com.diamondq.tengri.java.shims`, `JH-D8`), with the class
     `com.diamondq.tengri.shim.http.HttpShim`, a `JavaShim` (`JH-D17`) with a public constructor without
     parameters, as `JH-D19` needs. It uses the JDK `java.net.http.HttpClient`.
  2. `resolve` returns a `java.lang.reflect.Proxy` that implements the Java interface of the component. A call is a
     request made by the binding (`EH-D3`), and the response is the result or the error.
  3. A binding that cannot describe a server names, in its file, an adapter class (`adapter: <class>`) that implements
     the contract and is made in place of the proxy. It is a normal class on the class path of the host, with the
     config of the instance.
  4. The tests start a mock HTTP server in the test (the JDK `com.sun.net.httpserver.HttpServer`), which checks the
     path, query, headers and body of each request and returns the response that the test sets. No real server is
     needed.

- **JP-D5** *(approved; modified by JP-D19)* **The config entries of a component: defaults, secrets and kinds.**
  This completes `JP-D2` and `JP-D3`. The entries that `describe` returns are these:
  1. The component file may have a top-level key `defaults`, a map from the name of an entry to its default, a text, a
     whole number or a boolean, given to the entry as text. It may name `baseUrl`, `trustStore`, `timeoutSeconds` or an
     entry of the binding. A file whose `defaults` is not a map, or has a value of another type, is malformed
     (`JP-D1`); a name that is no entry is ignored with a logged warning.
  2. `baseUrl` is a required text. `trustStore` is an optional text, the path of a trust store file.
     `timeoutSeconds` is an optional number with the default `30`. Each entry that the binding names with
     `{config.name}` is a text, required, with no default unless `defaults` gives one. The first three are not secret.
  3. An entry of the binding is secret when its `{config.name}` appears in a value of a `headers` map of a request
     (the `health` request included) and in no other place, and not secret otherwise; a placeholder in a `path`, a
     `query` or a `body` does not make it secret.
  4. A config for `start` or `reconfigure` is applied over the defaults, and an entry that has no value after that
     and is required raises `ConfigInvalid` for it. A `timeoutSeconds` that is not a positive whole number, and a
     `baseUrl` that is not an absolute `http` or `https` URL, raise `ConfigInvalid` for that entry.

- **JP-D6** *(approved; modified by JP-D18)* **The folders text is one folder on each line.**
  This completes `JP-D1`. The schema gives a config value of kind `texts` as one text and leaves the way a
  shim reads the list to the shim. The `folders` text is read as one folder on each line: a line is trimmed, a blank
  line is ignored, and a line is not split at a path separator, because a folder name may hold any other character.
  The text with no folder left is empty, which `JP-D1` makes `ConfigInvalid` for `folders`.

- **JP-D7** *(approved)* **The Java interface and the adapter of a component file.**
  This completes `JP-D4`. `resolve` has only the instance, so the shim needs the Java interface of the component from the
  file. Two optional top-level keys of a component file are only for the Java shim, and another shim ignores them:
  1. `javaInterface` is the fully qualified name of the Java interface of the component. The shim loads it with its own
     class loader and checks that its `@Contract` value (`JH-D20`) is the `contractId` of the file.
  2. `adapter` is the fully qualified name of the adapter class (`JP-D4` point 3). It has a public constructor with one
     parameter, the `ComponentConfig` that holds the effective config of the instance (`JP-D5` point 4, secrets
     included), and it implements the contract.
  3. A file with `adapter` needs no `javaInterface`, and a file with neither has no Java object: `resolve` of its
     instance raises a `TengriException` (unchecked) with the reason. A class that cannot be loaded or made, or that is
     not the contract, raises the same.
  4. A file that has an `adapter` still holds the `binding` map (`EH-D5`), which may be empty.

- **JP-D8** *(approved)* **The proxy: the parameters of a call.**
  This completes `EH-D3` for the Java proxy of `JP-D4`:
  1. A parameter is named by its Java parameter name (`Parameter.getName()`), so the contract must be compiled with
     `-parameters`, as the schema generator output of the DiamondQ build is; a method whose parameter names are
     missing raises `TengriInvalidCallException`.
  2. A placeholder in a text takes the text of a parameter: a `String` as it is, a `long`, a `double` or a `boolean` as
     `String.valueOf`, an enum as its constant name; a list, a map, a record or `bytes` raises
     `TengriInvalidCallException`. A null (absent optional) parameter leaves out its query entry, header or form field.
  3. A JSON field whose value is exactly one placeholder (`EH-D3` point 3) keeps the type of the parameter: a number, a
     boolean or a text, a list as a JSON array, a map as an object, a record as an object of its component names, an
     enum as its name. A null parameter leaves the field out.

- **JP-D9** *(approved)* **The proxy: the result of a call.**
  This completes `EH-D4` point 1 for the Java proxy of `JP-D4`:
  1. A `result` of encoding `json` is read from the body, or from the `path` into it, into the return type. A record
     is made from the fields of the object by the names of its components, a missing field is null (the zero of a
     primitive); `long`, `double`, `boolean`, `String`, an enum (by name), `List<T>` and `Map<String, T>` are made from
     the matching JSON. A body that does not fit the type raises `HttpFailureException` (`JP-D10`).
  2. The `headers` of a JSON result is a map from a field name of the record to the name of a response header, whose
     text is that field.
  3. The result `text` is a `String`, `bytes` a `byte[]`, and `none` a `void` method or a null.

- **JP-D10** *(approved; modified by JH-D45)* **The proxy: the declared errors and the errors of the shim.**
  This completes `EH-D4` point 2 and `JP-D3` point 3 for the Java proxy of `JP-D4`:
  1. An error named in `errors` is the generated class `<package of the contract>.<name>Exception`. The shim calls
     its public constructor and gives each declared field the field of the same name of a JSON body (null, or the zero
     of a primitive, when it is absent or the body is not JSON). The generated class has a fixed message, so the shim
     sets as its cause an `HttpFailureException` with the status and the body: the body is the message of the cause.
     A class that cannot be made raises `HttpFailureException`.
  2. The errors of the shim are unchecked and in the package of the shim: `HttpShimUnavailableException` and
     `HttpFailureException` (with `status()` and `body()`) extend `TengriException`. `AuthenticationFailed` is the
     `AuthenticationFailedException` of the core, with the component id.

- **JP-D11** *(approved)* **The trust store has an optional password entry.**
  This completes `JP-D3` point 1. The config entries of a component include `trustStorePassword`, an optional secret text
  (`EO-D15`) that is the password of the `trustStore` file. With no password the shim reads the store with none, as
  before. A store that the password does not open, or that holds no certificate, makes `start` and `reconfigure`
  raise `ConfigInvalid` for `trustStore`, so that a PKCS12 store made with `keytool` is not read as an empty one.

- **JP-D12** *(approved)* **A 401 or 403 on the health request is AuthenticationFailed.**
  This completes `JP-D2` and `JP-D3` point 3. When the `health` request of `start`, `restart` or `reconfigure` gets a
  status of 401 or 403 that the binding does not map to a declared error, it raises `AuthenticationFailed` with the
  component id, as a call does, and not `ComponentFailed`. Any other status that is not the `ok` status stays `ComponentFailed`.

- **JP-D13** *(approved; settles P-C10 questions 1 and 2; modifies JP-D3, EX-D4; modified by JP-D14)* **An HTTP component may require a service.**
  This changes `JP-D3` point 2 (the shim does not start the server) for a component that declares `requires`:
  1. The component file may have a top-level key `requires`, a list of entries `{component: <componentId>, shared: <boolean>}`.
     `component` is the component id of a component that implements `Service` (`EX-D4`); `shared` is optional and true by
     default, and `shared: false` gives the instance its own process (`EX-D4` point 3). A malformed `requires` makes
     the file malformed (`JP-D1`).
  2. On `start`, the shim asks the `ComponentFinder` for the component, starts it and reads `endpoints()`. The value of
     the key `baseUrl` is the base URL of the instance. A `baseUrl` in the config of the instance wins over it.
  3. When neither gives a `baseUrl`, `start` raises `ConfigInvalid` for `baseUrl` and releases the service it
     started. A service that fails to start fails `start` with its error.
  4. The shim stops the service it started when the instance stops (the process shim counts the users, `EX-D4`
     point 3), and `restart` starts it again if it no longer runs. The shim still never starts a server that is not
     a required component.

- **JP-D14** *(approved; modifies JP-D13, JH-D24)* **A requires entry names the Java class of the service.**
  This completes `JP-D13` point 1 and replaces point 3 of `JH-D24`, which assumed a `Service` class in the module of
  the shim. No module has one: the host generates it from `tengri-schemas` (`JH-D15`) into a package of its own.
  1. A `requires` entry has the key `javaInterface`, required for the Java shim (as in `JP-D7`): the fully qualified
     name of the `Service` class of the host, which the shim loads with its own class loader. A class that is not found,
     is not a contract, or has no `@Contract("Service")` makes the file malformed (`JP-D1`).
  2. The shim gets the finder with `tengri.finder(<that class>)` and selects the service with
     `(componentId=<component>)` (`JH-D24` point 3). The `endpoints()` method is called through the contract.

- **JP-D15** *(approved)* **The HTTP shim marshals Optional, enum keys, any and overloads.**
  The shim turns Java values into JSON and back by the declared Java type, so a host and a component that were generated
  with different options (`JH-D26`) can talk (`P-C13` requests 3, 5, 7 and 8):
  1. A component or result of type `Optional<T>` is written as absent when empty, and an absent or null JSON value is read
     as an empty `Optional`. A component of type `T` is null when absent, as before.
  2. A map whose key type is an enum is an object whose keys are the names. A key that the enum does not have is
     `TengriInvalidCallException` on read.
  3. A value of type `any` is the envelope `{type, value}`, written and read with `TengriAny` (`JH-D32`).
  4. A proxy finds the binding of a method by the schema name of its `@ContractMethod` (`JH-D30`), and by the Java name
     when there is none.

- **JP-D16** *(approved)* **The HTTP shim makes an error with a message, a cause and a family.**
  The shim makes the declared error of a status as `EH-D7` says (`P-C13` requests 2 and 9):
  1. It uses the constructor of the error whose last parameter is a `Throwable` (`JH-D28` point 6), and gives it the
     fields read from the body, the message of `EH-D7` point 2 and the `HttpFailureException` with the body as the cause.
  2. An error that extends an error that the method lists is allowed (`ES-D16` point 4): the check that the method
     declares it is made with the exception types of the method, and a subclass passes.
  3. A status whose entry cannot be made is `HttpFailureException`, as before (`JP-D3`).

- **JP-D17** *(approved; modified by EH-D10, JH-D49; revised 2026-12-30)* **The HTTP shim makes a child of a returned instance and asks for capabilities.**
  The shim implements `EH-D8` and `EO-D23` (`P-C13` requests 4 and 6):
  1. For a method whose result has `encoding: handle`, the shim reads the handle, and makes a child instance
     (`EO-D35`) with a proxy for the nested `methods`, in which `{handle}` is the handle. It registers it with
     `parentInstanceId`.
  2. `stop` of the child sends the `release` request when there is one. `restart` and `reconfigure` of it raise
     `NotRestartable`.
  3. When the contract has `instanceCapabilities`, the shim calls the `capabilities` method of the binding after `start`
     (before it returns), `restart` and `reconfigure`, and after the start of a child. A binding that does not map it
     gives no answer.

- **JP-D18** *(approved; modifies JP-D6)* **The folders text follows the rule of every list.**
  This replaces the reading of `JP-D6` (`P-C18`): `folders` is read with `ConfigTexts.decode` (`EO-D43`), so a newline
  in a name is escaped and a backslash is doubled. A line is not trimmed. A path may use a forward slash on every system
  (`C:/data`), which the manual recommends. A single backslash before a character that is not an escape is
  `ConfigInvalid` for `folders`, so a path written the old way fails at once.

- **JP-D19** *(approved; modifies JP-D1, JP-D5)* **The HTTP shim raises a fault and no longer skips a file.**
  This applies `EO-D47` to the HTTP shim and replaces the skips and the ignore with a logged warning (`P-C36`):
  1. A malformed file (`JP-D1`) is a failing candidate when it gives the component id and the contract id, and makes
     `discover` raise `DiscoverFailed` when it gives none. So does a `*.yaml` file with no descriptor.
  2. The second file with one component id (`JP-D1`) is a failing candidate when its contract id differs from the
     winner's. Where it is the same is left to `P-C39` point 1.
  3. A name in `defaults` that is no config entry (`JP-D5` point 1) makes the component a failing candidate, and the
     reason names the name.
  4. A folder or a file that cannot be read is reported to the host and read again at the next scan (`EO-D47` point 3).

- **JP-D20** *(superseded; by EO-D52)* **Two files with one id and one contract id make that ref a failing candidate.** Archived: see archive.md.

## Questions

- **JP-Q1** *(done; by EO-D30)* **A failing capabilities call.**
  When the `capabilities` call fails after `start`, the HTTP shim fails the start with `ComponentFailed`. `restart` and
  `reconfigure` also throw, and the new transport stays on HTTP. `JP-D17` point 3 does not say what a failure does.
  Should start fail, or should the instance run without capability values? Found during `JP-I9` (`P-C13`); `JX-I9`
  has the same choice.

- **JP-Q2** *(done; by ES-D15)* **A record rule that a binding read violates.**
  `Values.fromJson` of the HTTP and process shims wraps a failure of a record constructor in
  `IllegalArgumentException`, so a violated record rule on a value read from a binding does not surface as
  `TengriInvalidCallException`. Which error should the host see? Found during `JH-I32` (`P-C13`); it applies to the
  process shim as well.

- **JP-Q3** *(done; by EH-D9, EX-D14)* **The form of release, and a parameter named handle.**
  The HTTP binding accepts `release` as `{request, ok}` or as a bare request map, and a method parameter named `handle`
  is shadowed inside a child. Both are documented on the manual page but settled by no decision. Should one form of
  `release` be the rule, and should the name `handle` be refused as a parameter? Found during `JP-I10` (`P-C13`).
