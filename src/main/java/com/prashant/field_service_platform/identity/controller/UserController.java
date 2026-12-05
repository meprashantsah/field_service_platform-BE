package com.prashant.field_service_platform.identity.controller;

import com.prashant.field_service_platform.identity.dto.AddGrantRequest;
import com.prashant.field_service_platform.identity.dto.CreateUserRequest;
import com.prashant.field_service_platform.identity.dto.EngineerResponse;
import com.prashant.field_service_platform.identity.dto.LoginRequest;
import com.prashant.field_service_platform.identity.dto.MeResponse;
import com.prashant.field_service_platform.identity.dto.RefreshRequest;
import com.prashant.field_service_platform.identity.dto.TokenResponse;
import com.prashant.field_service_platform.identity.dto.UserResponse;
import com.prashant.field_service_platform.identity.service.UserService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The user endpoints: signing in ({@code /auth}), the signed-in user ({@code /me}) and the
 * administrator's staff management ({@code /users}, permission {@code user:manage}). Login and
 * refresh are public (see SecurityConfig), hence {@code permitAll()}.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class UserController implements UserApi {

  private final UserService service;

  // ---------------------------------------------------------------- signing in
  @Override
  @PostMapping("/auth/login")
  @PreAuthorize("permitAll()")
  public TokenResponse login(@Valid @RequestBody LoginRequest request) {
    return service.login(request.email(), request.password());
  }

  @Override
  @PostMapping("/auth/refresh")
  @PreAuthorize("permitAll()")
  public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
    return service.refresh(request.refreshToken());
  }

  @Override
  @PostMapping("/auth/logout")
  @PreAuthorize("isAuthenticated()")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout() {
    service.logout(CurrentUser.current().userId());
  }

  @Override
  @GetMapping("/me")
  @PreAuthorize("isAuthenticated()")
  public MeResponse me() {
    return service.me();
  }

  // ---------------------------------------------------------------- staff accounts
  @Override
  @GetMapping("/users")
  @PreAuthorize("hasAuthority('user:manage')")
  public PageResponse<UserResponse> list(
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.list(page, size);
  }

  @Override
  @GetMapping("/users/engineers")
  @PreAuthorize("hasAuthority('installation:manage')")
  public List<EngineerResponse> engineers(@RequestParam UUID branchId) {
    return service.engineers(branchId);
  }

  @Override
  @PostMapping("/users")
  @PreAuthorize("hasAuthority('user:manage')")
  public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
    UserResponse user = service.create(request);
    return ResponseEntity.created(URI.create("/api/v1/users/" + user.id())).body(user);
  }

  @Override
  @PostMapping("/users/{userId}/grants")
  @PreAuthorize("hasAuthority('user:manage')")
  public ResponseEntity<UserResponse> addGrant(
      @PathVariable UUID userId, @Valid @RequestBody AddGrantRequest request) {
    return ResponseEntity.status(201).body(service.addGrant(userId, request));
  }

  @Override
  @PutMapping("/users/{userId}/grants/{grantId}")
  @PreAuthorize("hasAuthority('user:manage')")
  public UserResponse changeGrant(
      @PathVariable UUID userId,
      @PathVariable UUID grantId,
      @Valid @RequestBody AddGrantRequest request) {
    return service.changeGrant(userId, grantId, request);
  }

  @Override
  @DeleteMapping("/users/{userId}/grants/{grantId}")
  @PreAuthorize("hasAuthority('user:manage')")
  public ResponseEntity<Void> removeGrant(@PathVariable UUID userId, @PathVariable UUID grantId) {
    service.removeGrant(userId, grantId);
    return ResponseEntity.noContent().build();
  }

  @Override
  @PostMapping("/users/{userId}/disable")
  @PreAuthorize("hasAuthority('user:manage')")
  public UserResponse disable(@PathVariable UUID userId) {
    return service.disable(userId);
  }

  @Override
  @PostMapping("/users/{userId}/enable")
  @PreAuthorize("hasAuthority('user:manage')")
  public UserResponse enable(@PathVariable UUID userId) {
    return service.enable(userId);
  }
}
