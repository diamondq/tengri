## ES-D18

- **ES-D18** *(superseded; by ES-D28)* **An instance may answer for its own capabilities.**
  A contract that declares capabilities (`ES-D5`) may say that an instance has values of its own (`EO-D17`; `P-C13`
  request 4):
  1. The schema has the key `instanceCapabilities: true`, beside `capabilities:`.
  2. The contract then has the method `capabilities(described)`. The parameter is the typed record of the described
     values (the values of the descriptor, `ES-D6`, as the shim adjusted them) and the result is the typed record of the
     instance's own values, or absent, which means that the described values stand. The record is an ordinary record on
     the wire.
  3. The name `capabilities` is reserved for this method: no other method may have it or use it as its `as:`
     (`ES-D19`), and it has no overload.
  4. A binding maps the method as any other, and a binding that leaves it unmapped means "no answer".
  5. `EO-D23` says when the shim calls it, and what the answer does.
