# Tengri JAR Shim

The shim for plugins that are JAR files in a folder, with specific `MANIFEST.MF` headers that hold what is needed to
load a plugin dynamically, and the details of implementing a plugin as such a JAR. It is always available and can load
further shims, so that more shims can be installed.

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JT-D1** *(approved; settles P-C4 question 5)* **A JAR may define several plugin implementations in its manifest.**
  A plugin JAR may define more than one plugin implementation: several implementations of one plugin interface, several
  implementations of different plugin interfaces, or both. For now all that the shim needs is in the `MANIFEST.MF`,
  including the capabilities, and not in a resource.
- **JT-D3** *(approved; modified by JT-D4, JT-D7)* **The manifest headers of a plugin JAR.**
  A plugin JAR lists its plugin implementations in one main-section header `Tengri-Plugins`, a comma-separated list of
  plugin ids (letters, digits, `.`, `_` and `-`). For each id `<id>`, the main section holds the headers
  `Tengri-Plugin-<id>-Interface` (the fully qualified name of the plugin interface), `Tengri-Plugin-<id>-Class` (the
  entry class, which implements that interface and has a public constructor without parameters, that the shim calls to
  make an instance) and, optionally, `Tengri-Plugin-<id>-Capabilities` (a comma-separated list of `name=value`, where a
  value is `true` or `false`, an integer or text, as in the capabilities of a descriptor `ES-D5`; none when absent).
  Because a manifest line is wrapped at 72 bytes, the standard continuation applies. A JAR with no `Tengri-Plugins`
  header holds no plugin and is skipped. A plugin whose header is missing or malformed (a missing `Interface` or
  `Class`, an unknown class, a class that does not implement the interface, a malformed capability) is skipped with a
  logged warning and does not stop the other plugins of the JAR or of the folder. Each JAR gets its own class loader
  whose parent is the class loader of the shim, so the plugin interface classes are shared with the host.
- **JT-D4** *(approved; modifies JT-D3)* **The plugin id, its interface id and its config entries.**
  This adds to the headers of `JT-D3` (`P-C6`):
  1. The `pluginId` of a `PluginRef` (`EO-D14`) is the `<id>` of the manifest. When two JARs list the same `<id>`, the
     first JAR by file name wins and the other is skipped with a logged warning.
  2. `Tengri-Plugin-<id>-InterfaceId` is required: the id of the YAML interface that the plugin implements (`ES-D6`),
     which is the `interfaceId` of its `PluginRef`. `Tengri-Plugin-<id>-Interface` stays the fully qualified name of the
     Java interface. A plugin with no `InterfaceId` is skipped with a logged warning, like any malformed header.
  3. `Tengri-Plugin-<id>-Config` is optional: a comma-separated list of the names of the config entries of the plugin
     (`EO-D15` point 4). For each name `<n>`, the headers `Tengri-Plugin-<id>-Config-<n>-Kind` (required: `flag`,
     `number`, `text` or `texts`), `-Description` (required), `-Required` and `-Secret` (`true` or `false`; `false`
     when absent) and `-Default` (text; no default when absent) describe the entry. A malformed entry skips the
     plugin with a logged warning. With no `Config` header the plugin has no entries.
- **JT-D5** *(approved)* **Auto start.**
  A plugin whose manifest has `Tengri-Plugin-<id>-AutoStart` with the value `true` is started by the shim when
  `configShim` succeeds (`P-C6`):
  1. The shim starts one instance of it with an empty config, so the defaults of its config entries must be enough.
  2. The instance is in `running()` (`EO-D14` point 5), though no `start` call made it.
  3. If it does not start, the shim logs a warning, the plugin stays discoverable and `configShim` still succeeds.
  4. Any other value, or no header, means no auto start. It happens only at `configShim`, never for a JAR that a later
     `discover` finds.
- **JT-D6** *(approved; modified by JT-D7)* **The Tengri JAR shim implements the plugin shim interface.**
  The shim implements `PluginShim` (`EO-D14`, `EO-D15`) and the Java shim interface (`JH-D17`) in place of
  `TengriPluginSource` (`P-C6`):
  1. `describeShim` returns one entry, `folder` (text, required, no default, not secret): the folder whose `*.jar`
     files, and not those of its sub-folders, are scanned. `configShim` raises `ConfigInvalid` for `folder` when it is
     absent or is not a folder. A later `configShim` replaces the folder for later scans and starts, starts no
     auto-start instance again and leaves the running instances as they are.
  2. `discover` scans the folder. Its seed stands for the JAR files seen (names and modification times): a call with
     the seed of an earlier result returns the new or changed plugins and the gone ones, and any other seed gives a
     full result.
  3. `start` makes a new instance with a new object of the entry class each time. The class loader of a JAR (`JT-D3`)
     is opened with the first instance of one of its plugins and closed with the last (`EO-D14` point 6). `restart`
     makes a new object with the same instance id and config.
  4. `describe` gives the capability values and the config entries of the manifest (`JT-D3`, `JT-D4`). How a plugin
     object receives its config, and so `reconfigure`, are in `JT-Q1`.
- **JT-D7** *(approved; modifies JT-D3, JT-D6; modified by JH-D42; settles JT-Q1)* **The entry class has a constructor that takes the config.**
  This replaces the public constructor without parameters of `JT-D3` (`P-C6`):
  1. The entry class (`Tengri-Plugin-<id>-Class`) must have a public constructor with one parameter, a `PluginConfig`.
     A constructor without parameters is not used and is never called. A class with no such constructor is skipped
     with a logged warning, like any malformed header.
  2. `start` calls the constructor with the config of the call. When no config is given, as for an auto start
     (`JT-D5`), it is called with an empty `PluginConfig`, so the defaults of the entries must be enough.
  3. `restart` makes a new object with the config that the instance had. `reconfigure` makes a new object with the
     new config, under the same instance id; if the constructor fails the shim raises `PluginFailed` and the instance
     keeps its old object and config (`EO-D14` point 4).

- **JT-D8** *(approved)* **The JAR shim wraps a plugin that returns plugins and asks for capabilities.**
  The Tengri JAR shim implements `EO-D23`, `EO-D25` and `EO-D26` for a plugin of a JAR (`P-C13` requests 4 and 6):
  1. For an interface that carries `@TengriReturnsPlugin` (`JH-D31`), it puts the proxy of the core API around the plugin
     object that it made. Another interface gets the real object, as before.
  2. When a marked method returns an object that the host knows (`Tengri.instanceOf`), it returns that instance
     (`EO-D26`). Otherwise it registers the object as a child (`EO-D25`) and gives the caller its wrapped object. When the
     child stops, the shim closes its object if it is `AutoCloseable`.
  3. When the interface has `instanceCapabilities`, the shim calls `capabilities(described)` on the plugin object after
     `start` (before it returns), `restart` and `reconfigure`, and after the start of a child.

## Questions

- **JT-Q1** *(done; by JT-D7)* **How a plugin object receives its config.**
  A plugin class has a public constructor without parameters (`JT-D3`), and its interface is the plugin author's own,
  so the shim has no method to give it the settings of a `PluginConfig` (`start`, `reconfigure`, `JT-D5`). The options:
  1. A Java interface in `tengri-java-core` (for example `ConfigurablePlugin` with `configure(PluginConfig)`) that the
     entry class may implement: the shim calls it after the constructor and on `reconfigure`, and a class that does not
     implement it accepts no config, so `reconfigure` of it fails with `PluginFailed`.
  2. A second constructor that takes the `PluginConfig`, and `reconfigure` makes a new object.
  3. A static factory method named in a manifest header.
