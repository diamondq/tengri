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
