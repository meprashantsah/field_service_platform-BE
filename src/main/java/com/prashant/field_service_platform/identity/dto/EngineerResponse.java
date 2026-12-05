package com.prashant.field_service_platform.identity.dto;

import java.util.UUID;

/** An engineer who can be assigned in a branch. */
public record EngineerResponse(UUID id, String fullName) {}
