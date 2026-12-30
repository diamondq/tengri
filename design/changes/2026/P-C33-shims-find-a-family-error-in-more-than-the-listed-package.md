# P-C33 The HTTP and process shims find a family error outside the packages they search

Summary: P-C33 Status: done Scope: project Desc: The error lookup of the HTTP and process shims finds a family member that the method does not list only in the package of a listed error or of the contract.

- *Created:* 2026-12-29
- *Spawned:* `EH-D12`, `EX-D19`, `JP-I19`, `JX-I20`
- *Outcome:* `EH-D12` and `EX-D19` replaced the `Contract.Name` form of an unlisted imported error with its full id. `JP-I19` and `JX-I20` made the HTTP and the process shim find the class from the id, with no search of packages. A contract whose Java package the generator option `packages` remaps is not found this way; this is an accepted known gap of both items.

Source: an observation of the child run of `P-C21`, during `JP-I18` and `JX-I19`; the user asked for it to be recorded.

## Why

1. **A family member can be in another package.** Since `ES-D29` an error may extend an error of an imported contract, so a member of a family that a method does not list may be declared in a contract whose package is neither the package of a listed error nor that of the contract. The shims then fail to find its class.

## What to explore

1. Which contracts the lookup should search (the imports of the contract, or every loaded contract).
2. The same rule for the HTTP shim (`JP-I18`) and the process shim (`JX-I19`).

## Questions to settle when accepted

1. *(done; by EH-D12)* Does the wire name of a family error need to be the full id (`ES-D30`) so that no search is needed? Yes, the user chose the full id; `EX-D19` is the same rule for the process binding.
