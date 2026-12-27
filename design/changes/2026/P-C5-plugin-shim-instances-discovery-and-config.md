# P-C5 Plugin shim: instances, discovery and configuration

Summary: P-C5 Status: done Scope: project Desc: Rework the plugin shim interface (`EO-D10`) so that a plugin is separate from its running instances, plugins are discovered, and the shim and each plugin are configured through described config entries, with capability values taken from the plugin's own interface.

- *Created:* 2026-12-27
- *Spawned:* `EO-D14`, `EO-D15`, `ES-D13`, `JH-I16`, `JH-I17`
- *Outcome:* The plugin shim interface separates plugins from their instances and has discovery, two tiers of described configuration and capability values from the plugin's own interface (EO-D14, EO-D15, ES-D13). `PluginShim.yaml` is rewritten and commented (JH-I16), and the Java form with a fake-shim test is generated into the core API (JH-I17).

Source: the user's review of `PluginShim.yaml` (`tengri-interfaces/src/main/resources/schemas/PluginShim.yaml`) on
2026-12-27, which found that the first version of the shim interface (`EO-D10`, `JH-I12`, `JH-I15`) lacks discovery,
configuration and a notion of a running instance.

## Why

The first shim interface starts, stops, restarts and hands over a `PluginRef` that holds loose `settings`. It has no
way to find the plugins a shim offers, to say what a shim or a plugin needs to be configured with, or to tell two
runs of one plugin apart. A shim may also start instances on its own, which the host must be able to see. No shim is
required to keep long-term storage (`EO-D13`), so the interface must work without it.

## Direction already set

1. **Operations.** The shim interface has these methods, replacing the list of `EO-D10`:
   - `describeShim()` returns a `PluginShimConfigDescription`;
   - `configShim(config: PluginShimConfig)` configures the shim, and must be called before every other operation
     but `describeShim`;
   - `discover(seed?: text)` returns a `DiscoverResult`;
   - `describe(plugin: PluginRef)` returns a `PluginDescription`;
   - `start(plugin: PluginRef, config: PluginConfig)` returns a `PluginInstance`; the config is required, because no
     shim is assumed to keep long-term storage;
   - `stop(instance)`, `restart(instance)` and `reconfigure(instance, config: PluginConfig)`;
   - `running()` returns the list of `PluginInstance` that run now, including any that the shim started without a
     `start` call.
2. **No `handOver`.** The shim asks the `TengriProvider` for the shim to hand over to and calls it in the normal way,
   so the method (named in `ES-D12`) goes.
3. **No `isReady`.** `start` and `restart` return once the plugin is usable, and fail with `PluginFailed` if it is not.
   Waiting, health and asynchronous start are left to a later change.
4. **Plugin and instance are separate.** A `PluginRef` is `{pluginId, interfaceId}`: the interface that the plugin
   implements, named as in the descriptor of `ES-D6`. A plugin implements one interface; a shim that finds an object
   with several presents separate plugins. A `PluginInstance` is `{instanceId, plugin: PluginRef}`, and the
   `instanceId` alone identifies it. Starting a plugin twice gives two instances. A shim that needs a shim-level start
   or stop does it on its first instance and its last. `restart` keeps the instance id and the config.
5. **Discovery.** `DiscoverResult` is `{seed, plugins, removed, full}`. A call with the seed of an earlier result
   returns only the changes since then, with the plugins that are gone in `removed`. An unknown or stale seed gives a
   full result with `full` true. A shim that does not scan dynamically returns the same plugins every time, so there
   is no `scansPlugins` capability.
6. **Two tiers of configuration.** A `ConfigEntryDescription` is `{name, description, type, required, secret, default}`.
   `PluginShimConfigDescription` and `PluginDescription` each hold a list of them. `PluginShimConfig` and
   `PluginConfig` hold the values as `settings: {text: text}`. The `settings` field leaves `PluginRef`. A second call
   of `configShim` replaces the shim config for later starts, and the shim decides what happens to running instances.
7. **Capabilities come from the plugin's interface.** The YAML of an interface declares its capability names and types
   (`ES-D5`), and the plugin shim interface declares none, so `placement` and `scansPlugins` leave `PluginShim.yaml`.
   `PluginDescription` holds the values only, as `{text: CapabilityValue}`, where a `CapabilityValue` has four optional
   fields (`flag`, `number`, `text`, `texts`) of which exactly one is set (the schema has no unions, `ES-D2`). The
   receiver checks each value against the interface of the plugin. The values are the ones of the descriptor
   (`ES-D6`, `ES-D11`), so they are known without starting the plugin. The placement stays hidden from the host
   (`EO-D3`).
8. **Errors.** `PluginNotFound` (for `start` and `describe`), the new `PluginInstanceNotFound` (with `instanceId`),
   `PluginFailed` (its message covers reconfigure; it carries the instance id for an instance), `AuthenticationFailed`,
   and the new `ShimNotConfigured` and `ConfigInvalid` (with the entry name). `stop` of an instance that is already
   gone raises no error.

## Scope

- The new shape of `PluginShim.yaml`, and the types `PluginRef`, `PluginInstance`, `PluginConfig`, `PluginShimConfig`,
  `ConfigEntryDescription`, `PluginShimConfigDescription`, `PluginDescription`, `CapabilityValue` and `DiscoverResult`.
- The decisions that change: `EO-D10` (the list of operations) and `ES-D12` (the name `handOver`), by a new decision
  that modifies or supersedes them.
- The generated Java of `tengri-java-core` (`com.diamondq.tengri.shim`), `manual/interface-schema-mappings.md` and the
  evidence of `JH-I12` and `JH-I15`.
- The tests: `PluginShimTest` (`eo_d10_*`, which relies on `isReady`), `FirstVersionProofTest` (which uses
  `PluginShimCapabilities` to prove generated capabilities, and needs another interface that has capabilities) and
  `InterfacesModuleTest`.

## Not in this change

- Asynchronous start, readiness, health and waiting (a later change).
- Long-term storage of instances or config by a shim, and a method to list instances beyond `running()`.
- Leasing of heavy resources and the other later items of `EO-D13`.

## Questions to settle when accepted

1. *(done; by EO-D14)* Does the `PluginRef` field `interfaceId` stand, as direction 4 has it, or should it be
   `interfaceName`? The user's word was `interface`, a reserved word (`ES-D3`); `interfaceId` follows `ES-D6`.
   Answer: `interfaceId`.
2. *(done; by EO-D15)* Is a second `configShim` call that replaces the config right (direction 6), or should it be an
   error once instances run? Answer: it replaces the config for later starts.
3. *(done; by EO-D15)* Is `ConfigEntryDescription.type` limited to the types of `ES-D5` (boolean, integer, text, list
   of text)? Answer: yes.
4. *(done; by EO-D15)* Does `describe(plugin)` need the shim to be configured, or can it be called before
   `configShim`? Answer: it needs it, as every operation but `describeShim` and `configShim` does.
