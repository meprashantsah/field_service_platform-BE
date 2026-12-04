package com.prashant.field_service_platform.shared.error;

/** The account is temporarily locked after too many failed logins (423). */
public final class AccountLockedException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public AccountLockedException(String code, String message) {
    super(code, message);
  }
}
