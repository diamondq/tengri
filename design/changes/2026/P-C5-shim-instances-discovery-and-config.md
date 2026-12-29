# P-C5 Shim: instances, discovery and configuration

Summary: P-C5 Status: done Scope: project Desc: Rework the shim contract (`EO-D10`) so that a component is separate from its running instances, components are discovered, and the shim and each component are configured through described config entries, with capability values taken from the component's own contract.

- *Created:* 2026-12-27
- *Spawned:* `EO-D14`, `EO-D15`, `ES-D13`, `JH-I16`, `JH-I17`
- *Outcome:* The shim contract separates components from their instances and has discovery, two tiers of described configuration and capability values from the component's own contract (EO-D14, EO-D15, ES-D13). `Shim.yaml` is rewritten and commented (JH-I16), and the Java form with a fake-shim test is generated into the core API (JH-I17).

Source: the user's review of `Shim.yaml` (`tengri-schemas/src/main/resources/schemas/Shim.yaml`) on
2026-12-27, which found that the first version of the shim contract (`EO-D10`, `JH-I12`, `JH-I15`) lacks discovery,
configuration and a notion of a running instance.

## Why

The first shim contract starts, stops, restarts and hands over a `ComponentRef` that holds loose `settings`. It has no
way to find the components a shim offers, to say what a shim or a component needs to be configured with, or to tell two
runs of one component apart. A shim may also start instances on its own, which the host must be able to see. No shim is
required to keep long-term storage (`EO-D13`), so the contract must work without it.

## Direction already set

1. **Operations.** The shim contract has these methods, replacing the list of `EO-D10`:
   - `describeShim()` returns a `ShimConfigDescription`;
   - `configShim(config: ShimConfig)` configures the shim, and must be called before every other operation
     but `describeShim`;
   - `discover(seed?: text)` returns a `DiscoverResult`;
   - `describe(component: ComponentRef)` returns a `ComponentDescription`;
   - `start(component: ComponentRef, config: ComponentConfig)` returns an `InstanceRef`; the config is required, because no
     shim is assumed to keep long-term storage;
   - `stop(instance)`, `restart(instance)` and `reconfigure(instance, config: ComponentConfig)`;
   - `running()` returns the list of `InstanceRef` that run now, including any that the shim started without a
     `start` call.
2. **No `handOver`.** The shim asks the `ComponentFinder` for the shim to hand over to and calls it in the normal way,
   so the method (named in `ES-D12`) goes.
3. **No `isReady`.** `start` and `restart` return once the component is usable, and fail with `ComponentFailed` if it is not.
   Waiting, health and asynchronous start are left to a later change.
4. **Component and instance are separate.** A `ComponentRef` is `{componentId, contractId}`: the contract that the component
   implements, named as in the descriptor of `ES-D6`. A component implements one contract; a shim that finds an object
   with several presents separate components. An `InstanceRef` is `{instanceId, component: ComponentRef}`, and the
   `instanceId` alone identifies it. Starting a component twice gives two instances. A shim that needs a shim-level start
   or stop does it on its first instance and its last. `restart` keeps the instance id and the config.
5. **Discovery.** `DiscoverResult` is `{seed, components, removed, full}`. A call with the seed of an earlier result
   returns only the changes since then, with the components that are gone in `removed`. An unknown or stale seed gives a
   full result with `full` true. A shim that does not scan dynamically returns the same components every time, so there
   is no `scansComponents` capability.
6. **Two tiers of configuration.** A `ConfigEntryDescription` is `{name, description, type, required, secret, default}`.
   `ShimConfigDescription` and `ComponentDescription` each hold a list of them. `ShimConfig` and
   `ComponentConfig` hold the values as `settings: {text: text}`. The `settings` field leaves `ComponentRef`. A second call
   of `configShim` replaces the shim config for later starts, and the shim decides what happens to running instances.
7. **Capabilities come from the component's contract.** The YAML of a contract declares its capability names and types
   (`ES-D5`), and the shim contract declares none, so `placement` and `scansComponents` leave `Shim.yaml`.
   `ComponentDescription` holds the values only, as `{text: CapabilityValue}`, where a `CapabilityValue` has four optional
   fields (`flag`, `number`, `text`, `texts`) of which exactly one is set (the schema has no unions, `ES-D2`). The
   receiver checks each value against the contract of the component. The values are the ones of the descriptor
   (`ES-D6`, `ES-D11`), so they are known without starting the component. The placement stays hidden from the host
   (`EO-D3`).
8. **Errors.** `ComponentNotFound` (for `start` and `describe`), the new `InstanceNotFound` (with `instanceId`),
   `ComponentFailed` (its message covers reconfigure; it carries the instance id for an instance), `AuthenticationFailed`,
   and the new `ShimNotConfigured` and `ConfigInvalid` (with the entry name). `stop` of an instance that is already
   gone raises no error.

## Scope

- The new shape of `Shim.yaml`, and the types `ComponentRef`, `InstanceRef`, `ComponentConfig`, `ShimConfig`,
  `ConfigEntryDescription`, `ShimConfigDescription`, `ComponentDescription`, `CapabilityValue` and `DiscoverResult`.
- The decisions that change: `EO-D10` (the list of operations) and `ES-D12` (the name `handOver`), by a new decision
  that modifies or supersedes them.
- The generated Java of `tengri-java-core` (`com.diamondq.tengri.shim`), `manual/contract-schema-mappings.md` and the
  evidence of `JH-I12` and `JH-I15`.
- The tests: `ShimTest` (`eo_d10_*`, which relies on `isReady`), `FirstVersionProofTest` (which uses
  `ShimCapabilities` to prove generated capabilities, and needs another contract that has capabilities) and
  `SchemasModuleTest`.

## Not in this change

- Asynchronous start, readiness, health and waiting (a later change).
- Long-term storage of instances or config by a shim, and a method to list instances beyond `running()`.
- Leasing of heavy resources and the other later items of `EO-D13`.

## Questions to settle when accepted

1. *(done; by EO-D14)* Does the `ComponentRef` field `contractId` stand, as direction 4 has it, or should it be
   `contractName`? The user's word was `interface`, a reserved word (`ES-D3`); `contractId` follows `ES-D6`.
   Answer: `contractId`.
2. *(done; by EO-D15)* Is a second `configShim` call that replaces the config right (direction 6), or should it be an
   error once instances run? Answer: it replaces the config for later starts.
3. *(done; by EO-D15)* Is `ConfigEntryDescription.type` limited to the types of `ES-D5` (boolean, integer, text, list
   of text)? Answer: yes.
4. *(done; by EO-D15)* Does `describe(component)` need the shim to be configured, or can it be called before
   `configShim`? Answer: it needs it, as every operation but `describeShim` and `configShim` does.
