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
   * Stops an instance (EO-D18 point 4). An instance that is gone raises no error.
   *
   * @param instance the instance, which is named by its instance id alone
   * @throws TengriInvalidCallException when the instance is null
   * @throws TengriException when the shim fails to stop it
   */
  void stop(InstanceRef instance);
}
