package com.diamondq.tengri.shim;

/**
 * The record PluginInstance (ES-D2, JH-D12).
 */
public record PluginInstance(java.lang.String instanceId, PluginRef plugin, java.util.Map<java.lang.String, CapabilityValue> capabilities) {
}
