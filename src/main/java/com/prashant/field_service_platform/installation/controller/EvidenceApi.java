package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.EvidenceSlotRequest;
import com.prashant.field_service_platform.installation.dto.EvidenceSlotResponse;
import com.prashant.field_service_platform.installation.dto.EvidenceUploadedRequest;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;

/** API documentation of the Evidence endpoints; EvidenceController implements it. */
@Tag(name = "Installation")
interface EvidenceApi {

  @Operation(
      operationId = "createEvidenceSlot",
      summary =
          "Register an evidence file and get a signed upload URL (permission `installation:complete`)",
      description =
          """
          Idempotent per `clientFileId`. Only an engineer who holds the job, or held it, may \
          register files for it. The file itself is then uploaded straight to object storage with \
          `PUT` to `uploadUrl`, sending the `uploadHeaders` (the `Content-Type` is part of the \
          signature). Calling this again with the same `clientFileId` and the same description \
          returns the same slot with a fresh link, so an offline retry never makes a duplicate; the \
          same id with a different description is `409 CLIENT_FILE_ID_REUSED`. A job holds at most \
          50 files (`422 TOO_MANY_EVIDENCE_FILES`). Slots never confirmed are removed after 24 \
          hours.\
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
                                    "clientFileId": "0f1e2d3c-4b5a-4968-8776-655443322110",
                                    "kind": "PHOTO",
                                    "contentType": "image/jpeg",
                                    "sizeBytes": 2481920
                                  }
                                  """))))
  @ApiResponse(responseCode = "200", description = "The slot (new, or the existing one on a retry)")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description =
          "The `clientFileId` was registered for a different file (`CLIENT_FILE_ID_REUSED`)")
  @ApiResponse(
      responseCode = "422",
      description = "The job already holds the maximum number of files (`TOO_MANY_EVIDENCE_FILES`)")
  EvidenceSlotResponse register(UUID jobId, EvidenceSlotRequest request);

  @Operation(
      operationId = "confirmEvidenceUploaded",
      summary = "Confirm the upload finished (permission `installation:complete`)",
      description =
          """
          The server looks the file up in storage and checks its size and type against what was \
          registered, and its SHA-256 against the one sent here. Safe to repeat: a confirmed file \
          stays confirmed. Only confirmed files can be attached to a completion.\
          """,
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {"sha256": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"}
                                  """))))
  @ApiResponse(responseCode = "200", description = "Confirmed")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "422",
      description =
          """
          The stored file does not match. `code` is one of `EVIDENCE_NOT_UPLOADED`, \
          `EVIDENCE_SIZE_MISMATCH`, `EVIDENCE_TYPE_MISMATCH`, `EVIDENCE_HASH_MISMATCH`. Upload \
          again and confirm again.\
          """)
  EvidenceSlotResponse uploaded(UUID jobId, UUID evidenceId, EvidenceUploadedRequest request);
}
