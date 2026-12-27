<!-- covers: JH-I13 -->
# The schema generator command line

The schema generator reads an interface schema (YAML) and writes the generated Java source (JH-D11).

## Arguments

```
java -jar tengri-java-schema-generator-1.0.0-cli.jar <schema-file> <root-folder> <package>
```

- `schema-file`: the interface schema file, in UTF-8.
- `root-folder`: the root folder of the output. It is created if it does not exist.
- `package`: the Java package of the generated types, such as `com.acme.store`.

The source files are written under the root folder, in the folders of the package, for example
`<root-folder>/com/acme/store/Point.java`. Each written file is listed on the standard output.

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
