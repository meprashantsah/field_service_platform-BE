package com.prashant.field_service_platform.audit.controller;

import com.prashant.field_service_platform.audit.dto.AuditPage;
import com.prashant.field_service_platform.audit.dto.AuditQuery;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;

/** API documentation of the Audit endpoints; AuditController implements it. */
@Tag(name = "Audit")
interface AuditApi {

  @Operation(
      operationId = "listAuditRecords",
      summary = "Read the audit trail for the caller's branches (permission `audit:read`)",
      description =
          "Newest first, with keyset pagination: send the `nextCursor` of one page as `cursor` to"
              + " get the next. Every filter only narrows the caller's scope.")
  @ApiResponse(responseCode = "200", description = "Audit records, newest first")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  AuditPage list(@ParameterObject AuditQuery query);
}
