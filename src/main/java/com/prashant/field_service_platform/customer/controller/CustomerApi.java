package com.prashant.field_service_platform.customer.controller;

import com.prashant.field_service_platform.customer.dto.AddressRequest;
import com.prashant.field_service_platform.customer.dto.CustomerResponse;
import com.prashant.field_service_platform.customer.dto.CustomerResponse.AddressResponse;
import com.prashant.field_service_platform.customer.dto.RegisterCustomerRequest;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;

/** API documentation of the Customer endpoints; CustomerController implements it. */
@Tag(name = "Customers")
interface CustomerApi {

  @Operation(
      operationId = "registerCustomer",
      summary = "Register a customer with their first address (permission `customer:create`)",
      description =
          """
          `branchId` must be a branch where the caller may register customers, otherwise `404`. A \
          phone number is unique within a branch (`409 CUSTOMER_PHONE_EXISTS`). The customer \
          starts with no service: sell one with `POST /customers/{id}/services`.\
          """,
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {
                                    "branchId": "0b9a4c52-6f4e-4c61-9d0c-4a1c2f6a1b01",
                                    "type": "INDIVIDUAL",
                                    "fullName": "Asha Verma",
                                    "email": "asha.verma@example.test",
                                    "phone": "+919800000001",
                                    "address": {
                                      "label": "Home",
                                      "line1": "12 Lake View Road",
                                      "city": "Pune",
                                      "postalCode": "411001",
                                      "country": "IN"
                                    }
                                  }
                                  """))))
  @Parameter(
      name = ApiDocs.IDEMPOTENCY_KEY,
      in = ParameterIn.HEADER,
      description = ApiDocs.IDEMPOTENCY_KEY_HELP)
  @ApiResponse(responseCode = "201", description = "Created; `Location` is the new customer's URL")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description =
          "Phone already registered in this branch (`CUSTOMER_PHONE_EXISTS`) or a concurrent"
              + " duplicate request")
  @ApiResponse(responseCode = "422", description = ApiDocs.UNPROCESSABLE)
  ResponseEntity<CustomerResponse> register(RegisterCustomerRequest request);

  @Operation(
      operationId = "listCustomers",
      summary = "Search customers in the caller's branches (permission `customer:read`)",
      description = "Newest first, with each customer's addresses.")
  @Parameter(
      name = "q",
      description = "Prefix match on name, phone or customer number (case-insensitive)")
  @ApiResponse(responseCode = "200", description = "A page of customers")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<CustomerResponse> list(
      @Nullable String q, @Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "getCustomer",
      summary = "Get a customer with their addresses (permission `customer:read`)",
      description = "A customer outside the caller's branches is `404`.")
  @ApiResponse(responseCode = "200", description = "The customer")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  CustomerResponse get(UUID customerId);

  @Operation(
      operationId = "addAddress",
      summary = "Add a service address (permission `customer:update`)",
      description = "Existing addresses are untouched.")
  @Parameter(
      name = ApiDocs.IDEMPOTENCY_KEY,
      in = ParameterIn.HEADER,
      description = ApiDocs.IDEMPOTENCY_KEY_HELP)
  @ApiResponse(responseCode = "201", description = "Created")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  ResponseEntity<AddressResponse> addAddress(UUID customerId, AddressRequest request);
}
