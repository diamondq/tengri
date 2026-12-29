package com.diamondq.tengri.shim;

/**
 * The record DiscoverResult (ES-D2, JH-D12).
 */
public record DiscoverResult(java.lang.String seed, java.util.List<ComponentRef> components, java.util.List<ComponentRef> removed, boolean full) {
}
