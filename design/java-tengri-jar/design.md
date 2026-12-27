# Tengri JAR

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

## Questions
