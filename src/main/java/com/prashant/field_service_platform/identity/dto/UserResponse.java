package com.prashant.field_service_platform.identity.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A user as the administrator sees them: no password hash, and only grants in the admin's branches.
 */
public record UserResponse(
    UUID id,
    String email,
    String fullName,
    @Nullable String phone,
    String status,
    Instant createdAt,
    @Nullable Instant lastLoginAt,
    List<GrantResponse> grants) {

  public record GrantResponse(
      UUID id, UUID branchId, String branchCode, String branchName, String role) {}
}
