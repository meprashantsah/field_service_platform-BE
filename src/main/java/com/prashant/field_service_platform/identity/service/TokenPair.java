package com.prashant.field_service_platform.identity.service;

public record TokenPair(String accessToken, String refreshToken, long expiresInSeconds) {}
