## EO-D25

- **EO-D25** *(superseded; by EO-D35)* **A component that a method returns is a child instance.**
  A method whose result is a component (`ES-D20`) makes an instance of its own (`P-C13` request 6):
  1. The instance is ordinary: it has its own `instanceId`, and `stop` works on it. Its `ComponentRef` has the component id
     `<parentComponentId>/<method>`, with the schema name of the method, and the contract of its parent.
  2. `InstanceRef` has an optional `parentInstanceId`, the instance that made it.
  3. Its capability values start as the current values of its parent, except `componentId`. With `instanceCapabilities`
     (`ES-D18`), the shim calls `capabilities(described)` on it with those values, and the answer replaces them.
  4. The caller owns it. The caller stops it, or it ends with its parent: the stop of a parent stops its children
     first, and closing the host stops everything. A call on a stopped instance raises the error of the language for an
     instance that is gone.
  5. It is private: `running()` lists it with `parentInstanceId` set, but `find` and `acquire` skip it.
  6. `restart` and `reconfigure` of it raise `NotRestartable`, a declared error of the shim contract, because
     the shim cannot rebuild it from a config.
  7. A binding that does not map the method makes it unavailable, which is the invalid-call error.

## EO-D27

- **EO-D27** *(superseded; by EO-D45)* **NotRestartable is a checked error.**
  The declared error `NotRestartable` of the shim contract is checked, as `ES-D4` lets each
  declared error say. Whether a declared error is checked stays the choice of its schema, with no general rule.

## EO-D28

- **EO-D28** *(superseded; by EO-D35)* **A restart or a reconfigure stops the children of the instance.**
  When `restart` or `reconfigure` of an instance succeeds, the shim stops the children of that instance first, the
  deepest first, as the stop of an instance does (`EO-D25` point 4), before the new object serves a call. A call on a
  stopped child raises the error of the language for an instance that is gone, and the caller makes a new child by
  calling the method again. A `restart` or `reconfigure` that fails leaves the old object, its config and its children
  as they were (`EO-D14` point 4). A child is not restarted or reconfigured itself (`EO-D25` point 6).

## EO-D31

- **EO-D31** *(superseded; by EO-D35)* **The release of a child goes to the transport that issued its handle.**
  When a successful `restart` or `reconfigure` stops the children of an instance (`EO-D28`), the `release` request of
  each child goes to the transport that issued its handle, which is the old transport of the parent, also when
  `reconfigure` changes its address. The old transport closes after the children are stopped. A failed `restart` or
  `reconfigure` stops no child (`EO-D28`, `EO-D30` point 2). (`P-C16`, the answer to the question on `JP-I11`.)
