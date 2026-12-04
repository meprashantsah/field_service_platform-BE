package com.prashant.field_service_platform.shared.error;

/** The request conflicts with current state: duplicate business key, stale version (409). */
public final class ConflictException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public ConflictException(String code, String message) {
    super(code, message);
  }
}
