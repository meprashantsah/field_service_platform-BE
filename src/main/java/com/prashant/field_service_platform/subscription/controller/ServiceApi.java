package com.prashant.field_service_platform.subscription.controller;

import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import com.prashant.field_service_platform.subscription.dto.CreateServiceRequest;
import com.prashant.field_service_platform.subscription.dto.ServiceResponse;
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

/** API documentation of the Service endpoints; ServiceController implements it. */
@Tag(name = "Services")
interface ServiceApi {

  @Operation(
      operationId = "createService",
      summary =
          "Subscribe the customer to a plan version at one address (permission `service:create`)",
      description =
          """
          The plan version's terms are **copied** into the service (`terms`). Later plan changes \
          never alter this service. Each service is independent of the customer's other services. \
          The new service starts `PENDING`. `404` when the customer, address or plan is not found \
          (or not visible), or the address belongs to another customer; `409 \
          PLAN_VERSION_NOT_AVAILABLE` when the plan version is not published; `409 \
          SERVICE_ALREADY_EXISTS` when the customer already has a pending or active service of the \
          same plan (any version) at that address. A suspended or cancelled one does not block it.\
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
                                    "addressId": "5e6f7a8b-9c0d-4e1f-a2b3-c4d5e6f7a8b9",
                                    "planId": "1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d",
                                    "planVersionNumber": 2
                                  }
                                  """))))
  @Parameter(
      name = ApiDocs.IDEMPOTENCY_KEY,
      in = ParameterIn.HEADER,
      description = ApiDocs.IDEMPOTENCY_KEY_HELP)
  @ApiResponse(responseCode = "201", description = "Service created in status PENDING")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description =
          "The plan version is not published (`PLAN_VERSION_NOT_AVAILABLE`), or the customer"
              + " already has this plan at this address (`SERVICE_ALREADY_EXISTS`)")
  ResponseEntity<ServiceResponse> create(UUID customerId, CreateServiceRequest request);

  @Operation(
      operationId = "listCustomerServices",
      summary = "List a customer's services (permission `service:read`)",
      description = "Newest first.")
  @ApiResponse(responseCode = "200", description = "A page of services")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  PageResponse<ServiceResponse> list(
      UUID customerId, @Nullable Integer page, @Nullable Integer size);
}
