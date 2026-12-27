<!-- covers: JH-I14, ES-D11 -->
# The capability filter

The criteria that a host gives to `TengriProvider.find` (ES-D11) is a filter string in the style of an OSGi service
filter, such as `(&(gpu=true)(version>=2))`. It compares the capabilities of a descriptor (ES-D5), and it does not need
the plugin to be started. In Java it is `com.diamondq.tengri.CapabilityFilter`, in the core API.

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

## Errors

A malformed filter raises `CapabilityFilterException` (an unchecked `TengriInvalidCallException`), which tells the
zero-based position of the fault in `getPosition()` and in its message: a missing `(` or `)`, a missing name or operator,
an empty `&`, `|` or `!`, an unescaped `(` in a value, or text after the end of the filter. A null filter is also an
invalid call.

## Examples

| Filter | Selects a descriptor with |
|---|---|
| `(gpu=true)` | the boolean `gpu` true |
| `(version>=2)` | the integer `version` at least 2 |
| `(tags=fast)` | `fast` among the text list `tags` |
| `(&(gpu=true)(\|(name=alpha)(name=beta))(!(tags=slow)))` | a GPU, named alpha or beta, not tagged slow |
