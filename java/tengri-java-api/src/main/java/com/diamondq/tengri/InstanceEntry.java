package com.diamondq.tengri;

import com.diamondq.tengri.shim.InstanceRef;

/**
 * A running instance and the instance that it runs (EO-D18 point 1, JH-D20 point 2).
 *
 * @param <T> the contract
 * @param ref the instance, with the instance id that the host made (JH-D19 point 3)
 * @param instance the instance that {@code resolve} of the shim gave (JH-D17)
 */
public record InstanceEntry<T>(InstanceRef ref, T instance) {
}
