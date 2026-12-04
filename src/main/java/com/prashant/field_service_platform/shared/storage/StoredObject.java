package com.prashant.field_service_platform.shared.storage;

import org.jspecify.annotations.Nullable;

/** Facts the store reports about a file. */
public record StoredObject(long sizeBytes, @Nullable String contentType) {}
