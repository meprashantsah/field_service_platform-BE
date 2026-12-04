package com.prashant.field_service_platform.shared.error;

/** The request is well-formed but breaks a business rule, e.g. an illegal state change (422). */
public final class BusinessRuleViolation extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public BusinessRuleViolation(String code, String message) {
    super(code, message);
  }
}
