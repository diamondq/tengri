# HTTP Binding: implementation

*Subsystem `EH` (HTTP Binding). Design: `design.md`. Implementation item IDs are `EH-I<n>`.*

*Status:* done

## Items

### EH-I1 The manual page for the HTTP binding

Summary: EH-I1 Status: done Blocked By: Desc: The manual page that tells an author of a server plugin how to write the plugin file, with the binding of each method and a worked example.

- *Covers:* `EH-D1`, `EH-D2`, `EH-D3`, `EH-D4`
- *Deliverables:*
  - Manual: `manual/http-binding.md`, with the plugin file, the placeholders, the request and response forms, the errors and the Kokoro-like example
- *Done when:*
  - the example of the page is the example binding that the tests of `JP-I3` read
- *Evidence:* `manual/http-binding.md`; its example is `src/test/resources/kokoro-tts.yaml` of `java/shims/tengri-java-shim-http`, which `HttpPluginShimCallTest` (`eh_d2_*`) reads
- *Implementation Item Dependencies:* `JP-I3`
- *Manual:* `manual/http-binding.md`

### EH-I2 The manual page for the HTTP binding: errors with a message and a returned plugin

Summary: EH-I2 Status: done Blocked By: Desc: The manual page of the HTTP binding gets the object form of an `errors` entry with its `message` path, the family of a listed error, and the `handle` result with its nested methods and `release`.

- *Covers:* `EH-D7`, `EH-D8`
- *Deliverables:*
  - Manual: `manual/http-binding.md` gets the entry `{error, message}` and the rule for a path that does not lead to text, the errors that a method declares through the family of a listed error, the `handle` result, the nested `binding` with `{handle}` and `release`, and an example of a server with a `withModel`
- *Done when:*
  - the examples of the page are the bindings that the tests of `JP-I8` and `JP-I10` read
- *Evidence:* `manual/http-binding.md` (the section "The errors of a method", the section "A method that returns a plugin", and the examples "a server with a `withModel`" and the `ClipSilent` entry); the `withModel` example is the `HANDLES` binding of `HttpPluginShimHandleTest` (`JP-I10`, `eh_d8_*`) and the `ClipSilent` entry is `CLIP_BINDING` of `HttpPluginShimCallTest` (`JP-I8`, `eh_d7_*`) in `java/shims/tengri-java-shim-http`; the page documents `release` as `{request, ok}` like `health` and notes that the shim also accepts a bare request
- *Implementation Item Dependencies:* `JP-I8`, `JP-I10`
- *Manual:* `manual/http-binding.md`

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `EH-D1` | `EH-I1` | `eh_d1_*` |
| `EH-D2` | `EH-I1` | `eh_d2_*` |
| `EH-D3` | `EH-I1` | `eh_d3_*` |
| `EH-D4` | `EH-I1` | `eh_d4_*` |
| `EH-D5` | `JP-I4` | `eh_d5_*` |
| `EH-D6` | `JP-I3` | `eh_d6_*` |
| `EH-D7` | `EH-I2`, `JP-I8` | `eh_d7_*` |
| `EH-D8` | `EH-I2`, `JP-I10` | `eh_d8_*` |
| `EH-D9` | `JP-I15` | `eh_d9_*` |
