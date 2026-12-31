# P-C36 Review the skip-with-warning decisions against the error rule

Summary: P-C36 Status: done Scope: project Desc: Review the approved decisions that skip or ignore a problem with a logged warning (the Tengri JAR shim ones are settled by `JT-D10`, the rest are open) against the error rule of EO-D38 (a fault in the programming or the configuration is an exception, a transient problem warns and retries), and write the decisions that change.

- *Created:* 2026-12-30
- *Spawned:* `EO-D47`, `JP-D19`, `EH-D13`, `JX-D13`, `EX-D23`, `JE-D8`, `JT-D13`, `JP-I23`, `JX-I27`, `JE-I15`, `JT-I17`, `ES-D39`, `EO-D48`, `JP-I24`, `JX-I28`, `JT-I18`
- *Outcome:* `ES-D39` and `EO-D48` (approved 2026-12-31, from the observations of the run) are implemented and recorded: a component whose capabilities break a contract rule is a failing candidate in all four shims (`JP-I24`, `JX-I28`, `JT-I18`), and a short contract id makes `discover` raise. The HTTP, process, Tengri JAR and embedded shims now raise the fault of a component in place of a skip or a logged warning (`JP-I23`, `JX-I27`, `JT-I17`, `JE-I15`, from `EO-D47`, `JP-D19`, `EH-D13`, `JX-D13`, `EX-D23`, `JE-D8`, `JT-D13`): a broken file or an auto start that fails is a failing candidate, a file with no usable id raises `DiscoverFailed`, an unreadable file is reported and reread, and a `report` beside `service` is refused. A second file or JAR with the same component id and contract id stays with `P-C39` point 1.

Source: the user's request of 2026-12-30, after the user gave the general rule that became the proposed `EO-D38` (while `P-C23` was settling what the Tengri JAR shim does with a broken component): create a separate change that reviews the decisions that say the opposite.

## Why

1. **A rule now says the opposite.** `EO-D38` (approved): a problem that shows a fault in the programming or the configuration is an exception, raised as early as it can be known, never a skip and never a warning in its place; only a problem that may be transient warns, retries and skips; a problem that cannot be told apart is a fault.
2. **Approved decisions skip or ignore with a logged warning** (`dq-design search "logged warning"`, 2026-12-30, rechecked 2026-12-31): sixteen when this change was written, and `EX-D22` point 2 has been added since. Most of them are about a malformed file or manifest, which is a fault. A few may be transient or deliberate.
3. **The first case is settled for the Tengri JAR shim** by `JT-D10` (approved; modifies `JT-D3`, `JT-D4`, `JT-D7`), from `P-C23` ("Direction on a broken component of a JAR"): a broken component that has a component id and a contract id stays listed and every start of it raises `ComponentFailed` with the cause; an error with no component to attach to is raised by `discover` (`DiscoverFailed`, `ES-D37`); an unreadable JAR is reported to the host and read again at the next scan. That pattern is the starting point for the others, because a `discover` that raised for any bad file would fail every start through the shim.
4. **Review of 2026-12-31.** The Tengri JAR rows below are closed: `JT-D10` covers `JT-D3`, `JT-D4` and `JT-D7`, and `JarShim` already treats a missing `-ContractId` of an `instance` entry as a malformed component (a failing candidate), so `JT-D9` only has stale words. `JH-D53` already replaced the warning of a failing close in the jar and embedded shims. `P-C29` is done, and `EX-D21` point 3 confirmed `EX-D16` after it. `P-C39` points 1, 5 and 6 may fall here.

## The decisions to review

Each line is the proposed first reading, to be confirmed one by one. "Fault" means an exception under `EO-D38` point 1.

| Decision | Where | What it says now | First reading |
|---|---|---|---|
| `JT-D3` | JAR shim | a component with a missing or malformed header, an unknown class, a class that does not implement the contract, a malformed capability is skipped | fault; settled by `JT-D10` (done) |
| `JT-D4` | JAR shim | a second JAR with the same component id, a component with no `ContractId`, a malformed config entry are skipped | fault; settled by `JT-D10` (done) |
| `JT-D7` | JAR shim | a class with no constructor that takes the config is skipped | fault; settled by `JT-D10` (done) |
| `JT-D9` | JAR shim | a config entry of kind `instance` with no `-ContractId` header makes the component be skipped | fault; the code already makes it a failing candidate under `JT-D10` point 1 ("a malformed header"). Only the words of `JT-D9` point 2 and of `JT-I12` are stale: a one-line decision that modifies `JT-D9` fixes them |
| `JP-D1` | HTTP shim | a malformed file is skipped, and the second file with one component id is skipped | fault; a file with an id is a failing candidate, a file with none makes `discover` raise |
| `JP-D5` | HTTP shim | a name in `defaults` that is no config entry is ignored | fault |
| `EH-D5` | HTTP binding | a file with no `binding` map is skipped | fault |
| `EH-D9` | HTTP binding | a bare `release` request, and a nested method with a parameter named `handle`, make the file be skipped | fault |
| `JX-D1` | process shim | a file that is not a component (no descriptor, or no `binding` map with `methods` or `service`) is skipped | to decide: a stray YAML file that was never meant as a component is not a fault (question 1) |
| `JX-D5` | process shim | a file with both `methods` and `service` is skipped | fault |
| `JX-D6` | process shim | a `cwd` placeholder that names a parameter, without `cwdFromParameter`, is skipped | fault |
| `EX-D5` | process binding | a placeholder of an optional parameter outside a group is skipped | fault |
| `EX-D9` | process binding | `error-if-nonempty` without `error`, and a `match` that is not a portable regex, are skipped | fault |
| `EX-D14` | process binding | a nested method with a parameter named `handle` is skipped | fault |
| `EX-D22` | process binding | a `{found.<name>}` outside `exports`, or a name that `discover.values` lacks, makes the shim skip the file (added after this change was written) | fault; as `EX-D5` |
| `EX-D16` | process binding | a `report` beside `service` is ignored with a warning and "not refused", on purpose; `P-C29` is done and `EX-D21` point 3 says it still stands | to decide: it was chosen against refusing, and reconfirmed after `P-C29`, but is a fault under the rule (question 2) |
| `JE-D3` | embedded shim | a failure of the auto start of a component, at `configShim` or when it is registered later, is a logged warning | to decide: a constructor that throws or an invalid config is a fault, a busy resource is not (question 3). `JH-D53` already changed the failing close, not the auto start |

## Gaps found while implementing `P-C23`

Three points moved here from `P-C39` on 2026-12-30, because they are about the error rule of `EO-D38` and the broken-component pattern of `JT-D10`. Each is what the code does now, and none is covered by an approved decision.

1. **A duplicate component id with the same contract id** is dropped with a warning. `JT-D10` point 1 says that the JAR that loses a duplicate component id is a failing candidate, but not which of the two JARs loses. `EO-D38` may make the duplicate a fault that raises. This is the `JT-D4` row of the table, with the case of one contract id.
2. **`DiscoverFailed` fails the whole acquire.** `JT-D10` point 2 makes `discover` raise `DiscoverFailed` for a malformed list of component ids or a missing `ContractId`, and the finder calls `discover` on every shim at each `acquire` that has to start something. So one such JAR fails every acquire through the shim, for every contract. `EO-D39` point 4 says that a shim that is not configured, or fails to authenticate, fails the call, and does not say whether `DiscoverFailed` does the same or is skipped and reported (`JH-D54`). This is the reason `P-C23` gave for keeping a broken component listed and not raising from `discover`.
3. **`-Interface` is optional in a manifest instance entry.** `JT-D11` marks only `-ContractId` as required for an entry of kind `instance`. Under `EO-D38` a missing `-Interface` is a fault if the shim needs the Java class of the contract (`JP-D14` has it for `requires`, because the host has only the contract id and the finder needs the class).

## What to explore

1. **The class of each case,** fault or transient, with the reason, written next to the decision.
2. **The shape of a raised error in a shim that reads a folder** (HTTP, process): the pattern of `P-C23`, where a file that gives a component id and a contract id stays listed as a failing candidate and every start raises, and a file that gives none makes `discover` raise. Whether the HTTP and process shims use the same new error on `discover` as the JAR shim (the error type is a decision of `P-C23`).
3. **The unreadable file or folder** (an I/O error while a file is being copied) as the transient case: reported to the host listener and looked at again at the next scan, as for the JAR shim.
4. **The other warnings in the code that are not in a decision** (for example the auto start in `JarShim`, the close of an object, the close of a class loader): classify them under `EO-D38`, and record the ones that are faults. They are found by `grep` for `Level.WARNING` in the shims, not by `dq-design search`.
5. **How the approved decisions change.** An approved decision changes only by a new decision. The likely form is one new decision for each subsystem (`JT`, `JP`, `EH`, `JX`, `EX`, `JE`) that modifies the decisions above, each of which gains `modified by <id>` when the user approves it.

## The design in brief

- **Depends on `EO-D38`** (approved by the user, 2026-12-30), and on `P-C23` for the pattern of the failing candidate and the new error of `discover`.
- **Then the records:** a decision for each subsystem that changes, and an implementation item for each, with the tests that expect a raise or a failing candidate in place of a skip (the existing tests of the shims that expect a skip change).

## Not in this change

- `EO-D38` itself: it is approved, and this change does not reopen it.
- The Tengri JAR shim's own handling of a broken component: `P-C23` and `JT-D10`. Only the stale words of `JT-D9` and the auto start of `JE-D3` and `JT-D5` remain here.
- The failing close of the jar and embedded shims: `JH-D53`.
- A warning that is correct under the rule (a transient problem): it stays.

## Answers (the user, 2026-12-31)

1. **A stray YAML file (`JX-D1`) is a fault.** A file with no component descriptor makes `discover` raise, as a manifest with no `ContractId` does in `JT-D10` point 2. A file that gives a component id but has a broken body stays a failing candidate. This holds for the HTTP and process shims.
2. **`EX-D16` is overridden.** A `report` beside `service` is refused: the file is a failing candidate when it gives an id, and every start raises `ComponentFailed` naming the `report` key. The "ignored with a logged warning" of `EX-D16` point 2 and `EX-D21` point 3 goes.
3. **An auto start that fails (`JE-D3` point 4, `JT-D5` point 3):** a fault (a constructor that throws, an invalid config) fails that component only. The component stays discoverable, every explicit start raises with the cause, and `configShim` and `build()` still succeed. A transient failure (a busy port or resource) warns and is tried again at the next start. Also a fault under this rule: `EmbeddedShim` register logs a warning and does not offer a component whose capabilities break the contract (`ES-D25` point 3), found by the `Level.WARNING` search.
4. **One shared decision, then a short one for each subsystem.** One decision states the failing-candidate and `discover`-raises pattern for a shim that reads a folder (as `JT-D10` does for the JAR shim). Each of `JP`, `EH`, `JX`, `EX` and `JE` gets a short decision that modifies its old ones and cites it.

Still to do: write these decisions and their implementation items (with the tests that now expect a raise or a failing candidate), then set the outcome of this change.

## Questions to settle when accepted

All four are answered above (2026-12-31). The decisions that record the answers, all approved by the user on 2026-12-31: question 1 in `EO-D47`, `JP-D19` and `JX-D13`; question 2 in `EX-D23`; question 3 in `JE-D8` and `JT-D13`; question 4 as the shape of the seven decisions (`EO-D47` is the shared one). The items: `JP-I23`, `JX-I27`, `JE-I15`, `JT-I17`.

1. *(done; by EO-D47, JP-D19, JX-D13)* Is a YAML file in a folder of the HTTP or process shim that has no component descriptor at all (`JX-D1`) a fault, or a file that was never meant for the shim and is ignored? The rule says a problem that cannot be told apart is a fault.
2. *(done; by EX-D23)* `EX-D16` point 2 chose to ignore a `report` beside `service` and not to refuse it. `P-C29` is done, and `EX-D21` point 3 kept the choice. Does the rule override it now?
3. *(done; by JE-D8, JT-D13)* Which failures of an auto start (`JE-D3`, `JT-D5`) are faults and which are transient, and does a fault fail `configShim` (and so `build()`) or only the instance?
4. *(done; by EO-D47)* Does each shim get its own new decision, or is one decision written that all of them cite?
