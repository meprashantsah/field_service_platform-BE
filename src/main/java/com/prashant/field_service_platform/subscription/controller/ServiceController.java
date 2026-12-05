package com.prashant.field_service_platform.subscription.controller;

import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.subscription.dto.CreateServiceRequest;
import com.prashant.field_service_platform.subscription.dto.ServiceResponse;
import com.prashant.field_service_platform.subscription.service.SubscriptionService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A customer's services: subscribe them to a plan at one address, and list what they have. */
@RestController
@RequestMapping("/api/v1/customers/{customerId}/services")
@RequiredArgsConstructor
class ServiceController implements ServiceApi {

  private final SubscriptionService service;

  @Override
  @PreAuthorize("hasAuthority('service:create')")
  @PostMapping
  public ResponseEntity<ServiceResponse> create(
      @PathVariable UUID customerId, @Valid @RequestBody CreateServiceRequest request) {
    return ResponseEntity.status(201).body(service.create(customerId, request));
  }

  @Override
  @PreAuthorize("hasAuthority('service:read')")
  @GetMapping
  public PageResponse<ServiceResponse> list(
      @PathVariable UUID customerId,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.listForCustomer(customerId, page, size);
  }
}
