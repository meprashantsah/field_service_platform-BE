package com.prashant.field_service_platform.shared.error;

import lombok.Getter;

/**
 * Base of every expected, business-level failure. Carries a stable machine-readable {@code code}
 * that clients can switch on; the central advice maps the concrete type to an HTTP status.
 *
 * <p>Modules contribute their own codes (strings) but not new subclasses, so the status mapping
 * stays in one place.
 */
@Getter
public abstract sealed class ApplicationException extends RuntimeException
    permits NotFoundException,
        ConflictException,
        BusinessRuleViolation,
        ForbiddenException,
        UnauthenticatedException,
        AccountLockedException,
        InvalidRequestException {

  private static final long serialVersionUID = 1L;

  private final String code;

  protected ApplicationException(String code, String message) {
    super(message);
    this.code = code;
  }
}
