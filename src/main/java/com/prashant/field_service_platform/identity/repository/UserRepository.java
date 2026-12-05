package com.prashant.field_service_platform.identity.repository;

import com.prashant.field_service_platform.identity.domain.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Users and their branch grants (a grant is part of the user). Grants are plain SQL: they join the
 * role tables and are written and read in the shape the admin screens need.
 */
public interface UserRepository extends JpaRepository<User, UUID> {

  /** A user as an administrator sees them. */
  interface UserRow {
    UUID getId();

    String getEmail();

    String getFullName();

    @Nullable String getPhone();

    String getStatus();

    Instant getCreatedAt();

    @Nullable Instant getLastLoginAt();
  }

  interface GrantRow {
    UUID getId();

    UUID getUserId();

    UUID getBranchId();

    String getRoleCode();
  }

  /** One role of a user in one branch, with one permission that role carries (if any). */
  interface AccessRow {
    UUID getBranchId();

    String getRoleCode();

    @Nullable String getPermissionCode();
  }

  interface PickerRow {
    UUID getId();

    String getFullName();
  }

  String USER_COLUMNS =
      "u.id AS \"id\", u.email AS \"email\", u.full_name AS \"fullName\", u.phone AS \"phone\","
          + " u.status AS \"status\", u.created_at AS \"createdAt\","
          + " u.last_login_at AS \"lastLoginAt\"";

  // ---------------------------------------------------------------- users

  /** Matches the unique index on lower(email). */
  @Query("select u from User u where lower(u.email) = lower(:email)")
  Optional<User> findByEmail(@Param("email") String email);

  /** Row lock, so concurrent access changes for one person are applied one at a time. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where u.id = :id")
  Optional<User> findForUpdate(@Param("id") UUID id);

  // ---------------------------------------------------------------- the administrator's view:
  // only people holding a role in the administrator's own branches

  @Query(
      nativeQuery = true,
      value =
          "SELECT "
              + USER_COLUMNS
              + " FROM identity_user u WHERE EXISTS (SELECT 1 FROM identity_user_branch_grant g"
              + " WHERE g.user_id = u.id AND g.branch_id IN (:scope))"
              + " ORDER BY lower(u.full_name), u.id LIMIT :limit OFFSET :offset")
  List<UserRow> findVisible(
      @Param("scope") Collection<UUID> scope,
      @Param("limit") int limit,
      @Param("offset") long offset);

  @Query(
      nativeQuery = true,
      value =
          "SELECT count(*) FROM identity_user u WHERE EXISTS (SELECT 1"
              + " FROM identity_user_branch_grant g"
              + " WHERE g.user_id = u.id AND g.branch_id IN (:scope))")
  long countVisible(@Param("scope") Collection<UUID> scope);

  @Query(
      nativeQuery = true,
      value =
          "SELECT "
              + USER_COLUMNS
              + " FROM identity_user u WHERE u.id = :id AND EXISTS (SELECT 1"
              + " FROM identity_user_branch_grant g"
              + " WHERE g.user_id = u.id AND g.branch_id IN (:scope))")
  Optional<UserRow> findVisibleById(
      @Param("id") UUID userId, @Param("scope") Collection<UUID> scope);

  // ---------------------------------------------------------------- grants

  /** The grants of these users that lie inside the scope. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT g.id AS "id", g.user_id AS "userId", g.branch_id AS "branchId",
                 r.code AS "roleCode"
          FROM identity_user_branch_grant g
          JOIN identity_role r ON r.id = g.role_id
          WHERE g.user_id IN (:userIds) AND g.branch_id IN (:scope)
          ORDER BY g.created_at, g.id
          """)
  List<GrantRow> findGrants(
      @Param("userIds") Collection<UUID> userIds, @Param("scope") Collection<UUID> scope);

  @Query(
      nativeQuery = true,
      value =
          """
          SELECT g.id AS "id", g.user_id AS "userId", g.branch_id AS "branchId",
                 r.code AS "roleCode"
          FROM identity_user_branch_grant g
          JOIN identity_role r ON r.id = g.role_id
          WHERE g.id = :id
          """)
  Optional<GrantRow> findGrant(@Param("id") UUID grantId);

  /** All grants of the user, in any branch (the last one may not be removed). */
  @Query(
      nativeQuery = true,
      value = "SELECT count(*) FROM identity_user_branch_grant WHERE user_id = :id")
  int countGrants(@Param("id") UUID userId);

  /** Staff roles (everything except ADMIN) held in any branch; a person may hold only one. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT count(*) FROM identity_user_branch_grant g
          JOIN identity_role r ON r.id = g.role_id
          WHERE g.user_id = :id AND r.code <> 'ADMIN'
          """)
  int countStaffGrants(@Param("id") UUID userId);

  /** A branch the user shares with the administrator, to file an audit record under. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT branch_id FROM identity_user_branch_grant
          WHERE user_id = :id AND branch_id IN (:scope)
          ORDER BY created_at, id LIMIT 1
          """)
  Optional<UUID> firstBranchInScope(
      @Param("id") UUID userId, @Param("scope") Collection<UUID> scope);

  /** The unique (user, branch, role) constraint rejects a repeat. */
  @Query(
      nativeQuery = true,
      value =
          """
          INSERT INTO identity_user_branch_grant (user_id, branch_id, role_id, created_by)
          SELECT :user, :branch, id, :by FROM identity_role WHERE code = :role
          RETURNING id
          """)
  UUID insertGrant(
      @Param("user") UUID userId,
      @Param("branch") UUID branchId,
      @Param("role") String roleCode,
      @Param("by") @Nullable UUID createdBy);

  /** Moves a grant to another branch and/or role; the unique constraint rejects a repeat. */
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          """
          UPDATE identity_user_branch_grant
          SET branch_id = :branch, role_id = (SELECT id FROM identity_role WHERE code = :role)
          WHERE id = :id
          """)
  void updateGrant(
      @Param("id") UUID grantId, @Param("branch") UUID branchId, @Param("role") String roleCode);

  @Modifying
  @Query(nativeQuery = true, value = "DELETE FROM identity_user_branch_grant WHERE id = :id")
  void deleteGrant(@Param("id") UUID grantId);

  // ---------------------------------------------------------------- what a user may do

  /** Every role of the user per branch, with the permissions each role carries. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT g.branch_id AS "branchId", r.code AS "roleCode",
                 rp.permission_code AS "permissionCode"
          FROM identity_user_branch_grant g
          JOIN identity_role r ON r.id = g.role_id
          LEFT JOIN identity_role_permission rp ON rp.role_id = r.id
          WHERE g.user_id = :userId
          """)
  List<AccessRow> findAccess(@Param("userId") UUID userId);

  /** Active users whose role in the branch carries the permission (a picker, so capped). */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT DISTINCT u.id AS "id", u.full_name AS "fullName"
          FROM identity_user u
          JOIN identity_user_branch_grant g ON g.user_id = u.id
          JOIN identity_role_permission rp ON rp.role_id = g.role_id
          WHERE g.branch_id = :branchId AND rp.permission_code = :permission
            AND u.status = 'ACTIVE'
          ORDER BY u.full_name, u.id
          LIMIT 200
          """)
  List<PickerRow> findHolding(
      @Param("branchId") UUID branchId, @Param("permission") String permission);
}
