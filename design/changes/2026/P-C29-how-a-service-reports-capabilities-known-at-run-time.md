# P-C29 How a service reports capabilities that it only knows at run time

Summary: P-C29 Status: done Scope: project Desc: Design how a service binding reports values that it only learns at run time, such as the dynamic port of a Docker process, without tying the service binding to one kind of program.

- *Created:* 2026-12-29
- *Spawned:* `EX-D21`, `EX-D22`, `JX-I23`, `JX-I24`
- *Outcome:* A service binding learns run-time values through a `discover` command that runs after `ready` (EX-D21, EX-D22), and the values fill `{found.<name>}` in `exports`. The process shim does this in JX-I23, and JX-I24 makes the load warning say to quote a value name that YAML reads as a boolean.

Source: the user's request during `P-C28`, on the observation that a `report` entry beside a `service` binding cannot work (`EX-D15` point 1). `EX-D15` point 1 is left as limited by `EX-D16`: until this change is settled, the process shim gives the described values back unchanged for a service binding and ignores a `report` beside `service` with a warning.

## Why

1. **A service may know a value only when it runs.** A Docker process that is given a dynamic port starts on a port that nobody knew beforehand. Other components need that port number in the reported capabilities of the service, so that a filter (`ES-D11`) can find it. A static `capabilities` map in the file cannot hold it.
2. **The report of a method binding does not fit.** `EX-D15` gives a binding a `report` command that runs after `start` with the described values and answers with the typed record (`ES-D28`). A service binding is the process that is started, and its launch is not a program of the contract. It has nothing to run as a command in the form of a method, and the contract of a service (`Service`) declares no typed record to answer with.
3. **A service binding is not specific to a kind of program.** It describes a launch, a ready check, a stop and exports (`EX-D8`) for any program: Docker is only an example. A solution that works for Docker alone (for example, reading the published port from `docker port`) would not serve another program.

## What to explore

1. **How the shim learns a run-time value.** The shim already fills placeholders such as `{port}` in `exports` (`EX-D4`, `JX-D4`). The same values may become reported capabilities, or something else may be needed.
2. **The form of a service report.** A command, a file that the process writes, a probe of a port, the output of the launch, or a value that the `ready` check collects.
3. **The typed record of the `Service` contract.** `ES-D28` says that a contract declares no report, and the typed record of the capabilities comes from the contract's schema. What the record of `Service` holds, and whether each service says its own capability names.
4. **When it is asked.** After `ready`, and again after a restart (`EO-D23`), and what the shim does with a service whose value changes while it runs.

## Not in this change

- The report of a method binding (`EX-D15`) and the Java interface (`JH-D43`), which `P-C28` settled.

## Questions to settle when accepted

1. *(done; by EX-D21)* How does the shim learn a value that a service only knows at run time (a dynamic port, an address)?
2. *(done; by EX-D21)* Is the report of a service a command, a file, a port probe or something else?
3. *(done; by EX-D21)* What is the typed record of the `Service` contract, given that `ES-D28` says a contract declares no report?
4. *(done; by EX-D21)* Does `EX-D16` stay as the rule for a service binding without a report, or does the new design replace it?
