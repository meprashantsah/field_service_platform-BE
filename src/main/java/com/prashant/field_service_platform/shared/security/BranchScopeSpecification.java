package com.prashant.field_service_platform.shared.security;

import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/**
 * Restricts a query to the caller's branches. Every branch-owned repository query must include it,
 * so a record in another branch simply "does not exist" (404) for the caller.
 */
public final class BranchScopeSpecification {

  private BranchScopeSpecification() {}

  /** The entity needs a {@code branchId} attribute. An empty scope matches nothing. */
  public static <T> Specification<T> inBranches(Collection<UUID> branchIds) {
    return (root, query, builder) ->
        branchIds.isEmpty() ? builder.disjunction() : root.get("branchId").in(branchIds);
  }
}
