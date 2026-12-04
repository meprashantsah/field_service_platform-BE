package com.prashant.field_service_platform.identity.controller;

import com.prashant.field_service_platform.identity.dto.LoginRequest;
import com.prashant.field_service_platform.identity.dto.RefreshRequest;
import com.prashant.field_service_platform.identity.dto.TokenResponse;
import com.prashant.field_service_platform.identity.service.AuthService;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Login and refresh are public (see SecurityConfig); logout needs a logged-in user. */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
class AuthController {

  private final AuthService authService;

  @PostMapping("/login")
  TokenResponse login(@Valid @RequestBody LoginRequest request) {
    return TokenResponse.from(authService.login(request.email(), request.password()));
  }

  @PostMapping("/refresh")
  TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
    return TokenResponse.from(authService.refresh(request.refreshToken()));
  }

  @PostMapping("/logout")
  @PreAuthorize("isAuthenticated()")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logout() {
    authService.logout(CurrentUser.current().userId());
  }
}
