package com.prashant.field_service_platform.identity.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under {@code app.auth}. Only the JWT secret is required; it comes from the environment.
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
    String jwtSecret,
    @DefaultValue("15m") Duration accessTokenTtl,
    @DefaultValue("7d") Duration refreshTokenTtl,
    @DefaultValue("5") int maxFailedLogins,
    @DefaultValue("15m") Duration lockDuration) {

  public AuthProperties {
    if (jwtSecret == null || jwtSecret.length() < 32) {
      throw new IllegalArgumentException(
          "app.auth.jwt-secret (JWT_SECRET) must be at least 32 characters");
    }
  }
}
