# HTTP Binding

The language-neutral description of how the methods of a contract map to the endpoints of an HTTP(S) server,
kept in one file with the descriptor of the component. Every language's HTTP shim reads the same file.

*Depends on:* Contract Schema.
*Used by:* nothing.

## Decisions

- **EH-D1** *(approved; settles P-C7 questions 1 and 3)* **One file per component holds the descriptor and the binding.**
  A component that is a server is one YAML file, `<componentId>.yaml`, that holds the descriptor of the component (`ES-D6`: the
  component id, the contract id and the capabilities) and, under the key `binding`, the HTTP binding of its contract.
  The descriptor and the binding are in one file so that they cannot drift apart. The file does not hold the base URL
  or a credential, which are config entries of the component (`JP-D2`).

- **EH-D2** *(approved)* **The binding is declarative, with a small mapping language.**
  The binding of a server (`P-C7`) says, for each method of the contract, the request that the shim makes and how it
  turns the response into the result or into a declared error (`ES-D4`). It is data, not a script: the only forms are
  the placeholders and field mappings of `EH-D3`. A server that this cannot describe is served by an adapter class
  (`JP-D4`), not by a larger mapping language. OpenAPI is not the binding in the first version; a tool may later make a
  binding from an OpenAPI document.

- **EH-D3** *(approved; settles P-C7 question 6)* **The request of a method in a binding.**
  The `binding` key holds `methods`, a map from the name of each method of the contract to a `request` and a
  `response` (`EH-D4`):
  1. A placeholder is `{name}` in a text value. It is the text of the parameter `name`, or `{config.name}` for a config
     entry of the instance (`JP-D2`), such as `{config.token}`. The base URL is the entry `baseUrl`.
  2. `request` has `verb` (`GET`, `POST`, `PUT`, `PATCH` or `DELETE`), `path` (each placeholder value percent-encoded),
     `query` and `headers` (maps of text to text; a query entry whose placeholder is an absent optional parameter is
     left out) and, optionally, `body`.
  3. `body` has an `encoding`: `json` (`fields`, a map from a JSON field to a value, or `param`, a parameter sent as the
     whole body; a value that is exactly one placeholder, such as `"{count}"`, keeps the type of its parameter, and any
     other value is text), `form` (`fields`, as text), `multipart` (`parts`, each a name and a parameter; a `bytes`
     parameter is a file part) or `bytes` (`param`, sent as it is). The shim sets `Content-Type` from the encoding
     unless `headers` sets it.

- **EH-D4** *(approved; settles P-C7 question 6; modified by EH-D7, EH-D8, EH-D11)* **The response of a method and the health check in a binding.**
  1. `response` has `ok` (the statuses that succeed, `200` when absent), `result` and `errors`. `result` has an
     `encoding`: `json` (a record made from the fields of the JSON body by name, or from `path`, a dotted path into the
     body, and `headers` may add fields from response headers), `text`, `bytes`, or `none` for no result.
  2. `errors` maps a status to the name of an error that the method declares (`ES-D4`), with the body as its message. A
     status in neither `ok` nor `errors` is the HTTP failure of the shim (`JP-D3`).
  3. `health` is a `request` (`EH-D3`) and an `ok`, with no result. It is the check of `JP-D2`.

  An example, for a text-to-speech contract and a Kokoro-like server:

      componentId: kokoro-tts
      contractId: TextToSpeech
      capabilities: {streaming: false}
      binding:
        health: {request: {verb: GET, path: /health}}
        methods:
          synthesize:
            request:
              verb: POST
              path: /v1/audio/speech
              headers: {Authorization: "Bearer {config.token}"}
              body:
                encoding: json
                fields: {input: "{text}", voice: "{voice}", response_format: wav}
            response:
              result: {encoding: bytes}
              errors: {400: InvalidText}

- **EH-D5** *(approved; modified by EH-D13)* **A file with no binding map is not a component.**
  This completes `EH-D1`. A YAML file is a component file only when it has the descriptor of `EH-D1` and a `binding` key
  that holds a map. A file with no `binding` key, or with a `binding` that is not a map, is malformed: a shim that reads
  the file skips it with a logged warning (`JP-D1`), as it does a file with no component id.

- **EH-D6** *(approved)* **The parts of a multipart body.**
  This completes `EH-D3` point 3. The `parts` of a `multipart` body is a list, and each entry is a map with exactly two
  keys: `name`, the name of the form field, and `param`, the name of the parameter that fills it. A `bytes` parameter
  or a file reference is a file part: its `filename` is the `name`, its `Content-Type` is `application/octet-stream`.
  Any other parameter is a text part of its text (the rule for a text in a placeholder, `EH-D3` point 1), with no
  `Content-Type`. A part whose parameter is absent (null) is left out. The parts are sent in the order of the list.

- **EH-D7** *(approved; modifies EH-D4; modified by EH-D11)* **The error of a status has a message and may name a family.**
  This completes `EH-D4` point 2, with `ES-D16` and `ES-D17` (`P-C13` requests 2 and 9):
  1. An entry of `errors` is a bare error name (`400: InvalidText`) or an object `{error: Name, message: path}`, where
     `path` is a dotted path into the JSON body, as `result.path` is.
  2. The message of the error is the body as text. With a `message` path it is the text at that path. When a path is
     named and does not lead to text (the body is not JSON, or the path is missing), the message is the declared one,
     and not the raw JSON. The raw body stays available to the shim as the cause of the error.
  3. The fields of the error are read from the same body by name, as before.
  4. The error is one that the method declares, which includes any member of the family of a listed error (`ES-D16`).

- **EH-D8** *(approved; modifies EH-D4; modified by EH-D9; revised 2026-12-30)* **A method may return an instance as a handle.**
  This completes `EH-D4` point 1, for a method whose result is a component (`ES-D20`, `P-C13` request 6):
  1. The `result` has `encoding: handle` and a dotted `path` into the JSON body, which gives the handle as text.
  2. The response has a nested `binding` with the `methods` of the child, keyed by the schema names of the methods
     (`ES-D19`). A child does not reuse the methods of its parent. `{handle}` is a placeholder in a path, a query, a
     header or a body of those methods.
  3. The nested `binding` may have `release`, a request that frees the handle when the child stops.
  4. A server that gives the same handle twice gets two instances (`EO-D36` point 3), and keeps the thing alive until both are
     released.

- **EH-D9** *(approved; modifies EH-D8; settles JP-Q3; modified by EH-D13)* **The form of release, and a method with a parameter named handle.**
  This completes `EH-D8` points 2 and 3 (`P-C16`):
  1. `release` has one form, the form of `health`: `{request, ok}`, with `ok` a status or a list of statuses (any 2xx
     when absent). A bare request in place of the pair is not allowed, and a file with one is skipped with a logged
     warning.
  2. `{handle}` always stands for the handle in the nested binding. A method of the nested binding whose method in the
     interface has a parameter named `handle` makes the file be skipped with a logged warning, so that no value is
     shadowed.

- **EH-D10** *(approved; modifies JP-D17; revised 2026-12-30)* **A binding may have a report entry.**
  This is the HTTP side of `EO-D33` (`P-C28`), in place of a method `capabilities` in `methods`:
  1. The key `binding` may have `report`, beside `methods` and not in it: one entry in the form of a method (`EH-D3`,
     `EH-D4`), with the parameter `described`, the typed record of the described values (`ES-D28`), and the typed
     record as its result. The top-level `capabilities` of the file stay the static values of the descriptor.
  2. The shim sends it after `start` (before it returns), `restart` and `reconfigure`, and after the start of a child.
     A binding with no `report` gives no answer, and the described values stand. A failed response, or an answer that
     does not fit the record, fails the call (`EO-D30`).
  3. A nested binding of a returned instance (`EH-D8`) may have its own `report`, which is asked with its own described
     values (`EO-D36` point 4).

- **EH-D11** *(approved; modifies EH-D4, EH-D7; modified by EH-D12)* **An error in a binding is named as in the contract.**
  This completes `EH-D4` point 2 and `EH-D7` point 1 with `ES-D29` and `ES-D30` (`P-C21`). A name in `errors` is written
  as the schema of the contract writes it: bare for an error that the contract declares or imports with a list, and
  `Contract.Name` for another error of an imported contract. The `contractId` of the file is the full id of the
  contract (`ES-D30`). The shim resolves the name against the contract and not against the file.

- **EH-D12** *(approved; modifies EH-D11)* **An unlisted imported error is named by its full id.**
  This replaces the `Contract.Name` form of `EH-D11` (`P-C33`), so that the shim needs no search of packages:
  1. A name in `errors` that is bare is an error that the contract declares or imports with a list, as in `EH-D11`.
  2. Any other error of an imported contract, such as a member of a family that the method does not list, is written
     by its full id (`ES-D30`), and the shim finds its class from the id. `Contract.Name` is not read.

- **EH-D13** *(approved; modifies EH-D5, EH-D9)* **A broken HTTP binding file is a failing candidate.**
  This replaces the skips with a logged warning of `EH-D5` and `EH-D9`, as `EO-D47` says (`P-C36`):
  1. A file with no `binding` key, or with a `binding` that is not a map (`EH-D5`), is a broken component file.
  2. A bare `release` request (`EH-D9` point 1), and a nested method whose method in the interface has a parameter named
     `handle` (`EH-D9` point 2), make the file a broken component file too. The reason names the method.
  3. A shim that reads the file keeps a broken file with a component id and a contract id as a failing candidate, and
     raises on `discover` for one with neither (`EO-D47` points 1 and 2).

## Questions
