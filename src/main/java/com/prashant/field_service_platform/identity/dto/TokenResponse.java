package com.prashant.field_service_platform.identity.dto;

public record TokenResponse(
    String accessToken, String refreshToken, String tokenType, long expiresInSeconds) {}
