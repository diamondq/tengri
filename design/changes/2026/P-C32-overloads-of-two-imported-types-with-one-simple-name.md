# P-C32 Overloads of two imported types that have one simple name

Summary: P-C32 Status: done Scope: project Desc: Parameters.erasure uses the bare simple name of a type, so two imported types with the same simple name could collide in the overloads of JH-D30.

- *Created:* 2026-12-29
- *Spawned:* `JH-I71`
- *Outcome:* `JH-I71` made `Parameters.erasure` write a reference by the full id of its declaration and an instance by the id of its contract, so two imported types with one simple name are accepted as different overloads and the same type written two ways is refused with its id in the message.

Source: an observation of the child run of `P-C21`, during `JH-I64`; the user asked for it to be recorded.

## Why

1. **The erasure drops the namespace.** `Parameters.erasure` builds the erased form of a parameter from the bare simple name. Since `ES-D29` two imported contracts can each declare a type with the same simple name, so two methods that differ only by such types could look alike when the overloads of `JH-D30` are checked or named.

## What to explore

1. Whether the erasure should use the qualified name, and what that does to the overload names that `JH-D30` already fixes.
2. A test with two imported types of one simple name.

## Questions to settle when accepted

1. *(done; by JH-I71)* Does the qualified erasure change any name that `JH-D30` already gives? No: it changes only the key of the check and the text of the refusal, and the user agreed that the erasure is qualified.
