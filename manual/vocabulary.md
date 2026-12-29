<!-- covers: EO-D32, JH-I57 -->
# The vocabulary of tengri

This page names the core words of tengri. They replace an older vocabulary (`P-C27`), so the old names are shown in the
last column for anyone who meets them in an old commit, a branch or a pull request.

## The concepts

| Concept | Name | Was |
|---|---|---|
| A piece of functionality that implements one contract | **component** | plugin |
| What a component implements, written in a schema | **contract** | interface, plugin interface |
| The id and the description of a component | `ComponentRef`, `ComponentDescription`, `componentId`, `contractId` | `PluginRef`, `PluginDescription`, `pluginId`, `interfaceId` |
| What manages the life cycle of components | **shim** (`Shim`) | plugin shim (`PluginShim`) |
| The object that a caller invokes, which implements the contract | **instance** | the plugin object |
| The complete reference to one started component | `InstanceRef` | `PluginInstance` |
| An `InstanceRef` together with its instance | `InstanceEntry<T>` | `TengriInstance<T>` |
| The lookup that finds the instances of one contract, and starts one when asked | `ComponentFinder<T>` (`Tengri.finder`, `find`, `acquire`) | `TengriProvider<T>` (`provider`, `find`, `get`) |
| The contract that answers a lookup for config values | `ConfigSource` | `Configuration` |
| The expression that selects on capabilities | **filter** | criteria |
| The capability values of a descriptor, as the shim adjusted them | **described** | descriptor values |
| The capability values that an instance answers with | **reported** | the own answer of the instance |

A binding (the HTTP binding, the process binding) is the wire protocol between a host and a remote component. It is not
part of the description of a component.

## The prefixes

`Component*`, `Instance*`, `Contract*` and `Shim*` name the model and the types that cross a boundary. `Tengri*` names
only the host entry point and its machinery: `Tengri`, `TengriFactory`, `TengriProxy`, `TengriAny`, `TengriAware`,
`TengriReconfigurable` and the exceptions. The annotations of a contract are `@Contract` and `@ContractMethod`.

## Rewriting old text

The rename is one mechanical replace (`EO-D32`). `scripts/rename_vocabulary.py` reads the old and new names from
`scripts/rename-mapping.toml`, prints a dry run and, with `--write`, applies it:

```text
python scripts/rename_vocabulary.py                    the dry run: the counts, the words no rule covers, the titles that grow
python scripts/rename_vocabulary.py --diff out.diff    the same, and the whole change as a diff
python scripts/rename_vocabulary.py --write            apply it
```

A row of the mapping file is `agreed` (chosen by the user), `derived` (it follows from an agreed name) or `open` (counted
and never applied). The records about the rename itself (`EO-D32`, `JH-I57` to `JH-I59` and `P-C27`) keep the old words
on purpose. Approved decisions change only through this replace, which the user commits with the approval bypass.
