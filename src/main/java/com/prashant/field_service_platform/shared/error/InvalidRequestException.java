package com.prashant.field_service_platform.shared.error;

/** The request is malformed in a way Bean Validation does not catch, e.g. a bad cursor (400). */
public final class InvalidRequestException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  public InvalidRequestException(String code, String message) {
    super(code, message);
  }
}
