package com.prashant.field_service_platform.shared.error;

/**
 * The caller is authenticated and can see the record, but may not perform this action (403). For
 * records the caller cannot see at all, use {@link NotFoundException}.
 */
public final class ForbiddenException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public ForbiddenException(String code, String message) {
    super(code, message);
  }
}
