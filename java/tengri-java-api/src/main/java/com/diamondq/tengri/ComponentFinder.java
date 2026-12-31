package com.diamondq.tengri;

import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.InstanceRef;
import java.util.List;
import java.util.Optional;

/**
 * The finder of one contract (EO-D9, EO-D18, JH-D14, JH-D20). It is a host API and not a schema contract:
 * this Java interface is the reference that the finders of other languages follow (EO-D16). The contract
 * carries {@link Contract}, and the finder matches the contract id of a component to its value.
 *
 * @param <T> the contract
 */
public interface ComponentFinder<T> {

  /**
   * Finds the running instances of the contract whose capability values match the filter (EO-D18 point 1). It starts
   * nothing. The list is a snapshot of what runs when the method is called. A null or blank filter matches every
   * running instance, in the order of the shims (EO-D21 points 1 and 2).
   *
   * @param filter the capability filter (ES-D11), such as {@code (&(gpu=true)(version>=2))}, or null or blank for
   *        every instance
   * @return a new list of the matching instances, empty when none match
   * @throws TengriInvalidCallException when the filter is a malformed filter
   */
  List<InstanceEntry<T>> find(String filter);

  /**
   * The same as {@link #acquire(String, StartPolicy, ComponentConfig)} with an empty config.
   *
   * @param filter the capability filter (ES-D11), or null or blank to match everything (EO-D21)
   * @param policy the start policy
   * @return the instance, or empty when nothing matched
   * @throws TengriInvalidCallException when the policy is null or the filter is a malformed filter
   * @throws TengriException when a start fails
   */
  Optional<InstanceEntry<T>> acquire(String filter, StartPolicy policy);

  /**
   * Gets one instance (EO-D18 point 2). {@link StartPolicy#NEVER} gives the first running match; {@link StartPolicy#ALWAYS}
   * starts a new instance of the first component whose values match; {@link StartPolicy#IF_NONE} gives the first running
   * match, or else starts one. A running instance is returned with the config it has, and {@code config} is used only
   * for a start. The host checks the config before a start (JH-D18). A null or blank filter matches every component and
   * every instance (EO-D21 point 3), so {@link StartPolicy#ALWAYS} starts the first component of the contract.
   *
   * @param filter the capability filter (ES-D11), or null or blank to match everything
   * @param policy the start policy
   * @param config the config for a start
   * @return the instance, or empty when nothing matched
   * @throws TengriInvalidCallException when the policy or the config is null or the filter is a malformed filter
   * @throws TengriException when a start fails, or when the config lacks a required entry (the cause is a
   *         {@link com.diamondq.tengri.shim.ConfigInvalidException} that names the entry)
   */
  Optional<InstanceEntry<T>> acquire(String filter, StartPolicy policy, ComponentConfig config);

  /**
   * Stops an instance through the shim that made it, and no other instance with it (EO-D18 point 4, JH-D40
   * point 1, JH-D19 point 3, EO-D35 point 3). An instance that is gone, or whose shim is not known, raises no error
   * (EO-D14 point 4). Only the {@link InstanceRef} of the entry is used.
   *
   * @param instance the instance of this contract
   * @throws TengriInvalidCallException when the instance is null, or is an instance of another contract (JH-D40 point 3)
   * @throws TengriException when the shim fails to stop it
   */
  void stop(InstanceEntry<T> instance);

  /**
   * Changes the config of a running instance (JH-D40 point 1, JH-D19 point 4). The host checks the config against the
   * entries that {@code describe} gives for the component (JH-D18) and then calls the shim that made the instance. Only
   * the {@link InstanceRef} of the entry is used, and the instance that the host holds stays the same (JH-D40 point 2).
   *
   * @param instance the instance of this contract
   * @param config the new config
   * @throws TengriInvalidCallException when an argument is null, or the instance is an instance of another contract
   *         (JH-D40 point 3)
   * @throws TengriException when the config lacks a required entry (the cause is a
   *         {@link com.diamondq.tengri.shim.ConfigInvalidException} that names it, and the shim is not called), when
   *         the instance is not found, or when the shim fails
   */
  void reconfigure(InstanceEntry<T> instance, ComponentConfig config);

  /**
   * Restarts a running instance (EO-D44, JH-D66 point 3). The old object is closed at once and the call does not wait for
   * the calls that still run; a call that had begun stays on the old object, so {@code close()} of the component may run
   * while a call is still running. The shim makes the new object with the config that it holds for the instance: the
   * host passes no config, fills nothing and acquires or starts no provider (JH-D71). The proxy that the caller holds
   * stays the same (JH-D41). Through the finder of a handle only an instance that the handle started, or that was handed
   * over to it, can be restarted (EO-D41 point 1); the finder of the host restarts any instance.
   *
   * @param instance the instance of this contract
   * @throws TengriInvalidCallException when the instance is null, is an instance of another contract, or is one that the
   *         handle of this finder does not control
   * @throws TengriException when the instance is not found, or when the shim fails (the cause is the error of the shim)
   */
  void restart(InstanceEntry<T> instance);

  /**
   * Lists the components of the contract, running or not, with the description of each (EO-D46, JH-D66 point 3). It
   * starts nothing and does not say whether an instance runs. A null or blank filter lists every component; any other
   * filter is the capability filter (ES-D11) applied to the described values of each component, as {@code acquire}
   * applies it. The order is the shims in order, then the components of a shim by their ids (EO-D39 point 1).
   * {@code describe} runs once for each component at each call, with no cache. A component that cannot be described
   * is left out and reported to the host listener (EO-D46 point 4, JH-D54).
   *
   * @param filter the capability filter (ES-D11), or null or blank for every component
   * @return a new list of the components, empty when none match
   * @throws TengriInvalidCallException when the filter is a malformed filter
   * @throws TengriException when a shim cannot discover its components (the cause is the error of the shim), is not
   *         configured, or fails to authenticate
   */
  List<ComponentEntry> components(String filter);

  /**
   * Gives the instance of an instance of this contract that the host knows (JH-D40 point 4,
   * JH-D31 point 2). It is {@link Tengri#instanceOf(Object)} limited to this contract.
   *
   * @param component an instance, or null
   * @return its instance, or empty when the host does not know it or it is of another contract
   */
  Optional<InstanceEntry<T>> instanceOf(Object component);
}
