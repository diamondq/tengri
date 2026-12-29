# P-C25 Keep the plugin object of a Java instance stable across a reconfigure

Summary: P-C25 Status: done Scope: JH Desc: Make the plugin object that a Java host holds for an instance one stable proxy, so that a reconfigure that makes a new real object behind it does not leave the host with a stale object.

- *Created:* 2026-12-29
- *Spawned:* `JH-D41`, `JH-D42`, `JH-I56`, `JT-I8`, `JE-I8`
- *Outcome:* `JH-I56` (the stable proxy for every plugin interface, its three states, the wait and `TengriReconfigurable`), `JE-I8` (the embedded shim) and `JT-I8` (the Tengri JAR shim) are done. A host now keeps one proxy per instance across `restart` and `reconfigure`. The HTTP and process shims keep a guard that returns the real object for an interface that is not marked, as they have no in-place swap.

Source: the user's question while `P-C20` was accepted, whether `reconfigure` should return a new `TengriInstance`, and the user's choice of the stable object over a returned instance.

## Why

1. **A reconfigure replaces the object today.** The jar and embedded shims end `reconfigure` in `replace(...)`: a new real object, a new proxy (or the raw object, for an interface that is not marked and has no `any`), and the old object is closed (`JT-D7`). `jt_d7_reconfigure_makes_a_new_object_and_a_failed_one_keeps_the_old` asserts `assertNotSame` on what `resolve` gives before and after.
2. **A held object goes stale.** `TengriProxy.Handler` has a final `target`, and its `alive` test (`mInstances.get(id) == inst`) stays true after a reconfigure, so a call on the old proxy goes on to the old, closed target and raises no `IllegalStateException`. A `TengriInstance<T>` that a host holds keeps that old object.
3. **The instance id is already the identity.** The HTTP and process shims make their object once and keep it across a reconfigure, so a host never sees a replaced object there. The jar and embedded shims should behave the same for the host.

## The design in brief

- **One proxy for the life of an instance.** The in-JVM shims (the jar and embedded shims) give the host one proxy per instance. `reconfigure` and `restart` swap the real target behind it and close the old object; the proxy, the `TengriInstance` and the instance id do not change.
- **The proxy is for every interface.** Today `TengriProxy.wrap` refuses an interface that is neither marked `@TengriReturnsPlugin` nor has an `any`, and the shims give the raw object for such an interface. The stable proxy needs one for every plugin interface.
- **In place, or close first.** An object may implement `TengriReconfigurable`, and `reconfigure` then calls it on the
  existing object, so a plugin that holds a port keeps it. Any other object is replaced, new first. `restart` closes the
  old object before it makes the new one, and a call on the proxy waits for a short time during the gap (`JH-D41`,
  `JH-D42`).
- **Records.** It modifies `JT-D7` (a new object on reconfigure and restart), `JH-D31` point 3 (the proxy, now for every interface) and the places that count on `TengriProxy.unwrap` and the identity of a plugin object (`EO-D26`, `JH-D34` point 3).
- **Affected code:** `TengriProxy` (a swappable target, `wrap` for every interface, `unwrap`), `PluginChildren.wrap`, `TengriImpl.knownInstance` (it matches objects through `unwrap`), the `replace` of `JarPluginShim` and the embedded shim, and about 40 identity assertions in 15 test files, with `jt_d7_*` changing from `assertNotSame` to `assertSame`.

## Not in this change

- The HTTP and process shims, which already keep their object.
- Moving `stop` and `reconfigure` to the provider (`P-C20`), which waits for this change so that `reconfigure` can return nothing.

## Questions to settle when accepted

1. *(done; by JH-D41)* Does every Java shim (jar, embedded) hand out the stable proxy for every plugin interface, including one that is neither marked nor has an `any`, or only for an interface that needs it?
2. *(done; by JH-D41)* What happens to a call that runs on the old target while `reconfigure` swaps it: does the swap wait for it, does the call finish on the old object, or does the old object close at once?
3. *(done; by JH-D42)* Does the old object close before or after the new one answers `capabilities`, and does a failed construction still keep the old object and config (`JT-D7` point 3)?
4. *(done; by JH-D41)* Does a call on the proxy during the swap block until the swap ends, or run on the old target?
