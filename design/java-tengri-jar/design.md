# Tengri JAR Shim

The shim for components that are JAR files in a folder, with specific `MANIFEST.MF` headers that hold what is needed to
load a component dynamically, and the details of implementing a component as such a JAR. It is always available and can load
further shims, so that more shims can be installed.

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JT-D1** *(approved; settles P-C4 question 5)* **A JAR may define several component implementations in its manifest.**
  A component JAR may define more than one component implementation: several implementations of one contract, several
  implementations of different contracts, or both. For now all that the shim needs is in the `MANIFEST.MF`,
  including the capabilities, and not in a resource.
- **JT-D3** *(approved; modified by JT-D4, JT-D7, JT-D10)* **The manifest headers of a component JAR.**
  A component JAR lists its component implementations in one main-section header `Tengri-Components`, a comma-separated list of
  component ids (letters, digits, `.`, `_` and `-`). For each id `<id>`, the main section holds the headers
  `Tengri-Component-<id>-Interface` (the fully qualified name of the contract), `Tengri-Component-<id>-Class` (the
  entry class, which implements that contract and has a public constructor without parameters, that the shim calls to
  make an instance) and, optionally, `Tengri-Component-<id>-Capabilities` (a comma-separated list of `name=value`, where a
  value is `true` or `false`, an integer or text, as in the capabilities of a descriptor `ES-D5`; none when absent).
  Because a manifest line is wrapped at 72 bytes, the standard continuation applies. A JAR with no `Tengri-Components`
  header holds no component and is skipped. A component whose header is missing or malformed (a missing `Interface` or
  `Class`, an unknown class, a class that does not implement the contract, a malformed capability) is skipped with a
  logged warning and does not stop the other components of the JAR or of the folder. Each JAR gets its own class loader
  whose parent is the class loader of the shim, so the contract classes are shared with the host.
- **JT-D4** *(approved; modifies JT-D3; modified by JT-D9, JT-D10, JT-D11, JT-D12)* **The component id, its contract id and its config entries.**
  This adds to the headers of `JT-D3` (`P-C6`):
  1. The `componentId` of a `ComponentRef` (`EO-D14`) is the `<id>` of the manifest. When two JARs list the same `<id>`, the
     first JAR by file name wins and the other is skipped with a logged warning.
  2. `Tengri-Component-<id>-ContractId` is required: the id of the YAML contract that the component implements (`ES-D6`),
     which is the `contractId` of its `ComponentRef`. `Tengri-Component-<id>-Interface` stays the fully qualified name of the
     Java interface. A component with no `InterfaceId` is skipped with a logged warning, like any malformed header.
  3. `Tengri-Component-<id>-Config` is optional: a comma-separated list of the names of the config entries of the component
     (`EO-D15` point 4). For each name `<n>`, the headers `Tengri-Component-<id>-Config-<n>-Kind` (required: `flag`,
     `number`, `text` or `texts`), `-Description` (required), `-Required` and `-Secret` (`true` or `false`; `false`
     when absent) and `-Default` (text; no default when absent) describe the entry. A malformed entry skips the
     component with a logged warning. With no `Config` header the component has no entries.
- **JT-D5** *(approved; modified by JT-D13)* **Auto start.**
  A component whose manifest has `Tengri-Component-<id>-AutoStart` with the value `true` is started by the shim when
  `configShim` succeeds (`P-C6`):
  1. The shim starts one instance of it with an empty config, so the defaults of its config entries must be enough.
  2. The instance is in `running()` (`EO-D14` point 5), though no `start` call made it.
  3. If it does not start, the shim logs a warning, the component stays discoverable and `configShim` still succeeds.
  4. Any other value, or no header, means no auto start. It happens only at `configShim`, never for a JAR that a later
     `discover` finds.
- **JT-D6** *(approved; modified by JT-D7)* **The Tengri JAR shim implements the shim contract.**
  The shim implements `Shim` (`EO-D14`, `EO-D15`) and the Java shim contract (`JH-D17`) in place of
  `TengriComponentSource` (`P-C6`):
  1. `describeShim` returns one entry, `folder` (text, required, no default, not secret): the folder whose `*.jar`
     files, and not those of its sub-folders, are scanned. `configShim` raises `ConfigInvalid` for `folder` when it is
     absent or is not a folder. A later `configShim` replaces the folder for later scans and starts, starts no
     auto-start instance again and leaves the running instances as they are.
  2. `discover` scans the folder. Its seed stands for the JAR files seen (names and modification times): a call with
     the seed of an earlier result returns the new or changed components and the gone ones, and any other seed gives a
     full result.
  3. `start` makes a new instance with a new object of the entry class each time. The class loader of a JAR (`JT-D3`)
     is opened with the first instance of one of its components and closed with the last (`EO-D14` point 6). `restart`
     makes a new object with the same instance id and config.
  4. `describe` gives the capability values and the config entries of the manifest (`JT-D3`, `JT-D4`). How an instance receives its config, and so `reconfigure`, are in `JT-Q1`.
- **JT-D7** *(approved; modifies JT-D3, JT-D6; modified by JH-D42, JT-D10; settles JT-Q1)* **The entry class has a constructor that takes the config.**
  This replaces the public constructor without parameters of `JT-D3` (`P-C6`):
  1. The entry class (`Tengri-Component-<id>-Class`) must have a public constructor with one parameter, a `ComponentConfig`.
     A constructor without parameters is not used and is never called. A class with no such constructor is skipped
     with a logged warning, like any malformed header.
  2. `start` calls the constructor with the config of the call. When no config is given, as for an auto start
     (`JT-D5`), it is called with an empty `ComponentConfig`, so the defaults of the entries must be enough.
  3. `restart` makes a new object with the config that the instance had. `reconfigure` makes a new object with the
     new config, under the same instance id; if the constructor fails the shim raises `ComponentFailed` and the instance
     keeps its old object and config (`EO-D14` point 4).

- **JT-D8** *(approved; modified by JH-D43, JH-D49; revised 2026-12-30)* **The JAR shim wraps a component that returns instances and asks for capabilities.**
  The Tengri JAR shim implements `EO-D23`, `EO-D35` and `EO-D26` for a component of a JAR (`P-C13` requests 4 and 6):
  1. For a contract that carries `@ReturnsInstance` (`JH-D31`), it puts the proxy of the core API around the instance that it made. Another contract gets the real object, as before.
  2. When a marked method returns an object that the host knows (`Tengri.instanceOf`), it returns that instance
     (`EO-D26`). Otherwise it registers the object as a child (`EO-D35`) and gives the caller its wrapped object. When the
     child stops, the shim closes its object if it is `AutoCloseable`.
  3. When the contract has `instanceCapabilities`, the shim calls `capabilities(described)` on the instance after
     `start` (before it returns), `restart` and `reconfigure`, and after the start of a child.

- **JT-D10** *(approved; modifies JT-D3, JT-D4, JT-D7)* **A broken component is a failing candidate, and the shim sorts its components.**
  This replaces the skips with a logged warning of `JT-D3`, `JT-D4` and `JT-D7` (`P-C23`, `EO-D38`):
  1. A broken component whose manifest gives its component id and its contract id is still listed by `discover`, and
     `describe` and `start` of it raise `ComponentFailed` with the cause, which names the JAR, the component and what is
     wrong. Broken means an unknown class, a class that does not implement the contract, no constructor that takes the
     config, a malformed header or capability, a contract class that the JAR defines in its own loader (`JH-D55`), or the
     JAR that loses a duplicate component id.
  2. A malformed list of component ids, or a missing `ContractId`, leaves no component: `discover` raises
     `DiscoverFailed` (`ES-D37`), which names the JAR.
  3. A JAR that cannot be read is reported to the host (`JH-D54`) and read again at the next scan. Nothing raises, because
     it may be being copied.
  4. `discover` lists the components by JAR file name, then by component id (`EO-D39` point 1).

- **JT-D11** *(approved; modifies JT-D4; modified by JT-D14)* **The manifest declares a dependency as a config entry.**
  This adds to `JT-D4` point 3 (`P-C23`, `ES-D37`, `EO-D42`):
  1. The header `Tengri-Component-<id>-Config-<n>-Kind` may be `instance`. The entry then has `-ContractId` (required,
     `ES-D36`) and `-Interface`, the fully qualified name of the Java contract class, because the host has only the
     id and the finder needs the class (as `JP-D14` has for `requires`). It may have `-Filter` and `-Shared` (`true`
     or `false`; `true` when absent).
  2. An `-Interface` that is not found, is not a contract, or does not carry the `@Contract` of the `-ContractId`, is a
     fault of the component (`JT-D10` point 1).

- **JT-D9** *(approved; modifies JT-D4; modified by JT-D13)* **A config entry of kind instance has a ContractId header.**
  This completes `JT-D4` point 3 for the `instance` kind of `ES-D36` (`P-C34`):
  1. `Tengri-Component-<id>-Config-<n>-ContractId` is the id of the contract of the instance that the entry takes. It is
     required when the `-Kind` is `instance`, and it becomes the `contractId` of the `ConfigEntryDescription`.
  2. For any other kind it is ignored. An `instance` entry without it is malformed, so the component is skipped with a
     logged warning, as `JT-D4` point 3 says of a malformed entry.

- **JT-D12** *(approved; modifies JT-D4)* **The manifest accepts the decimal kind.**
  This completes `JT-D4` point 3 (`P-C18`): the `-Kind` header of a config entry may be `decimal` as well (`ES-D38`),
  and the shim reads it with the generated `fromName` (`JH-D45`). A `-Default` of a `texts` entry is one text in the
  encoding of `EO-D43`.

- **JT-D13** *(approved; modifies JT-D5, JT-D9)* **A fault of a JAR component is raised, and an auto start that fails is a fault.**
  This finishes the review of `P-C36` for the Tengri JAR shim, after `JT-D10`:
  1. A config entry of kind `instance` with no `-ContractId` header (`JT-D9` point 2) makes the component a failing
     candidate, as a malformed header does in `JT-D10` point 1. It is not skipped with a logged warning.
  2. A component with `AutoStart` that does not start with an empty config has a fault, as `JE-D8` point 1 says of an
     embedded component: its constructor throws or its config is invalid, which `JT-D5` point 1 forbids. It stays
     listed, `configShim` still succeeds, and `describe` and `start` of it raise `ComponentFailed` with the cause.
     This replaces `JT-D5` point 3.
  3. A failure that the shim can tell apart as an I/O failure is transient: it warns and the next start tries again.

- **JT-D14** *(approved; modifies JT-D11)* **An instance entry must have an Interface header.**
  This settles point 6 of `P-C39`:
  1. `-Interface` is required next to `-ContractId` for a config entry of kind `instance`, because the host has only
     the contract id and the finder needs the class (`JT-D11` point 1).
  2. An `instance` entry without `-Interface` is a malformed header: the component is a failing candidate (`JT-D10`
     point 1), as for a missing `-ContractId` (`JT-D13` point 1).

## Questions

- **JT-Q2** *(deferred)* **The version of a contract in the manifest.**
  Deferred until `ES-Q1` (versioning of contract libraries) is taken up again; it would be blocked by it, but the tool
  does not allow a deferred blocker (`dq-design` `blocked-by-deferred`). A JAR built against one version of a contract runs against the version on the host class path, which wins because
  the loading is parent first (`JH-D55`), and a mismatch is a `LinkageError` at call time. The manifest could carry
  the version that the JAR was built against, and the shim could check it when it loads the component. No version
  of a contract exists to carry while `ES-Q1` (versioning of contract libraries) is deferred, so there is no answer to
  recommend yet (`P-C23`).

- **JT-Q1** *(done; by JT-D7)* **How an instance receives its config.**
  A component class has a public constructor without parameters (`JT-D3`), and its contract is the component author's own,
  so the shim has no method to give it the settings of a `ComponentConfig` (`start`, `reconfigure`, `JT-D5`). The options:
  1. A Java interface in `tengri-java-core` (for example `ConfigurableComponent` with `configure(ComponentConfig)`) that the
     entry class may implement: the shim calls it after the constructor and on `reconfigure`, and a class that does not
     implement it accepts no config, so `reconfigure` of it fails with `ComponentFailed`.
  2. A second constructor that takes the `ComponentConfig`, and `reconfigure` makes a new object.
  3. A static factory method named in a manifest header.
