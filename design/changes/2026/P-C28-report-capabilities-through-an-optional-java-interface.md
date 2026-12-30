# P-C28 Report capabilities through an optional Java interface

Summary: P-C28 Status: done Scope: project Desc: Replace the schema key instanceCapabilities and the method capabilities(described) (ES-D18) with an optional Java interface that an instance implements, like TengriReconfigurable (JH-D42).

- *Created:* 2026-12-29
- *Spawned:* `ES-D28`, `EO-D33`, `JH-D43`, `EH-D10`, `EX-D15`, `JH-I60`, `JH-I61`, `JE-I9`, `JT-I9`, `JP-I17`, `JX-I17`, `EH-I3`, `EX-I3`
- *Outcome:* the schema key `instanceCapabilities` and the method `capabilities(described)` are gone; an instance reports through `TengriCapabilityReporter` (Java, `JH-D43`) or the `report` entry of an HTTP or process binding (`EH-D10`, `EX-D15`); the schema generator, the API helper, the four shims and the manual pages follow, and the whole reactor passes

Source: the user's request of 2026-12-29 to create a change that turns `instanceCapabilities: true` and `capabilities(described)` into a Java interface similar to `TengriReconfigurable`, made during the naming review of `P-C27`.

## Why

1. **Two ways to say "the object may do this".** `TengriReconfigurable` (`JH-D42`) is a Java interface that an object may implement to be reconfigured in place. The shim checks for it and calls it. A capability report (`ES-D18`) says the same kind of thing, "this object may answer for itself", but through a schema key and a reserved method name.
2. **The schema key has a cost.** `instanceCapabilities: true` makes the contract declare a method named `capabilities` (`ES-D18` point 3), reserves that name (`ES-D19`), and needs a typed record of the described values and of the answer (`ES-D25`). The method is in every contract that uses it, and every other contract writer sees the reserved name.
3. **The Java code is already optional by reflection.** `ComponentCapabilities.ask` in the API looks for a public method `capabilities` with one parameter by reflection and calls `fromValues` and `toValues` on the typed record. A Java interface would replace the reflection with a normal call.

## What to explore

1. **The shape in Java.** A Java interface like `TengriReconfigurable`, with one method that takes the described values and returns the reported values, for example `Map<String, CapabilityValue> reported(Map<String, CapabilityValue> described)`, against the typed records of today. The name is open: the `Tengri*` prefix is `TengriReconfigurable`'s, and `P-C27` proposes a prefix rule.
2. **What the schema keeps.** The contract still declares the capability names and types (`ES-D5`). Whether the schema says anything about an instance that reports (a flag, or nothing), or the instance's own implementation alone decides.
3. **Other languages.** `ES-D18` is language neutral (`EO-D1`). A Java interface is not. A binding must still say how a remote component reports its values (`EH-`, `EX-`), so the exploration must show how another language gets the same feature: a reserved method that is not in the contract's schema, or an operation of the shim contract.
4. **Where the call is made.** `EO-D23` says the shim calls it after `start`, `restart` and `reconfigure`, with the described values, and that the answer replaces the whole set. These rules should not change, only how the call is declared.
5. **Typed records.** The typed record of a contract's capabilities (`ES-D25`, the rules on a record) is the way a component author reads the described values. The new Java interface must keep that, or give a plain map and lose the type check.
6. **Children and the any type.** A returned child (`EO-D25`) is asked with the values of its parent. The exploration must keep that.
7. **Failure.** `EO-D30` fails the call when `capabilities` fails. The same rule must hold for the new method.

## The design in brief

- **The behaviour does not change.** The shim asks an instance for its reported values at the same times, with the described values, and the answer replaces the set (`EO-D23`). This change only moves how an instance declares that it can answer.
- **Terms.** It uses the words of `P-C27`: described values (of the descriptor, as the shim adjusted them) and reported values (the answer of the instance).
- **Then the records:** a proposed decision for each gap (at least one modifying `ES-D18`, `ES-D19` and `EO-D23`), and an item for each approved decision.

## Not in this change

- The rename of component to component (`P-C27`). This change is written in today's words and is renamed by the bulk replace.
- Changing when the capabilities are asked, or how the filter uses them (`ES-D11`, `EO-D24`).

## Questions to settle when accepted

1. *(done; by ES-D28)* Does the optional Java interface replace `instanceCapabilities` entirely, or may a contract still say it in the schema?
2. *(done; by EH-D10, EX-D15)* How does a remote component (HTTP, process) report its values, if the schema no longer has the method (point 3 of "What to explore")?
3. *(done; by JH-D43)* Is the answer a typed record, as today, or a plain map of `CapabilityValue`?
4. *(done; by JH-D43)* What is the Java interface called, and does it share a package with `TengriReconfigurable`?
5. *(done; by JH-D43)* Does one Java interface cover both reconfigure and the report, or are they two Java interfaces?
