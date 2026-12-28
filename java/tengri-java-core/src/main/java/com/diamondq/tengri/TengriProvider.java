package com.diamondq.tengri;

import com.diamondq.tengri.shim.PluginConfig;
import com.diamondq.tengri.shim.PluginInstance;
import java.util.List;
import java.util.Optional;

/**
 * The provider of one plugin interface (EO-D9, EO-D18, JH-D14, JH-D20). It is a host API and not a schema interface:
 * this Java interface is the reference that the providers of other languages follow (EO-D16). The plugin interface
 * carries {@link TengriInterface}, and the provider matches the interface id of a plugin to its value.
 *
 * @param <T> the plugin interface
 */
public interface TengriProvider<T> {

  /**
   * Finds the running instances of the interface whose capability values match the criteria (EO-D18 point 1). It starts
   * nothing. The list is a snapshot of what runs when the method is called. A null or blank criteria matches every
   * running instance, in the order of the shims (EO-D21 points 1 and 2).
   *
   * @param criteria the capability filter (ES-D11), such as {@code (&(gpu=true)(version>=2))}, or null or blank for
   *        every instance
   * @return a new list of the matching instances, empty when none match
   * @throws TengriInvalidCallException when the criteria is a malformed filter
   */
  List<TengriInstance<T>> find(String criteria);

  /**
   * The same as {@link #get(String, StartPolicy, PluginConfig)} with an empty config.
   *
   * @param criteria the capability filter (ES-D11), or null or blank to match everything (EO-D21)
   * @param policy the start policy
   * @return the instance, or empty when nothing matched
   * @throws TengriInvalidCallException when the policy is null or the criteria is a malformed filter
   * @throws TengriException when a start fails
   */
  Optional<TengriInstance<T>> get(String criteria, StartPolicy policy);

  /**
   * Gets one instance (EO-D18 point 2). {@link StartPolicy#NEVER} gives the first running match; {@link StartPolicy#ALWAYS}
   * starts a new instance of the first plugin whose values match; {@link StartPolicy#IF_NONE} gives the first running
   * match, or else starts one. A running instance is returned with the config it has, and {@code config} is used only
   * for a start. The host checks the config before a start (JH-D18). A null or blank criteria matches every plugin and
   * every instance (EO-D21 point 3), so {@link StartPolicy#ALWAYS} starts the first plugin of the interface.
   *
   * @param criteria the capability filter (ES-D11), or null or blank to match everything
   * @param policy the start policy
   * @param config the config for a start
   * @return the instance, or empty when nothing matched
   * @throws TengriInvalidCallException when the policy or the config is null or the criteria is a malformed filter
   * @throws TengriException when a start fails, or when the config lacks a required entry (the cause is a
   *         {@link com.diamondq.tengri.shim.ConfigInvalidException} that names the entry)
   */
  Optional<TengriInstance<T>> get(String criteria, StartPolicy policy, PluginConfig config);

  /**
   * Stops an instance (EO-D18 point 4). An instance that is gone raises no error.
   *
   * @param instance the instance, which is named by its instance id alone
   * @throws TengriInvalidCallException when the instance is null
   * @throws TengriException when the shim fails to stop it
   */
  void stop(PluginInstance instance);
}
