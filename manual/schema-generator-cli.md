<!-- covers: JH-I13, JH-I33, JH-I35, JH-I65 -->
# The schema generator command line

The schema generator reads a contract schema (YAML) and writes the generated Java source (JH-D11).

## Arguments

```
java -jar tengri-java-schema-generator-1.0.0-cli.jar <schema-file> <root-folder> [<package>]
```

Two flags may come before the three arguments (JH-D26):

```
java -jar tengri-java-schema-generator-1.0.0-cli.jar [--optional=null|optional] [--package-info=auto|never] <schema-file> <root-folder> <package>
```

- `--optional=null|optional`: how an optional value `T?` is written. The default is `null`. With `optional`, a `T?` is a
  `java.util.Optional<T>` in the components of a record, the fields of an error and the result of a method.
- `--package-info=auto|never`: whether a `package-info.java` is generated. The default is `auto`; `never` leaves it out.
  See "Null marking" below.

Any other value of a flag, or an unknown flag, is refused
with exit code 2 and the usage line.

- `schema-file`: the contract schema file, in UTF-8.
- `root-folder`: the root folder of the output. It is created if it does not exist.
- `package`: the Java package of the generated types, such as `com.acme.store`. It may be left out, and the package is
  then the namespace of the contract, a period and its name in lower case (`com.acme.store` for the contract `Store` of
  the namespace `com.acme`, JH-D45 point 3).
- `--package=<contract id>=<package>` (repeatable) maps a contract id to a Java package. It sets the package of the
  contract to generate (the same as the `package` argument, so giving both for one id is refused), and gives the
  package in which the classes of an imported contract are found. An imported contract is never generated.
- `--import-path=<folder or zip>` (repeatable) adds an entry to the search path that finds the imported contracts.

The source files are written under the root folder, in the folders of the package, for example
`<root-folder>/com/acme/store/Point.java`. Each written file is listed on the standard output.

## Null marking

The generated code is marked for null with JSpecify (JH-D27). It assumes a package that is `@NullMarked`, so every
parameter, component, field, result or element that can be null carries the type-use annotation
`org.jspecify.annotations.Nullable`, written in full and inside the type name (`java.lang.@org.jspecify.annotations.Nullable String`,
`java.util.List<java.lang.@org.jspecify.annotations.Nullable Long>`, `byte @org.jspecify.annotations.Nullable []`). With
`--optional=optional` only the optional parameters are marked, because a `T?` is an `Optional` everywhere else.

- The code that uses the generated source needs `org.jspecify:jspecify` on its compile class path. The core API of
  tengri depends on it, so a project that uses the core API has it already. A missing JSpecify at run time is harmless.
- With `--package-info=auto` (the default), a `package-info.java` with `@NullMarked` is written next to the generated
  types, unless the output folder already has a `package-info.java` for that package, which is left as it is.
- With `--package-info=never` no `package-info.java` is written. Use it for a package whose `package-info.java` is in
  another source folder.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | The source was written. |
| 1 | The schema is refused (the message gives the file and the line and column of the fault), or the output cannot be written. |
| 2 | The arguments are wrong: a missing argument, a schema file that does not exist, or a package name that is not legal. The usage line is printed. |

## Example

```
java -jar tengri-java-schema-generator-1.0.0-cli.jar store.yaml build/generated-sources com.acme.store
```

A refused schema:

```
store.yaml: line 5, column 10: unknown type 'Missing'
```
