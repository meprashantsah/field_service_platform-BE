package com.prashant.field_service_platform.identity.repository;

import com.prashant.field_service_platform.identity.UserView;
import com.prashant.field_service_platform.shared.security.CurrentUser.BranchAccess;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads what a user holds in each branch: the roles and the permissions those roles carry. */
@Repository
@RequiredArgsConstructor
public class GrantLookup {

  private final JdbcClient jdbc;

  public Map<UUID, BranchAccess> findBranchAccess(UUID userId) {
    Map<UUID, Set<String>> roles = new HashMap<>();
    Map<UUID, Set<String>> permissions = new HashMap<>();
    jdbc.sql(
            """
            SELECT g.branch_id, r.code AS role_code, rp.permission_code
            FROM identity_user_branch_grant g
            JOIN identity_role r ON r.id = g.role_id
            LEFT JOIN identity_role_permission rp ON rp.role_id = r.id
            WHERE g.user_id = :userId
            """)
        .param("userId", userId)
        .query(rs -> {
          UUID branchId = rs.getObject("branch_id", UUID.class);
          roles.computeIfAbsent(branchId, id -> new HashSet<>()).add(rs.getString("role_code"));
          Set<String> branchPermissions =
              permissions.computeIfAbsent(branchId, id -> new HashSet<>());
          String permission = rs.getString("permission_code");
          if (permission != null) {
            branchPermissions.add(permission);
          }
        });
    Map<UUID, BranchAccess> result = new HashMap<>();
    roles.forEach((branchId, branchRoles) ->
        result.put(
            branchId,
            new BranchAccess(Set.copyOf(branchRoles), Set.copyOf(permissions.get(branchId)))));
    return Map.copyOf(result);
  }

  /** Active users whose role in the branch carries the permission (a picker, so capped). */
  public List<UserView> findUsersHolding(UUID branchId, String permission) {
    return jdbc.sql(
            """
            SELECT DISTINCT u.id, u.full_name
            FROM identity_user u
            JOIN identity_user_branch_grant g ON g.user_id = u.id
            JOIN identity_role_permission rp ON rp.role_id = g.role_id
            WHERE g.branch_id = :branchId AND rp.permission_code = :permission
              AND u.status = 'ACTIVE'
            ORDER BY u.full_name, u.id
            LIMIT 200
            """)
        .param("branchId", branchId)
        .param("permission", permission)
        .query((rs, row) -> new UserView(rs.getObject("id", UUID.class), rs.getString("full_name")))
        .list();
  }
}
