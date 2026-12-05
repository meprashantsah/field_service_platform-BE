package com.prashant.field_service_platform.customer.controller;

import com.prashant.field_service_platform.customer.dto.AddressRequest;
import com.prashant.field_service_platform.customer.dto.CustomerResponse;
import com.prashant.field_service_platform.customer.dto.CustomerResponse.AddressResponse;
import com.prashant.field_service_platform.customer.dto.RegisterCustomerRequest;
import com.prashant.field_service_platform.customer.service.CustomerService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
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

/** Customers and their service addresses (the office registers them). */
@RestController
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
class CustomerController implements CustomerApi {

  private final CustomerService service;

  @Override
  @PreAuthorize("hasAuthority('customer:create')")
  @PostMapping
  public ResponseEntity<CustomerResponse> register(
      @Valid @RequestBody RegisterCustomerRequest request) {
    CustomerResponse customer = service.register(request);
    return ResponseEntity.created(URI.create("/api/v1/customers/" + customer.id())).body(customer);
  }

  @Override
  @PreAuthorize("hasAuthority('customer:read')")
  @GetMapping
  public PageResponse<CustomerResponse> list(
      @RequestParam(required = false) @Nullable String q,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.list(q, page, size);
  }

  @Override
  @PreAuthorize("hasAuthority('customer:read')")
  @GetMapping("/{customerId}")
  public CustomerResponse get(@PathVariable UUID customerId) {
    return service.get(customerId);
  }

  @Override
  @PreAuthorize("hasAuthority('customer:update')")
  @PostMapping("/{customerId}/addresses")
  public ResponseEntity<AddressResponse> addAddress(
      @PathVariable UUID customerId, @Valid @RequestBody AddressRequest request) {
    return ResponseEntity.status(201).body(service.addAddress(customerId, request));
  }
}
