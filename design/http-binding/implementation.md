# HTTP Binding: implementation

*Subsystem `EH` (HTTP Binding). Design: `design.md`. Implementation item IDs are `EH-I<n>`.*

*Status:* done

## Items

### EH-I1 The manual page for the HTTP binding

Summary: EH-I1 Status: done Blocked By: Desc: The manual page that tells an author of a server component how to write the component file, with the binding of each method and a worked example.

- *Covers:* `EH-D1`, `EH-D2`, `EH-D3`, `EH-D4`
- *Deliverables:*
  - Manual: `manual/http-binding.md`, with the component file, the placeholders, the request and response forms, the errors and the Kokoro-like example
- *Done when:*
  - the example of the page is the example binding that the tests of `JP-I3` read
- *Evidence:* `manual/http-binding.md`; its example is `src/test/resources/kokoro-tts.yaml` of `java/shims/tengri-java-shim-http`, which `HttpShimCallTest` (`eh_d2_*`) reads
- *Implementation Item Dependencies:* `JP-I3`
- *Manual:* `manual/http-binding.md`

### EH-I2 The manual page for the HTTP binding: errors with a message and a returned instance

Summary: EH-I2 Status: done Blocked By: Desc: The manual page of the HTTP binding gets the object form of an `errors` entry with its `message` path, the family of a listed error, and the `handle` result with its nested methods and `release`.

- *Covers:* `EH-D7`, `EH-D8`
- *Deliverables:*
  - Manual: `manual/http-binding.md` gets the entry `{error, message}` and the rule for a path that does not lead to text, the errors that a method declares through the family of a listed error, the `handle` result, the nested `binding` with `{handle}` and `release`, and an example of a server with a `withModel`
- *Done when:*
  - the examples of the page are the bindings that the tests of `JP-I8` and `JP-I10` read
- *Evidence:* `manual/http-binding.md` (the section "The errors of a method", the section "A method that returns an instance", and the examples "a server with a `withModel`" and the `ClipSilent` entry); the `withModel` example is the `HANDLES` binding of `HttpShimHandleTest` (`JP-I10`, `eh_d8_*`) and the `ClipSilent` entry is `CLIP_BINDING` of `HttpShimCallTest` (`JP-I8`, `eh_d7_*`) in `java/shims/tengri-java-shim-http`; the page documents `release` as `{request, ok}` like `health` and notes that the shim also accepts a bare request
- *Implementation Item Dependencies:* `JP-I8`, `JP-I10`
- *Manual:* `manual/http-binding.md`

### EH-I3 The manual page for the HTTP binding: the report entry

Summary: EH-I3 Status: done Blocked By: Desc: The manual page of the HTTP binding describes the `report` entry in place of the mapped method `capabilities`.

- *Covers:* `EH-D10`
- *Deliverables:*
  - Manual: `manual/http-binding.md`, section "The capabilities of an instance": the `report` entry beside `methods`, with the parameter `described` and the typed record as the result, when it is asked, a binding with none, a failure, a nested `report`, and a note that the top-level `capabilities` of the file stay the static values; the examples that map `capabilities` are changed
- *Done when:*
  - the examples of the page are the bindings that the tests of `JP-I17` read
- *Implementation Item Dependencies:* `JP-I17`
- *Evidence:* `manual/http-binding.md`: the section "The capabilities of an instance" describes the `report` entry (beside `methods`, the parameter `described`, the typed record as the result, when it is sent, a binding with none, a failure, a nested `report`, the top-level `capabilities` as the static values), and the `withModel` example is the `HANDLES` binding of `HttpShimHandleTest` (`JP-I17`, `eh_d10_*`) with `report` entries in place of the mapped method `capabilities`
- *Manual:* `manual/http-binding.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `EH-D12` | `JP-I19` | `eh_d12_*` |
| `EH-D11` | `JP-I18` | `eh_d11_*` |
| `EH-D10` | `EH-I3` | `eh_d10_*` |
| `EH-D1` | `EH-I1` | `eh_d1_*` |
| `EH-D2` | `EH-I1` | `eh_d2_*` |
| `EH-D3` | `EH-I1` | `eh_d3_*` |
| `EH-D4` | `EH-I1` | `eh_d4_*` |
| `EH-D5` | `JP-I4` | `eh_d5_*` |
| `EH-D6` | `JP-I3` | `eh_d6_*` |
| `EH-D7` | `EH-I2`, `JP-I8` | `eh_d7_*` |
| `EH-D8` | `EH-I2`, `JP-I10` | `eh_d8_*` |
| `EH-D13` | `JP-I23` | `eh_d13_*` |
| `EH-D9` | `JP-I15` | `eh_d9_*` |
