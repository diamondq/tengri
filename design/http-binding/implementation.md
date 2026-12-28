# HTTP Binding: implementation

*Subsystem `EH` (HTTP Binding). Design: `design.md`. Implementation item IDs are `EH-I<n>`.*

*Status:* todo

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

## Coverage

| Decision | Item | Test names |
|---|---|---|
| `EH-D1` | `EH-I1` | `eh_d1_*` |
| `EH-D2` | `EH-I1` | `eh_d2_*` |
| `EH-D3` | `EH-I1` | `eh_d3_*` |
| `EH-D4` | `EH-I1` | `eh_d4_*` |
| `EH-D5` | `JP-I4` | `eh_d5_*` |
| `EH-D6` | `JP-I3` | `eh_d6_*` |
