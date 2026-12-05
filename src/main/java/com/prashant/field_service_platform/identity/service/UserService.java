package com.prashant.field_service_platform.identity.service;

import com.prashant.field_service_platform.branch.facade.BranchFacade;
import com.prashant.field_service_platform.branch.facade.BranchView;
import com.prashant.field_service_platform.identity.config.AuthProperties;
import com.prashant.field_service_platform.identity.domain.RefreshToken;
import com.prashant.field_service_platform.identity.domain.User;
import com.prashant.field_service_platform.identity.dto.AddGrantRequest;
import com.prashant.field_service_platform.identity.dto.CreateUserRequest;
import com.prashant.field_service_platform.identity.dto.EngineerResponse;
import com.prashant.field_service_platform.identity.dto.MeResponse;
import com.prashant.field_service_platform.identity.dto.TokenResponse;
import com.prashant.field_service_platform.identity.dto.UserResponse;
import com.prashant.field_service_platform.identity.dto.UserResponse.GrantResponse;
import com.prashant.field_service_platform.identity.facade.IdentityFacade;
import com.prashant.field_service_platform.identity.facade.UserView;
import com.prashant.field_service_platform.identity.repository.RefreshTokenRepository;
import com.prashant.field_service_platform.identity.repository.UserRepository;
import com.prashant.field_service_platform.identity.repository.UserRepository.AccessRow;
import com.prashant.field_service_platform.identity.repository.UserRepository.GrantRow;
import com.prashant.field_service_platform.identity.repository.UserRepository.UserRow;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.AccountLockedException;
import com.prashant.field_service_platform.shared.error.ApplicationException;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.error.UnauthenticatedException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.security.CurrentUser.BranchAccess;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Everything about users: signing in (login, refresh-token rotation, logout), the signed-in user's
 * own profile, and the administrator's management of staff accounts and roles. Administration is
 * limited to the branches where the caller holds {@code user:manage}; other people and branches
 * look like they do not exist (404). Every change is audited in the same transaction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService implements IdentityFacade {

  private static final String MANAGE = "user:manage";
  private static final String ADMIN_ROLE = "ADMIN";
  private static final String INVALID_CREDENTIALS = "INVALID_CREDENTIALS";
  private static final String INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN";
  // The office picks engineers for "assign"; these are installation's permission names.
  private static final String ASSIGN_JOBS = "installation:manage";
  private static final String WORK_JOBS = "installation:complete";

  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final BranchFacade branches;
  private final PasswordEncoder passwordEncoder;
  private final TokenIssuer tokens;
  private final AuthProperties properties;
  private final AuditPort audit;
  private final Clock clock;

  private String unknownUserHash;

  // ---------------------------------------------------------------- signing in
  // A rejected request still commits what it recorded (the failed-login counter, a revoked token
  // family), hence noRollbackFor.

  @Transactional(noRollbackFor = ApplicationException.class)
  public TokenResponse login(String email, String password) {
    Instant now = clock.instant();
    User user = users.findByEmail(email).orElse(null);
    if (user == null) {
      // Do the same hashing work so response time does not reveal which emails exist.
      if (unknownUserHash == null) {
        unknownUserHash = passwordEncoder.encode("unknown-user");
      }
      passwordEncoder.matches(password, unknownUserHash);
      throw invalidCredentials();
    }
    if (user.isLockedOut(now)) {
      throw new AccountLockedException(
          "ACCOUNT_LOCKED", "Too many failed attempts. Try again later.");
    }
    if (!user.isActive() || !passwordEncoder.matches(password, user.getPasswordHash())) {
      user.loginFailed(now, properties.maxFailedLogins(), properties.lockDuration());
      throw invalidCredentials();
    }
    user.loginSucceeded(now);
    log.info("Login succeeded for user {}", user.getId());
    return issue(user.getId(), UUID.randomUUID(), now);
  }

  /**
   * Single use: the presented token is revoked and replaced; reusing an old one revokes the family.
   */
  @Transactional(noRollbackFor = ApplicationException.class)
  public TokenResponse refresh(String rawToken) {
    Instant now = clock.instant();
    RefreshToken current =
        refreshTokens
            .findByTokenHash(TokenIssuer.hash(rawToken))
            .orElseThrow(() ->
                new UnauthenticatedException(INVALID_REFRESH_TOKEN, "Invalid refresh token."));

    if (current.isRevoked()) {
      refreshTokens.revokeFamily(current.getFamilyId(), now);
      log.warn("Refresh token reuse detected; revoked family of user {}", current.getUserId());
      throw new UnauthenticatedException(INVALID_REFRESH_TOKEN, "Invalid refresh token.");
    }
    User user = users.findById(current.getUserId()).orElse(null);
    if (current.isExpired(now) || user == null || !user.isActive() || user.isLockedOut(now)) {
      throw new UnauthenticatedException(INVALID_REFRESH_TOKEN, "Invalid refresh token.");
    }

    String newRaw = tokens.newRefreshToken();
    RefreshToken next =
        refreshTokens.saveAndFlush(
            RefreshToken.issue(
                user.getId(),
                TokenIssuer.hash(newRaw),
                current.getFamilyId(),
                now.plus(properties.refreshTokenTtl())));
    if (refreshTokens.revokeIfActive(current.getId(), now, next.getId()) == 0) {
      // Another request rotated the same token at the same time: treat it as reuse.
      refreshTokens.revokeFamily(current.getFamilyId(), now);
      throw new UnauthenticatedException(INVALID_REFRESH_TOKEN, "Invalid refresh token.");
    }
    return token(user.getId(), newRaw);
  }

  @Transactional
  public void logout(UUID userId) {
    refreshTokens.revokeAllForUser(userId, clock.instant());
  }

  private TokenResponse issue(UUID userId, UUID familyId, Instant now) {
    String raw = tokens.newRefreshToken();
    refreshTokens.save(
        RefreshToken.issue(
            userId, TokenIssuer.hash(raw), familyId, now.plus(properties.refreshTokenTtl())));
    return token(userId, raw);
  }

  private TokenResponse token(UUID userId, String refreshToken) {
    return new TokenResponse(
        tokens.accessToken(userId),
        refreshToken,
        "Bearer",
        properties.accessTokenTtl().toSeconds());
  }

  private static UnauthenticatedException invalidCredentials() {
    return new UnauthenticatedException(INVALID_CREDENTIALS, "Invalid email or password.");
  }

  /** Builds the {@link CurrentUser} for a request from the database (user must be active). */
  public Optional<CurrentUser> loadCurrentUser(UUID userId) {
    return users
        .findById(userId)
        .filter(User::isActive)
        .map(user -> new CurrentUser(user.getId(), user.getFullName(), branchAccess(user.getId())));
  }

  /** The signed-in user's own profile: their roles per branch and permissions. */
  public MeResponse me() {
    CurrentUser user = CurrentUser.current();
    Map<UUID, BranchView> byId =
        branches.findAllById(user.branches().keySet()).stream()
            .collect(Collectors.toMap(BranchView::id, Function.identity()));
    return MeResponse.from(user, byId);
  }

  private Map<UUID, BranchAccess> branchAccess(UUID userId) {
    Map<UUID, Set<String>> roles = new HashMap<>();
    Map<UUID, Set<String>> permissions = new HashMap<>();
    for (AccessRow row : users.findAccess(userId)) {
      roles.computeIfAbsent(row.getBranchId(), id -> new HashSet<>()).add(row.getRoleCode());
      Set<String> branchPermissions =
          permissions.computeIfAbsent(row.getBranchId(), id -> new HashSet<>());
      if (row.getPermissionCode() != null) {
        branchPermissions.add(row.getPermissionCode());
      }
    }
    Map<UUID, BranchAccess> result = new HashMap<>();
    roles.forEach((branchId, branchRoles) ->
        result.put(
            branchId,
            new BranchAccess(Set.copyOf(branchRoles), Set.copyOf(permissions.get(branchId)))));
    return Map.copyOf(result);
  }

  // ---------------------------------------------------------------- facade for other modules

  @Override
  public boolean holdsPermission(UUID userId, UUID branchId, String permission) {
    if (!users.findById(userId).filter(User::isActive).isPresent()) {
      return false;
    }
    BranchAccess access = branchAccess(userId).get(branchId);
    return access != null && access.permissions().contains(permission);
  }

  @Override
  public List<UserView> findUsersWith(UUID branchId, String permission) {
    return users.findHolding(branchId, permission).stream()
        .map(row -> new UserView(row.getId(), row.getFullName()))
        .toList();
  }

  @Override
  public List<UserView> getUsers(Collection<UUID> userIds) {
    if (userIds.isEmpty()) {
      return List.of();
    }
    return users.findAllById(userIds).stream()
        .map(u -> new UserView(u.getId(), u.getFullName()))
        .toList();
  }

  // ---------------------------------------------------------------- administration

  public PageResponse<UserResponse> list(@Nullable Integer pageNumber, @Nullable Integer size) {
    PageQuery page = PageQuery.parse(pageNumber, size, Sort.unsorted());
    Set<UUID> scope = scope();
    if (scope.isEmpty()) {
      return new PageResponse<>(List.of(), page.page(), page.size(), 0, 0);
    }
    long total = users.countVisible(scope);
    List<UserRow> rows = users.findVisible(scope, page.size(), (long) page.page() * page.size());
    int pages = (int) ((total + page.size() - 1) / page.size());
    return new PageResponse<>(toResponses(rows, scope), page.page(), page.size(), total, pages);
  }

  /** Engineers of one branch, for the office's "assign" form; a branch it cannot manage is 404. */
  public List<EngineerResponse> engineers(UUID branchId) {
    if (!CurrentUser.current().branchesWith(ASSIGN_JOBS).contains(branchId)) {
      throw new NotFoundException("BRANCH_NOT_FOUND", "Branch not found.");
    }
    return findUsersWith(branchId, WORK_JOBS).stream()
        .map(user -> new EngineerResponse(user.id(), user.fullName()))
        .toList();
  }

  @Transactional
  public UserResponse create(CreateUserRequest request) {
    Set<UUID> scope = scope();
    requireBranch(scope, request.branchId());
    String email = request.email().trim();
    if (users.findByEmail(email).isPresent()) {
      throw emailTaken();
    }
    User user =
        User.create(
            email,
            passwordEncoder.encode(request.password()),
            request.fullName().trim(),
            blankToNull(request.phone()),
            clock.instant());
    try {
      users.saveAndFlush(user);
    } catch (DataIntegrityViolationException e) {
      throw emailTaken();
    }
    users.insertGrant(
        user.getId(), request.branchId(), request.role().name(), CurrentUser.current().userId());
    record(
        "identity.user.created",
        user.getId(),
        request.branchId(),
        Map.of("role", request.role().name(), "name", user.getFullName()));
    return view(user.getId(), scope);
  }

  @Transactional
  public UserResponse addGrant(UUID userId, AddGrantRequest request) {
    Set<UUID> scope = scope();
    requireVisible(userId, scope);
    requireBranch(scope, request.branchId());
    users.findForUpdate(userId); // serialises two administrators adding at once
    if (users.countStaffGrants(userId) > 0) {
      throw new ConflictException(
          "STAFF_ROLE_ALREADY_ASSIGNED",
          "This person already has a branch and role. Change it instead of adding another.");
    }
    try {
      users.insertGrant(
          userId, request.branchId(), request.role().name(), CurrentUser.current().userId());
    } catch (DataIntegrityViolationException e) {
      throw new ConflictException(
          "GRANT_ALREADY_EXISTS", "This person already holds that role in that branch.");
    }
    record(
        "identity.user.grant-added",
        userId,
        request.branchId(),
        Map.of("role", request.role().name(), "name", load(userId).getFullName()));
    return view(userId, scope);
  }

  /** Moves a role to another branch and/or changes the role itself, as one audited change. */
  @Transactional
  public UserResponse changeGrant(UUID userId, UUID grantId, AddGrantRequest request) {
    Set<UUID> scope = scope();
    requireVisible(userId, scope);
    GrantRow grant = grantInScope(userId, grantId, scope);
    if (userId.equals(CurrentUser.current().userId())) {
      throw new BusinessRuleViolation(
          "CANNOT_CHANGE_OWN_ACCESS", "You cannot change your own access.");
    }
    if (ADMIN_ROLE.equals(grant.getRoleCode())) {
      throw new BusinessRuleViolation(
          "ADMIN_ROLE_CANNOT_BE_CHANGED", "An administrator role cannot be changed here.");
    }
    requireBranch(scope, request.branchId());
    boolean unchanged =
        grant.getBranchId().equals(request.branchId())
            && grant.getRoleCode().equals(request.role().name());
    if (!unchanged) {
      try {
        users.updateGrant(grantId, request.branchId(), request.role().name());
      } catch (DataIntegrityViolationException e) {
        throw new ConflictException(
            "GRANT_ALREADY_EXISTS", "This person already holds that role in that branch.");
      }
      record(
          "identity.user.grant-changed",
          userId,
          request.branchId(),
          Map.of(
              "name", load(userId).getFullName(),
              "fromBranchId", grant.getBranchId().toString(),
              "fromRole", grant.getRoleCode(),
              "toBranchId", request.branchId().toString(),
              "toRole", request.role().name()));
    }
    return view(userId, scope);
  }

  @Transactional
  public void removeGrant(UUID userId, UUID grantId) {
    Set<UUID> scope = scope();
    requireVisible(userId, scope);
    GrantRow grant = grantInScope(userId, grantId, scope);
    if (userId.equals(CurrentUser.current().userId())) {
      throw new BusinessRuleViolation(
          "CANNOT_CHANGE_OWN_ACCESS", "You cannot remove your own access.");
    }
    // Lock the person so two administrators cannot each remove what looks like "not the last" one.
    users.findForUpdate(userId);
    if (users.countGrants(userId) <= 1) {
      throw new ConflictException(
          "LAST_GRANT_CANNOT_BE_REMOVED",
          "A person must keep at least one role. Disable the account instead.");
    }
    users.deleteGrant(grantId);
    record(
        "identity.user.grant-removed",
        userId,
        grant.getBranchId(),
        Map.of("role", grant.getRoleCode(), "name", load(userId).getFullName()));
  }

  @Transactional
  public UserResponse disable(UUID userId) {
    Set<UUID> scope = scope();
    requireVisible(userId, scope);
    if (userId.equals(CurrentUser.current().userId())) {
      throw new BusinessRuleViolation(
          "CANNOT_DISABLE_YOURSELF", "You cannot disable your own account.");
    }
    User user = load(userId);
    if (user.isActive()) {
      user.disable(clock.instant());
      // Signed-in devices must not be able to keep renewing their session.
      refreshTokens.revokeAllForUser(userId, clock.instant());
      record(
          "identity.user.disabled",
          userId,
          branchOf(userId, scope),
          Map.of("name", user.getFullName()));
    }
    users.flush(); // the view below is read with SQL
    return view(userId, scope);
  }

  @Transactional
  public UserResponse enable(UUID userId) {
    Set<UUID> scope = scope();
    requireVisible(userId, scope);
    User user = load(userId);
    boolean wasDisabled = !user.isActive();
    user.enable(clock.instant()); // also lifts a failed-login lock
    if (wasDisabled) {
      record(
          "identity.user.enabled",
          userId,
          branchOf(userId, scope),
          Map.of("name", user.getFullName()));
    }
    users.flush(); // the view below is read with SQL
    return view(userId, scope);
  }

  private static Set<UUID> scope() {
    return CurrentUser.current().branchesWith(MANAGE);
  }

  private void requireBranch(Set<UUID> scope, UUID branchId) {
    if (!scope.contains(branchId) || branches.findAllById(List.of(branchId)).isEmpty()) {
      throw new NotFoundException("BRANCH_NOT_FOUND", "Branch not found.");
    }
  }

  /** The grant must belong to this person and sit in a branch the caller administers. */
  private GrantRow grantInScope(UUID userId, UUID grantId, Set<UUID> scope) {
    return users
        .findGrant(grantId)
        .filter(found -> found.getUserId().equals(userId) && scope.contains(found.getBranchId()))
        .orElseThrow(() -> new NotFoundException("GRANT_NOT_FOUND", "Grant not found."));
  }

  private void requireVisible(UUID userId, Set<UUID> scope) {
    if (scope.isEmpty() || users.findVisibleById(userId, scope).isEmpty()) {
      throw new NotFoundException("USER_NOT_FOUND", "User not found.");
    }
  }

  private User load(UUID userId) {
    return users
        .findById(userId)
        .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User not found."));
  }

  private @Nullable UUID branchOf(UUID userId, Set<UUID> scope) {
    return users.firstBranchInScope(userId, scope).orElse(null);
  }

  private UserResponse view(UUID userId, Set<UUID> scope) {
    UserRow row =
        users
            .findVisibleById(userId, scope)
            .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User not found."));
    return toResponses(List.of(row), scope).getFirst();
  }

  private List<UserResponse> toResponses(List<UserRow> rows, Set<UUID> scope) {
    if (rows.isEmpty()) {
      return List.of();
    }
    List<GrantRow> grants = users.findGrants(rows.stream().map(UserRow::getId).toList(), scope);
    Map<UUID, BranchView> byId =
        branches
            .findAllById(grants.stream().map(GrantRow::getBranchId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(BranchView::id, Function.identity()));
    Map<UUID, List<GrantResponse>> grantsByUser =
        grants.stream()
            .collect(
                Collectors.groupingBy(
                    GrantRow::getUserId,
                    Collectors.mapping(
                        grant -> toResponse(grant, byId.get(grant.getBranchId())),
                        Collectors.toList())));
    return rows.stream()
        .map(row ->
            new UserResponse(
                row.getId(),
                row.getEmail(),
                row.getFullName(),
                row.getPhone(),
                row.getStatus(),
                row.getCreatedAt(),
                row.getLastLoginAt(),
                grantsByUser.getOrDefault(row.getId(), List.of())))
        .toList();
  }

  private static GrantResponse toResponse(GrantRow grant, @Nullable BranchView branch) {
    return new GrantResponse(
        grant.getId(),
        grant.getBranchId(),
        branch == null ? "" : branch.code(),
        branch == null ? "" : branch.name(),
        grant.getRoleCode());
  }

  private void record(
      String action, UUID userId, @Nullable UUID branchId, Map<String, Object> summary) {
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("User")
            .entityId(userId)
            .branchId(branchId)
            .summary(summary)
            .build());
  }

  private static ConflictException emailTaken() {
    return new ConflictException("EMAIL_ALREADY_USED", "Someone already uses that email address.");
  }

  private static @Nullable String blankToNull(@Nullable String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
