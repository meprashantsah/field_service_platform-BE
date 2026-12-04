package com.prashant.field_service_platform.identity.service;

import com.prashant.field_service_platform.identity.config.AuthProperties;
import com.prashant.field_service_platform.identity.domain.RefreshToken;
import com.prashant.field_service_platform.identity.domain.User;
import com.prashant.field_service_platform.identity.repository.RefreshTokenRepository;
import com.prashant.field_service_platform.identity.repository.UserRepository;
import com.prashant.field_service_platform.shared.error.AccountLockedException;
import com.prashant.field_service_platform.shared.error.ApplicationException;
import com.prashant.field_service_platform.shared.error.UnauthenticatedException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Login, refresh-token rotation and logout. A rejected request still commits what it recorded (the
 * failed-login counter, a revoked token family), hence {@code noRollbackFor}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(noRollbackFor = ApplicationException.class)
public class AuthService {

  private static final String INVALID_CREDENTIALS = "INVALID_CREDENTIALS";
  private static final String INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN";

  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final PasswordEncoder passwordEncoder;
  private final TokenIssuer tokens;
  private final AuthProperties properties;
  private final Clock clock;

  private String unknownUserHash;

  public TokenPair login(String email, String password) {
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
  public TokenPair refresh(String rawToken) {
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
    return new TokenPair(
        tokens.accessToken(user.getId()), newRaw, properties.accessTokenTtl().toSeconds());
  }

  public void logout(UUID userId) {
    refreshTokens.revokeAllForUser(userId, clock.instant());
  }

  private TokenPair issue(UUID userId, UUID familyId, Instant now) {
    String raw = tokens.newRefreshToken();
    refreshTokens.save(
        RefreshToken.issue(
            userId, TokenIssuer.hash(raw), familyId, now.plus(properties.refreshTokenTtl())));
    return new TokenPair(tokens.accessToken(userId), raw, properties.accessTokenTtl().toSeconds());
  }

  private static UnauthenticatedException invalidCredentials() {
    return new UnauthenticatedException(INVALID_CREDENTIALS, "Invalid email or password.");
  }
}
