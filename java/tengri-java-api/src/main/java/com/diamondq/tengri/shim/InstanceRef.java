package com.diamondq.tengri.shim;

/**
 * The record InstanceRef (ES-D2, JH-D12).
 */
public record InstanceRef(java.lang.String instanceId, ComponentRef component, java.util.Map<java.lang.String, CapabilityValue> capabilities) {
}
