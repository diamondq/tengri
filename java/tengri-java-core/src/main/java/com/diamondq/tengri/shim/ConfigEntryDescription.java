package com.diamondq.tengri.shim;

/**
 * The record ConfigEntryDescription (ES-D2, JH-D12).
 */
public record ConfigEntryDescription(java.lang.String name, java.lang.String description, ConfigEntryKind kind, boolean required, boolean secret, java.lang.String defaultValue) {
}
