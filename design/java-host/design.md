# Host

*Depends on:* nothing.
*Used by:* nothing.

## Decisions

- **JH-D1** *(approved; settles P-C4 question 1)* **Java 21 or later, virtual threads allowed.**
  The minimum Java version of tengri is 21. The concurrency of plugin calls may use virtual threads.

- **JH-D2** *(approved; settles P-C4 question 2)* **A DiamondQ multi-module Maven build.**
  The Java artifacts are built as a DiamondQ multi-module Maven reactor: a master parent, a parent and a bom, with a
  module for each part (the core API, the Tengri JAR shim, the embedded shim, the schema generator and the test
  support). The core API does not depend on a shim.

- **JH-D3** *(approved; settles P-C4 question 7)* **Packages are under com.diamondq.tengri.**
  The Java packages and modules of tengri are named `com.diamondq.tengri.*`.

- **JH-D4** *(approved; settles P-C4 question 3)* **The host does not choose a module system.**
  The Java host part is as agnostic as possible about how plugins are packaged and loaded. Whether a plugin uses the
  Java module system, OSGi or the plain class path, and what class-loader isolation it gets, is decided by each shim.

- **JH-D5** *(approved; settles P-C4 question 4)* **Discovery is provided by the shims.**
  The rule of medialy that forbids `ServiceLoader` and a scan of the class path does not apply to tengri. How plugins
  are found is decided by each shim (`P-C2` requirement 6).

- **JH-D6** *(approved; settles P-C4 question 4)* **A Java host builds a Tengri object.**
  A Java host builds an object with a builder and passes it around, and gets a `TengriProvider` for a plugin interface
  from that object. There is no global state.

- **JH-D7** *(approved; settles P-C4 question 6)* **Tengri's own errors are unchecked in Java.**
  An error that tengri itself raises (an invalid call, an unknown method) is a `RuntimeException`. Whether the errors
  that an interface declares are checked is set by the schema (`P-C3`), and Java honours it.

## Questions
