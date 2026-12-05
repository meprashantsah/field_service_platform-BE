package com.prashant.field_service_platform.customer.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A customer with their service addresses. */
public record CustomerResponse(
    UUID id,
    String customerNumber,
    UUID branchId,
    String type,
    String fullName,
    String email,
    String phone,
    String status,
    Instant createdAt,
    List<AddressResponse> addresses) {

  public record AddressResponse(
      UUID id,
      UUID customerId,
      String label,
      String line1,
      String line2,
      String city,
      String state,
      String postalCode,
      String country,
      BigDecimal latitude,
      BigDecimal longitude,
      String accessNotes) {}
}
