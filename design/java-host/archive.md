## JH-D2

- **JH-D2** *(superseded; by JH-D37)* **A DiamondQ multi-module Maven build.**
  The Java artifacts are built as a DiamondQ multi-module Maven reactor: a master parent, a parent and a bom, with a
  module for each part (the core API, the Tengri JAR shim, the embedded shim, the schema generator and the test
  support). The core API does not depend on a shim.

## JH-D9

- **JH-D9** *(superseded; by JH-D37)* **Java artifact ids start with tengri-java.**
  This modifies `JH-D2`. The artifact id of each module of the Java tree (`java/`) is `tengri-java-<rest>`: the core API
  is `tengri-java-core`, and the shims are `tengri-java-shim-jar` and `tengri-java-shim-embedded`. The artifact ids of
  the poms of the reactor and of the modules outside the Java tree do not change.

## JH-D10

- **JH-D10** *(superseded; by JH-D37)* **A module folder is named for its artifact id.**
  This modifies `JH-D2`. The folder of a Maven module has the same name as the artifact id of the module. The modules
  of the Java tree are in `java/`, and the shims are in `java/shims/`: `java/tengri-java-core`,
  `java/shims/tengri-java-shim-jar` and `java/shims/tengri-java-shim-embedded`.

## JH-D29

- **JH-D29** *(superseded; by JH-D43)* **The generated interface and record of the capabilities of an instance.**
  This is the Java side of `ES-D18`, `ES-D21` and `ES-D22` (`P-C13` requests 4 and 7):
  1. A contract with `instanceCapabilities` has the method `capabilities(<Contract>Capabilities described)`. It is a
     `default` method that returns null (an empty `Optional` with `optional`), so a component that has only static values
     implements nothing. It carries `@ContractMethod("capabilities")` (`JH-D30`).
  2. The typed record `<Contract>Capabilities` has `toValues()`, which gives the `{text: CapabilityValue}` of `ES-D13`,
     and the static `fromValues(...)`, the reverse, which raises `TengriInvalidCallException` for a value of the wrong
     type or an enum name that the enum does not have.
  3. A capability of an enum type is a component of that Java enum, and a list of an enum is an unmodifiable
     `List<Enum>`.
  4. The record has a constant map `TYPES` from the name of a capability to its type, which the finder gives the filter
     (`JH-D33`).
