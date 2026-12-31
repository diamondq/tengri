package com.diamondq.tengri.common;

/**
 * The record ConfigEntryDescription (ES-D2, JH-D12).
 *
 * @param defaultValue optional, may be null
 * @param contractId optional, may be null
 * @param filter optional, may be null
 * @param shared optional, may be null
 */
public record ConfigEntryDescription(java.lang.String name, java.lang.String description, ConfigEntryKind kind, boolean required, boolean secret, java.lang.@org.jspecify.annotations.Nullable String defaultValue, java.lang.@org.jspecify.annotations.Nullable String contractId, java.lang.@org.jspecify.annotations.Nullable String filter, java.lang.@org.jspecify.annotations.Nullable Boolean shared) {
}
