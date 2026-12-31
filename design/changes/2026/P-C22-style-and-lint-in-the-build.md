# P-C22 A style guide and linters in the build

Summary: P-C22 Status: accepted Scope: JH Desc: Add a formatter (Spotless), a compiler check (Error Prone with NullAway), a style check (Checkstyle) and a Javadoc lint to the Java build, with a style that does not depend on IntelliJ, so that the code that AI writes is held to one style by the build.

- *Created:* 2026-12-28
- *Spawned:* JH-D61, JH-D62, JH-D63, JH-D64, JH-D65, JH-I81, JH-I82
- *Outcome:*

Source: the user's request of 2026-12-28 to add "a decent style guide / linter" to the project, and the choice of the four tools below after a discussion of the options (Spotless, Error Prone with NullAway, Checkstyle, Javadoc lint, with PMD and SpotBugs left out).

## Why

1. **No style is enforced.** The build has no formatter, no Checkstyle and no compiler check beyond `javac`. `master-parent` 7.0.59 only pins the versions of `maven-checkstyle-component` (3.6.0) and `maven-pmd-component` (3.28.0) and gives no rule set.
2. **The style is in an IDE.** The user's style lives in the IntelliJ settings of another project (`hub-next`, `.idea/codeStyles/Project.xml`), and nothing in this repository holds it. The code of this project is mostly written by AI, and the user barely uses IntelliJ, so a style that only an IDE applies is not applied. The build must be the one that checks it, and it must give the same answer on every machine and in CI.
3. **Review should not carry style.** A formatter takes layout out of review, and a compiler check takes the common bugs out of it.
4. **The API is a contract.** `tengri-java-api` is the reference that finders in other languages follow (`EO-D16`), so its Javadoc must be complete and correct.
5. **Nullness is already written.** The code and the generated records carry JSpecify annotations. Nothing checks them.

## The tools

1. **Spotless** formats the Java source, and `spotless:check` fails the build on a file that is not formatted. `spotless:apply` fixes it. It also trims trailing whitespace, ends each file with a newline, and keeps LF line endings (`hub-next` sets `LINE_SEPARATOR` to LF).
2. **Error Prone with NullAway** runs in the compile. NullAway checks the JSpecify annotations and fails on a null that a method does not allow.
3. **Checkstyle** checks what a formatter does not: names, imports, the length of a line, Javadoc on the API, and a few banned calls.
4. **A Javadoc lint** (`-Xdoclint`, or `maven-javadoc-component` with warnings as errors) on the API modules, so that a missing or broken tag fails the build.

## The style

The style of `hub-next` is the reference, and it is written as Spotless and Checkstyle settings in this repository, not as an IDE file. What carries over:

- 2 spaces for an indent and for a continuation, 120 columns, no tabs, LF line endings.
- `catch` and `finally` start on a new line, and `else` stays on the line of the closing brace.
- No wildcard imports.
- At most one blank line in a row, and a binary operator at the start of the continuation line.
- Javadoc with a blank line after `@return` and no alignment of the `@param` comments.
- The prefixes `m` (field), `s` (static field) and `p` (parameter), if the user wants them here (question 3).

A formatter cannot copy every setting of the IntelliJ style (for example its alignment of multiline expressions). Where it differs, the formatter wins and the style is what Spotless writes (question 1).

## The design in brief

- **Where it runs.** Spotless check, Checkstyle, Error Prone and the Javadoc lint run in the normal `./mvnw install`, so that CI (`build.yml`) and a local build give the same answer. They are components of the Java modules, and the shared configuration is in `tengri-masterparent` or `tengri-parent`, with the rule files in one place.
- **A profile folder.** The modules get the components from marker files in `profiles/`, as the rest of the build does (`JH-D2`), so that a module of another kind (the `tengri-schemas` module, which has no Java code) does not run them.
- **Generated code.** The schema generator writes Java into the source of some modules (the records and contracts of the schema, such as `ComponentConfig`). The tools skip it or the generator writes code that passes them (question 2).
- **Existing findings.** The formatter is applied once, in a commit of its own that changes nothing else, and the commit is added to a `.git-blame-ignore-revs` file, as `hub-next` does. Checkstyle, Error Prone and the Javadoc lint start with a baseline or a list of suppressions, so that the build passes on the first day and each finding is fixed and removed in steps. A new finding in a changed file fails the build.
- **The local hook.** The pre-commit hook (`.githooks/pre-commit`, today only `dq-design`) also runs `spotless:check` on the staged Java files, so that a commit does not carry an unformatted file. This is the fast check only.
- **The guide for AI.** `CLAUDE.md` says that the build checks the style, how to fix a formatting finding (`./mvnw spotless:apply`), and that a suppression needs a reason in a comment.
- **Not in the build.** PMD and SpotBugs, the IntelliJ inspection profile, and Python and YAML linters (`ruff`, `yamllint`). They can be a later change.

## Not in this change

- A change of the behaviour of any module. Where Error Prone or NullAway finds a real bug, the fix is part of this change only if it is small; otherwise the finding goes into the baseline with an item to fix it.
- The style of the schema YAML files, the Markdown manuals and the Python scripts.
- A style file for IntelliJ. A person who uses IntelliJ can import the Spotless result, and the repository does not carry the IDE settings.

## Questions to settle when accepted

1. *(done; by JH-D61)* Which formatter does Spotless run: google-java-format with the AOSP style (4 spaces, so a setting is needed for 2), the Eclipse formatter with a configuration file that matches the `hub-next` style as closely as it can, or Palantir Java Format? The Eclipse formatter is the closest to the `hub-next` settings, and google-java-format has the fewest settings to keep.
2. *(done; by JH-D62)* Are generated sources excluded from the tools, or does the generator write code that passes them (for example with `@SuppressWarnings` or a header that the tools skip)?
3. *(done; by JH-D64)* Does the `m` / `s` / `p` prefix rule apply here? About 450 field declarations in the project match it now, but the generated records and much of the newer code do not. Checkstyle can enforce it with `MemberName`, `StaticVariableName` and `ParameterName`.
4. *(done; by JH-D63)* Does a Checkstyle or Error Prone finding fail the build from the first day (with the baseline), or does it only warn for a time?
5. *(done; by JH-D65)* Which modules run which tool? The API modules need the Javadoc lint, and the test modules might skip it and Checkstyle's Javadoc rules.
6. *(done; by JH-I81)* Does Error Prone work with the JDK 21 toolchain and the Checker Framework processors that `master-parent` enables in some profiles, or does one have to be turned off? This is checked when the item is written.
