package com.diamondq.tengri.shim;

/**
 * The record InstanceRef (ES-D2, JH-D12).
 *
 * @param parentInstanceId optional, may be null
 */
public record InstanceRef(java.lang.String instanceId, ComponentRef component, java.util.Map<java.lang.String, CapabilityValue> capabilities, java.lang.@org.jspecify.annotations.Nullable String parentInstanceId) {
}
