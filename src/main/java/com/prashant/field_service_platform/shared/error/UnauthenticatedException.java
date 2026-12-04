package com.prashant.field_service_platform.shared.error;

/** The caller is not logged in, or the credentials/token are wrong (401). */
public final class UnauthenticatedException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public UnauthenticatedException(String code, String message) {
    super(code, message);
  }
}
