package com.prashant.field_service_platform.shared.security;

import com.prashant.field_service_platform.shared.error.UnauthenticatedException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The logged-in user as the rest of the app sees it: what they hold in each branch. Loaded from the
 * database on every request, so role changes apply immediately.
 */
public record CurrentUser(UUID userId, String fullName, Map<UUID, BranchAccess> branches) {

  /** Roles held in one branch and the permissions those roles carry. */
  public record BranchAccess(Set<String> roles, Set<String> permissions) {}

  /** Branches where the user's role grants this permission (use it to scope every query). */
  public Set<UUID> branchesWith(String permission) {
    return branches.entrySet().stream()
        .filter(entry -> entry.getValue().permissions().contains(permission))
        .map(Map.Entry::getKey)
        .collect(Collectors.toUnmodifiableSet());
  }

  /** All permissions across branches; used for the "may call this endpoint at all" check. */
  public Set<String> permissions() {
    return branches.values().stream()
        .flatMap(access -> access.permissions().stream())
        .collect(Collectors.toUnmodifiableSet());
  }

  public static Optional<CurrentUser> currentIfPresent() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getPrincipal() instanceof CurrentUser user) {
      return Optional.of(user);
    }
    return Optional.empty();
  }

  public static CurrentUser current() {
    return currentIfPresent()
        .orElseThrow(
            () -> new UnauthenticatedException("UNAUTHENTICATED", "Authentication is required."));
  }
}
