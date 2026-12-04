package com.prashant.field_service_platform.shared.web;

/** One field-level validation problem in an error response. */
public record FieldViolation(String field, String message) {}
