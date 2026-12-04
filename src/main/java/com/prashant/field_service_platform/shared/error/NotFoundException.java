package com.prashant.field_service_platform.shared.error;

/**
 * The record does not exist <em>or is not visible to the caller</em> (404, never 403, so existence
 * is not leaked).
 */
public final class NotFoundException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public NotFoundException(String code, String message) {
    super(code, message);
  }
}
