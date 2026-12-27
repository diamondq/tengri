# Host: implementation

*Subsystem `JH` (Host). Design: `design.md`. Implementation item IDs are `JH-I<n>`.*

*Status:* in progress (as of 2026-12-27)

## Items

### JH-I1 The Java build

Summary: JH-I1 Status: done Blocked By: Desc: A DiamondQ multi-module Maven build for Java 21 with a module for each part and the packages under `com.diamondq.tengri`.

- *Covers:* `JH-D1`, `JH-D2`, `JH-D3`, `JH-D8`, `JH-D9`, `JH-D10`
- *Deliverables:*
  - Code: the Maven reactor (a master parent, a parent and a bom) with a module for the core API, the Tengri JAR shim, the embedded shim, the schema generator and the test support, made with the `dq-maven-scaffold` skill; Java 21 as the release level; the packages under `com.diamondq.tengri`
  - Unit tests: a check that the core API module has no dependency on a shim module (`jh_d2_*`)
  - Manual: none: the build is described in `CLAUDE.md`
- *Done when:*
  - the reactor builds and its tests pass on Java 21, and the build fails if the core API depends on a shim module
- *Builds On:* `P-C4`
- *Evidence:* the root `pom.xml` and the modules `tengri-masterparent`, `tengri-parent`, `tengri-bom`, `tengri-java-core`, `tengri-java-shim-jar`, `tengri-java-shim-embedded`, `tengri-java-schema-generator` and `tengri-java-test-support`; `./mvnw.cmd -q install` ran with no error on the Java 21 toolchain, the compiled classes are Java 21 (class file version 65), and `CoreApiDependencyTest` in `java/tengri-java-core/src/test/java/com/diamondq/tengri/CoreApiDependencyTest.java` (`jh_d2_*`, 3 tests) passed; the build is described in `CLAUDE.md`
- *Known gaps:*
  - the modules hold only `package-info.java` files until the items that fill them [accepted: this item is the build, and `JH-I2` and `JT-I1` write the code]

### JH-I2 The Java host API

Summary: JH-I2 Status: blocked Blocked By: P-C2, P-C3 Desc: The builder that makes a Tengri object, the `TengriProvider` that it gives for a plugin interface, and tengri's own unchecked errors, with no choice of module system.

- *Covers:* `JH-D4`, `JH-D5`, `JH-D6`, `JH-D7`
- *Deliverables:*
  - Code: in the core API module, the builder, the Tengri object that holds no global state, the `TengriProvider` and its `select(criteria)`, and the `RuntimeException` family for an invalid call and an unknown method; no use of `ServiceLoader` or a scan of the class path in the host part
  - Unit tests: a provider is got from a Tengri object made by a builder, two Tengri objects do not share state, an invalid call and an unknown method raise an unchecked error at once, and the host part names no module system (`jh_d4_*`, `jh_d5_*`, `jh_d6_*`, `jh_d7_*`)
  - Manual: none: the guide for a Java plugin author is made with the shims
- *Done when:*
  - a host builds a Tengri object and asks it for the provider of an interface, with a fake shim that supplies the plugin
- *Implementation Item Dependencies:* `JH-I1`
- *Builds On:* `P-C4`
- *Evidence:*

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `JH-D1` | `JH-I1` | none |
| `JH-D2` | `JH-I1` | `jh_d2_*` |
| `JH-D3` | `JH-I1` | none |
| `JH-D8` | `JH-I1` | none |
| `JH-D9` | `JH-I1` | none |
| `JH-D10` | `JH-I1` | none |
| `JH-D4` | `JH-I2` | `jh_d4_*` |
| `JH-D5` | `JH-I2` | `jh_d5_*` |
| `JH-D6` | `JH-I2` | `jh_d6_*` |
| `JH-D7` | `JH-I2` | `jh_d7_*` |
