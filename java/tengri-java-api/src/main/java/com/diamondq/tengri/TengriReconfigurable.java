package com.diamondq.tengri;

import com.diamondq.tengri.shim.ComponentConfig;

/**
 * An instance that can take a new config in place (JH-D42 point 1).
 *
 * <p>
 * An instance may implement this contract next to its contract. {@code reconfigure} of the instance then
 * checks and fills the config (JH-D18, EO-D19) and calls {@link #reconfigure(ComponentConfig)} on the object, with no swap
 * and no wait: the object handles its own concurrent calls, and stays consistent when the method throws (JH-D42 points 2
 * and 5). The shim asks {@code capabilities} and stops the children afterwards. An instance that does not implement
 * it is replaced by a new object that its constructor or factory makes with the new config (JH-D42 point 3).
 *
 * <p>
 * The contract is not a contract and has no schema. The caller of the component never sees it: the stable proxy
 * (JH-D41) implements the contract only, and the shim asks the real object behind it ({@link TengriProxy#unwrap}).
 */
public interface TengriReconfigurable {

  /**
   * Takes the new config. The config has been checked and filled by the host.
   *
   * @param config the new config
   * @throws Exception when the object cannot take it; the instance then keeps its old config (JH-D42 point 5)
   */
  void reconfigure(ComponentConfig config) throws Exception;
}
