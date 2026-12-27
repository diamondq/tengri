package com.diamondq.tengri.shim;

/**
 * The record PluginDescription (ES-D2, JH-D12).
 */
public record PluginDescription(PluginRef plugin, java.util.List<ConfigEntryDescription> entries, java.util.Map<java.lang.String, CapabilityValue> capabilities) {
}
