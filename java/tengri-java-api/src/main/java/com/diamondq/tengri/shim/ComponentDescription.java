package com.diamondq.tengri.shim;

/**
 * The record ComponentDescription (ES-D2, JH-D12).
 */
public record ComponentDescription(ComponentRef component, java.util.List<ConfigEntryDescription> entries, java.util.Map<java.lang.String, CapabilityValue> capabilities) {
}
