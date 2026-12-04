package com.prashant.field_service_platform.identity.dto;

import com.prashant.field_service_platform.identity.service.TokenPair;

public record TokenResponse(
    String accessToken, String refreshToken, String tokenType, long expiresInSeconds) {

  public static TokenResponse from(TokenPair pair) {
    return new TokenResponse(
        pair.accessToken(), pair.refreshToken(), "Bearer", pair.expiresInSeconds());
  }
}
