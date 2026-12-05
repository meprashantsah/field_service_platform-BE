package com.prashant.field_service_platform.identity.facade;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Public API of the identity module. */
public interface IdentityFacade {

  /** True when this active user holds the permission through a role granted in that branch. */
  boolean holdsPermission(UUID userId, UUID branchId, String permission);

  /**
   * Active users who hold the permission in that branch, by name. The caller checks branch scope.
   */
  List<UserView> findUsersWith(UUID branchId, String permission);

  /** Names of several users at once, e.g. the engineers shown on a list of jobs. */
  List<UserView> getUsers(Collection<UUID> userIds);
}
