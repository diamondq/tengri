package com.diamondq.tengri.shim;

/**
 * The record DiscoverResult (ES-D2, JH-D12).
 */
public record DiscoverResult(java.lang.String seed, java.util.List<PluginRef> plugins, java.util.List<PluginRef> removed, boolean full) {
}
