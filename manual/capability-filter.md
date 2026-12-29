<!-- covers: JH-I14, JH-I39, JH-I27, ES-D11, ES-D21, ES-D26, JH-I50, JH-D33, EO-D21 -->
# The capability filter

The filter that a host gives to `ComponentFinder.find` (ES-D11) is a filter string in the style of an OSGi service
filter, such as `(&(gpu=true)(version>=2))`. It compares the capabilities of a descriptor (ES-D5), and it does not need
the component to be started. In Java it is `com.diamondq.tengri.CapabilityFilter`, in the core API.

```java
CapabilityFilter filter = CapabilityFilter.parse("(&(gpu=true)(version>=2))");
boolean ok = filter.matches(Map.of("gpu", true, "version", 3L));
```

## Syntax

| Form | Meaning |
|---|---|
| `(name=value)` | the capability equals the value |
| `(name>=value)` | the capability is greater than or equal to the value |
| `(name<=value)` | the capability is less than or equal to the value |
| `(&(f1)(f2)...)` | all of the filters are true (at least one) |
| `(\|(f1)(f2)...)` | at least one of the filters is true (at least one) |
| `(!(f))` | the filter is not true |

Filters nest to any depth. Whitespace is allowed between the parts, and is part of a value. In a value, a backslash makes
the next character literal, which is how a value holds `(`, `)` or `\`: `\(`, `\)`, `\\`.

## How a comparison reads each type

| Capability type | Rule |
|---|---|
| boolean | only `=`, with `true` or `false`; `>=` and `<=` are false |
| integer | the value is read as a 64-bit integer, and the comparison is numeric |
| text | the comparison is in the order of Java's `String.compareTo` |
| list of text | true when it is true for any element (an empty list is never true) |

A comparison is false when the descriptor has no capability of that name, or when the value cannot be read as the type
of the capability (`(version=two)` for an integer). So `(!(colour=red))` is true for a descriptor with no `colour`.

## An absent value and the presence test

A capability may be optional (ES-D26), and then an instance or a descriptor may leave it out. An absent value is a name
that is not in the map, so every comparison (`=`, `>=`, `<=`) on it is false, as for a name the contract does not
declare, and `(!(pronunciationType=ipa))` is true for it. An empty text is a value, not an absence.

The presence test `(name=*)` is true when the map has a value for the name, and false when it has none or the contract
does not declare the name. `(!(name=*))` selects the instances without the value.

| Filter | Selects |
|---|---|
| `(pronunciationType=*)` | an instance that has a `pronunciationType` |
| `(!(pronunciationType=*))` | an instance that has none |
| `(!(pronunciationType=ipa))` | one with another value, and one with none |

A `*` is the presence test only when it is the whole value of an `=`. Any other `*` in a value is a literal character
(`(label=a*b)` compares with `a*b`), and `\*` is a literal `*`, so `(label=\*)` compares with the text `*`.

## An enum capability

A capability may be an enum of the schema, or a list of one (ES-D21). The value is the name of the enum value, as text.
The filter treats it as an enum only when it is given the capability types of the contract:

```java
boolean ok = filter.matches(capabilities, SpeechCapabilities.TYPES);
```

`TYPES` is the constant of the generated typed capabilities record, a capability name to its type as the schema writes
it. `ComponentFinder` of a contract gives it to the filter itself, from the `<Contract>Capabilities` record that sits
beside the generated interface, so `find` and `acquire` need no argument.

| With the types | Rule |
|---|---|
| `(repeatability=YES)` | true when the name is `YES`; the case counts |
| `(repeatability>=YES)`, `(repeatability<=YES)` | always false, as on a boolean |
| a list of an enum | true when any element has the name |
| a name that is not in the enum | never matches |

With no types (`matches(capabilities)`, or a contract with no typed record) an enum name is compared as any other
text, so `>=` and `<=` use the order of `String.compareTo`.

## Errors

A malformed filter raises `CapabilityFilterException` (an unchecked `TengriInvalidCallException`), which tells the
zero-based position of the fault in `getPosition()` and in its message: a missing `(` or `)`, a missing name or operator,
an empty `&`, `|` or `!`, an unescaped `(` in a value, or text after the end of the filter. `CapabilityFilter.parse(null)`
is also an invalid call; the finder does not parse a null or blank filter (next section).

## A null or blank filter

`find` and `acquire` of a `ComponentFinder` take a null or blank filter to mean every component and every instance of the
contract, in the order of the shims (`EO-D21`). No filter is parsed.

- `find(null)` and `find("  ")` list every running instance, and start none.
- `acquire` with such a filter follows the start policy: `NEVER` gives the first running instance, or none; `IF_NONE` gives
  the first running instance, or else starts the first component; `ALWAYS` starts the first component even when instances run.
- Take care with `ALWAYS` (and `IF_NONE` with nothing running): it starts the first component of the contract, whichever it
  is, so name a filter when the choice matters.

## Examples

| Filter | Selects a descriptor with |
|---|---|
| `(gpu=true)` | the boolean `gpu` true |
| `(version>=2)` | the integer `version` at least 2 |
| `(tags=fast)` | `fast` among the text list `tags` |
| `(&(gpu=true)(\|(name=alpha)(name=beta))(!(tags=slow)))` | a GPU, named alpha or beta, not tagged slow |
