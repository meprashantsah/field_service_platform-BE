package com.prashant.field_service_platform.catalog.controller;

import com.prashant.field_service_platform.catalog.dto.CreatePlanRequest;
import com.prashant.field_service_platform.catalog.dto.PlanDetailResponse;
import com.prashant.field_service_platform.catalog.dto.PlanResponse;
import com.prashant.field_service_platform.catalog.dto.PlanTermsRequest;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;

/** API documentation of the Plan endpoints; PlanController implements it. */
@Tag(name = "Plans")
interface PlanApi {

  @Operation(
      operationId = "listPlans",
      summary = "The plans that can be sold today (permission `plan:read`)",
      description =
          "The newest published version of every active plan. Plans are shared by all branches.")
  @ApiResponse(responseCode = "200", description = "Plans")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  List<PlanResponse> list();

  @Operation(
      operationId = "listAllPlans",
      summary = "Every plan with all its versions, drafts included (permission `plan:manage`)",
      description = "Ordered by name. `page` is 0-based; `size` defaults to 20, at most 100.")
  @ApiResponse(responseCode = "200", description = "A page of plans")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<PlanDetailResponse> listAll(@Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "getPlan",
      summary = "One plan with all its versions (permission `plan:manage`)")
  @ApiResponse(responseCode = "200", description = "The plan")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = "No such plan (`PLAN_NOT_FOUND`)")
  PlanDetailResponse get(UUID planId);

  @Operation(
      operationId = "createPlan",
      summary = "Create a plan with its first draft version (permission `plan:manage`)",
      description =
          """
          The code is unique (`409 PLAN_CODE_EXISTS`). The new plan has version 1 as a draft: \
          it is not sold until it is published.\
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
                                    "code": "HOME-200",
                                    "name": "Home Fibre 200",
                                    "description": "200 Mbps home broadband",
                                    "terms": {
                                      "price": 1199,
                                      "currency": "INR",
                                      "billingPeriod": "MONTHLY",
                                      "contractMonths": 12,
                                      "installationRequired": true,
                                      "paymentRequired": true,
                                      "benefits": { "speedMbps": 200, "router": "included" }
                                    }
                                  }
                                  """))))
  @ApiResponse(responseCode = "201", description = "Created; `Location` is the plan's URL")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "409", description = "The plan code is already used")
  ResponseEntity<PlanDetailResponse> create(CreatePlanRequest request);

  @Operation(
      operationId = "savePlanDraft",
      summary = "Create or replace the plan's draft version (permission `plan:manage`)",
      description =
          """
          Starts the next version as a draft, or replaces the draft the plan already has. A \
          published version never changes: to change a price, save a draft and publish it.\
          """)
  @ApiResponse(responseCode = "200", description = "The plan with its versions")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = "No such plan (`PLAN_NOT_FOUND`)")
  @ApiResponse(responseCode = "409", description = "The plan is retired, or a concurrent change")
  PlanDetailResponse saveDraft(UUID planId, PlanTermsRequest request);

  @Operation(
      operationId = "publishPlanDraft",
      summary = "Publish the plan's draft version (permission `plan:manage`)",
      description =
          """
          The draft becomes the plan's newest version and is frozen. New services use it from now \
          on; existing services keep the version they were sold on.\
          """)
  @ApiResponse(responseCode = "200", description = "The plan with its versions")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = "No such plan (`PLAN_NOT_FOUND`)")
  @ApiResponse(responseCode = "409", description = "The plan has no draft (`NO_DRAFT_TO_PUBLISH`)")
  PlanDetailResponse publishDraft(UUID planId);
}
