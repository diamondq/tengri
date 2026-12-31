# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## State of the repository

`tengri` is at its start. It holds the Apache 2.0 `LICENSE`, the design in `design/`, a Maven build for Java (`JH-I1`) with the API and the implementation, the schema generator, the Tengri JAR, embedded, HTTP and process shims and the `tengri-schemas` schema module, and a local `.venv/` for `dq-design`. There is no lint setup yet.

## Java build

- The build is a DiamondQ multi-module Maven reactor (`JH-D2`), made on the layout of `medialy`: `pom.xml` (the root), `tengri-masterparent`, `tengri-parent`, `tengri-bom`, and the modules `tengri-java-api` in `java/tengri-java-api` (the API, which depends on no shim and not on the implementation, `JH-D37`), `tengri-java-impl` in `java/tengri-java-impl` (the implementation and the tests that run on it), `tengri-java-shim-jar` in `java/shims/tengri-java-shim-jar` (the Tengri JAR shim), `tengri-java-shim-embedded` in `java/shims/tengri-java-shim-embedded` (the embedded shim), `tengri-java-shim-http` in `java/shims/tengri-java-shim-http` (the HTTP shim, `JP-`), `tengri-java-shim-process` in `java/shims/tengri-java-shim-process` (the process shim, `JX-`), `tengri-java-schema-generator` in `java/tengri-java-schema-generator`, `tengri-java-test-support` in `java/tengri-java-test-support` (with the helper `ComponentJars` that builds a component JAR at test time), `tengri-java-integration-test` in `java/tengri-java-integration-test` (the tests that use more than one shim, `JH-D56`), and `tengri-schemas` at the root (`JH-D15`; not part of the Java tree, with no code: it holds the contract schemas that tengri itself defines, the shim contract (`Shim`), the `ConfigSource` contract (`ES-D14`), the `Service` contract and the types-only `Common` contract that `Shim` and `ConfigSource` import (`JH-D46`), as YAML in `src/main/resources/schemas`, in the folders of their ids (`com/diamondq/tengri/shim/Shim.yaml`), which the schema generator's tests read from the class path; the `ComponentFinder` is a host API and has no schema, `EO-D16`). The group is `com.diamondq.tengri` (`com.diamondq.tengri.java` for the API and the implementation and `com.diamondq.tengri.java.shims` for the shims, `JH-D8`; the artifact ids of the Java tree start with `tengri-java-`, `JH-D9`), the version `${revision}` (`EO-D22`: set once in the root POM to `1.0.0-SNAPSHOT`, which is the parent of `tengri-masterparent`; a release builds with `-Drevision=1.0.0`; `tengri-schemas` also attaches the schema YAML as the `schemas` zip; the root POM declares the Nexus `distributionManagement`, `JH-D23`), and the packages are under `com.diamondq.tengri` (`JH-D3`).
- Java 21 is the minimum (`JH-D1`). The build needs a Maven toolchain for JDK 21 in `~/.m2/toolchains.xml` (here `C:/Users/me/.jdks/corretto-21.0.13`), and the shared `com.diamondq:master-parent` 7.0.59, which is resolved from a repository and not from a sibling checkout.
- Build and test everything with `./mvnw.cmd -q install` (or `./mvnw -q install` in a POSIX shell) from the repository root. A module is built by the profiles of `maven-profile-activator` from the marker files in its `profiles/` folder: `type-java-21` and, for a module with tests, `junit5`. A module that is only an aggregator has `type-pom`.
- The test `ApiDependencyTest` in `java/tengri-java-api` (`jh_d37_*`) fails if the API module declares a dependency on a shim or on the implementation, or has one on its class path.

## Environment

- Python dependencies are in `requirements.txt` and are installed into `.venv/` (git-ignored). On this machine the executable is `python`, not `python3`.
- Create or refresh the environment from the repository root:
  - `python -m venv .venv`
  - `.venv\Scripts\python.exe -m pip install -r requirements.txt`
- The only requirement is `dq-design`, pinned to a release tag of its GitHub repository (`git+https://github.com/diamondq/dq-design.git@v0.3.15`), not to PyPI. To upgrade, change the tag in `requirements.txt` to the newest `v*` tag of that repository.
- `dq-design` installs a `dq-design` command into `.venv\Scripts`. It manages a project's design-docs tree (decisions, questions, research, implementation items) and is configured per project by a `dq-design.toml` file. This repository's is `dq-design.toml`, and its design docs are in `design/`.

<!-- dq-design:begin -->
## Design (dq-design)

This project keeps its design with dq-design. Use the `dq-design` skill for every design query and rule: run `dq-design skill` to load it, `dq-design ready --next --ai` for what to do next, and `dq-design build --strict` before every commit. `design/README.md` names the layers and subsystems.

Rules that belong to this project alone (which installation of dq-design to run, where a map of old ids is) go outside the markers of this section.
<!-- dq-design:end -->
