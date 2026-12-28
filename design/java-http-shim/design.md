# HTTP Shim

The Java shim for plugins that are servers reached over HTTP(S). It reads the plugin files of its folders, and calls
the server by the binding of each plugin (`EH-`).

*Depends on:* HTTP Binding.
*Used by:* nothing.

## Decisions

- **JP-D1** *(approved; settles P-C7 question 1)* **The shim is configured with a list of folders.**
  The shim implements the plugin shim interface (`EO-D14`, `EO-D15`). Its config has one entry, `folders`, of kind
  `texts` and required, the folders to read. `describeShim` returns it, and `configShim` raises `ConfigInvalid` for
  `folders` when it is empty or when an item is not a folder. `discover` reads the `*.yaml` files in each folder, not
  its sub-folders, and each valid file is one plugin (`EH-D1`). A file that is malformed is skipped with a logged
  warning. The plugin id is unique across the folders: when two files have the same id, the first by the order of
  `folders` and then by file name wins, and the other is skipped with a logged warning. The seed of `discover` stands
  for the files seen (their names and modification times), so a changed, added or removed file, and a folder added or
  removed by a later `configShim`, appear in `plugins` and `removed`.

- **JP-D2** *(approved; settles P-C7 questions 2 and 4)* **The base URL and the credentials are config entries of the instance.**
  `describe` returns the config entries of a plugin: `baseUrl` (text, required), the entries that its binding names
  with `{config.name}` (secret when they hold a credential, `EO-D15`), and the settings of the transport (`JP-D3`).
  They are given to `start`, changed by `reconfigure`, and never kept in the plugin file. A plugin file may give a
  default for an entry, such as a default `baseUrl`. `start` makes the `health` request of the binding (`EH-D4`) and fails when
  it does not get the `ok` status. When the binding has no `health`, `start` only checks that it can connect to the
  base URL, and any HTTP status counts as reachable. One file and one `baseUrl` make one instance, so two servers of
  one type are two instances with their own capability values (`EO-D17`).

- **JP-D3** *(approved)* **Security, lifecycle, errors and types of the HTTP shim.**
  1. The shim owns the security of its transport (`EO-D12`). The config entries of a plugin include `trustStore`
     (optional) for TLS and `timeoutSeconds` (a number, 30 by default). A binding sends a credential in a header with
     `{config.name}`, so that bearer, a named header and basic are all written in the binding.
  2. The shim does not own the server. `stop` drops the instance and does not touch the server, `restart` makes the
     `start` check again and keeps the instance id and the config (`EO-D14`), and `running()` lists the instances
     started by this shim. The shim never starts or stops the server process.
  3. A connection failure or a timeout raises `HttpShimUnavailable`. A status of 401 or 403 that the binding does not
     map to a declared error raises `AuthenticationFailed`, the failure that `EO-D12` requires. Any other status that
     the binding does not map raises `HttpFailure` with the status and the body as text. These are errors of the shim,
     not of the interface.
  4. A `bytes` parameter or result is a body (`EH-D3`). A file reference (`ES-D8`) is a path of the host and does not
     cross HTTP: the shim reads the file and sends it as `bytes`, or raises `InvalidCall` (`ES-D4`) for a path it
     cannot read. A response is read whole, because there is no streaming (`ES-D9`).

- **JP-D4** *(approved)* **The module, the proxy, the adapter and the tests.**
  1. The shim is the module `tengri-java-shim-http` (`com.diamondq.tengri.java.shims`, `JH-D8`), with the class
     `com.diamondq.tengri.shim.http.HttpPluginShim`, a `JavaPluginShim` (`JH-D17`) with a public constructor without
     parameters, as `JH-D19` needs. It uses the JDK `java.net.http.HttpClient`.
  2. `resolve` returns a `java.lang.reflect.Proxy` that implements the Java interface of the plugin. A call is a
     request made by the binding (`EH-D3`), and the response is the result or the error.
  3. A binding that cannot describe a server names, in its file, an adapter class (`adapter: <class>`) that implements
     the interface and is made in place of the proxy. It is a normal class on the class path of the host, with the
     config of the instance.
  4. The tests start a mock HTTP server in the test (the JDK `com.sun.net.httpserver.HttpServer`), which checks the
     path, query, headers and body of each request and returns the response that the test sets. No real server is
     needed.

- **JP-D5** *(approved)* **The config entries of a plugin: defaults, secrets and kinds.**
  This completes `JP-D2` and `JP-D3`. The entries that `describe` returns are these:
  1. The plugin file may have a top-level key `defaults`, a map from the name of an entry to its default, a text, a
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

- **JP-D6** *(proposed)* **The folders text is one folder on each line.**
  This completes `JP-D1`. The schema gives a config value of kind `texts` as one text and leaves the way a
  shim reads the list to the shim. The `folders` text is read as one folder on each line: a line is trimmed, a blank
  line is ignored, and a line is not split at a path separator, because a folder name may hold any other character.
  The text with no folder left is empty, which `JP-D1` makes `ConfigInvalid` for `folders`.

## Questions
