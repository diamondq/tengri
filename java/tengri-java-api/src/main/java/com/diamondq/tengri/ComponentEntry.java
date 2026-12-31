package com.diamondq.tengri;

import com.diamondq.tengri.shim.ComponentDescription;
import com.diamondq.tengri.shim.ComponentRef;

/**
 * A component of a contract, running or not, with its description (EO-D46 point 1, JH-D66 point 2).
 *
 * @param ref the component: its component id and its contract id
 * @param description what {@code describe} of the shim gave for it: its config entries and its capability values
 */
public record ComponentEntry(ComponentRef ref, ComponentDescription description) {
}
