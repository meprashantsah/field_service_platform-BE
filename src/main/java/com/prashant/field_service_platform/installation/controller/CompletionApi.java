package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.BatchCompletionRequest;
import com.prashant.field_service_platform.installation.dto.BatchCompletionResponse;
import com.prashant.field_service_platform.installation.dto.CompletionDetail;
import com.prashant.field_service_platform.installation.dto.CompletionRequest;
import com.prashant.field_service_platform.installation.dto.CompletionResponse;
import com.prashant.field_service_platform.installation.dto.ResolveRequest;
import com.prashant.field_service_platform.installation.enums.SubmissionStatus;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;

/** API documentation of the Completion endpoints; CompletionController implements it. */
@Tag(name = "Installation")
interface CompletionApi {

  @Operation(
      operationId = "submitCompletion",
      summary =
          "Complete a job, online or as a delayed offline sync (permission `installation:complete`)",
      description =
          """
          **Rules**
          - `(jobId, syncId)` is unique. Repeating the same body returns the **original stored \
          result** with `Idempotency-Replayed: true` and has no second effect. The same `syncId` \
          with a different body (or from another engineer) is `409 SYNC_ID_REUSED`.
          - It is applied only if the job is still open **and assigned to the caller** and its \
          `version` equals `baseVersion`. Any change since then (reschedule, cancel, reassign) \
          means the office must look.
          - Otherwise nothing is applied and nothing is thrown away: the submission, its devices, \
          materials and evidence are stored as `NEEDS_REVIEW` and the response is \
          `409 COMPLETION_NEEDS_REVIEW`. Repeating it returns the same `409`.
          - `completedAtClient` is data only; the server records its own `receivedAt`.
          - An engineer who held the job at some point may still submit for it (so work done after \
          a reassignment is kept); anyone else gets 404.\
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
                                    "syncId": "6a7b8c9d-0e1f-4a2b-8c3d-4e5f6a7b8c9d",
                                    "baseVersion": 3,
                                    "completedAtClient": "2026-12-03T06:48:12Z",
                                    "notes": "Cable run through the balcony, customer present.",
                                    "devices": [
                                      {
                                        "deviceType": "ONT",
                                        "manufacturer": "Acme",
                                        "model": "X200",
                                        "serialNumber": "ACM200-77A1-0042",
                                        "macAddress": "00:1a:2b:3c:4d:5e",
                                        "action": "INSTALLED"
                                      }
                                    ],
                                    "materials": [
                                      {"itemCode": "CABLE-CAT6", "quantity": 35.5, "unit": "m"}
                                    ],
                                    "evidenceIds": ["5d4c3b2a-1908-4f7e-a6d5-c4b3a2918070"]
                                  }
                                  """))))
  @ApiResponse(
      responseCode = "201",
      description = "Applied; the job is now `COMPLETED`",
      content =
          @Content(
              schema = @Schema(implementation = CompletionResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {
                            "submissionId": "b7c8d9e0-f1a2-4b3c-8d4e-5f6a7b8c9d0e",
                            "jobId": "c1d2e3f4-a5b6-4c7d-8e9f-a0b1c2d3e4f5",
                            "syncId": "6a7b8c9d-0e1f-4a2b-8c3d-4e5f6a7b8c9d",
                            "status": "APPLIED",
                            "jobStatus": "COMPLETED",
                            "jobVersion": 4
                          }
                          """)))
  @ApiResponse(
      responseCode = "200",
      description =
          "A repeat of an already-applied submission: the stored result, with"
              + " `Idempotency-Replayed: true`",
      content = @Content(schema = @Schema(implementation = CompletionResponse.class)))
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description =
          """
          `COMPLETION_NEEDS_REVIEW`: not applied, kept for the office (the body's `submission` \
          holds the stored result and `conflictReason`). Or `SYNC_ID_REUSED`.\
          """,
      content =
          @Content(
              mediaType = "application/problem+json",
              examples =
                  @ExampleObject(
                      value =
                          """
                          {
                            "title": "Conflict",
                            "status": 409,
                            "code": "COMPLETION_NEEDS_REVIEW",
                            "detail": "The job was cancelled by the office after your last sync. Your submission and photos were kept for review.",
                            "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
                            "submission": {
                              "submissionId": "b7c8d9e0-f1a2-4b3c-8d4e-5f6a7b8c9d0e",
                              "jobId": "c1d2e3f4-a5b6-4c7d-8e9f-a0b1c2d3e4f5",
                              "syncId": "6a7b8c9d-0e1f-4a2b-8c3d-4e5f6a7b8c9d",
                              "status": "NEEDS_REVIEW",
                              "conflictReason": "JOB_CANCELLED",
                              "jobStatus": "CANCELLED",
                              "jobVersion": 5
                            }
                          }
                          """)))
  @ApiResponse(
      responseCode = "422",
      description =
          """
          Valid shape but not acceptable: `DUPLICATE_SERIAL`, `DUPLICATE_EVIDENCE`, \
          `EVIDENCE_NOT_FOUND`, `EVIDENCE_NOT_READY` (not uploaded and confirmed, someone else's, \
          or already used). Nothing is stored.\
          """)
  ResponseEntity<Object> submit(UUID jobId, CompletionRequest request);

  @Operation(
      operationId = "submitCompletionsBatch",
      summary =
          "Submit several queued completions in one request (permission `installation:complete`)",
      description =
          """
          Items are handled one by one, in the order given, each in its own transaction, so one \
          failing item never blocks the others. The response is always `207`; each result carries \
          the status the single call would have returned (`201`, `200`, `409`, `404`, `422`, ...). \
          Retrying the whole batch is safe: items already stored come back as `200`/`409` replays. \
          At most 50 items. A malformed body (or more than 50 items) is a plain `400` for the whole \
          request.\
          """)
  @ApiResponse(
      responseCode = "207",
      description = "Per-item results (HTTP 207 Multi-Status)",
      content = @Content(schema = @Schema(implementation = BatchCompletionResponse.class)))
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  ResponseEntity<BatchCompletionResponse> submitBatch(BatchCompletionRequest request);

  @Operation(
      operationId = "listJobCompletions",
      summary = "Submissions for a job, oldest first (permission `installation:read`)",
      description =
          "Office view: each submission with its devices, materials and evidence (short-lived"
              + " download links).")
  @ApiResponse(responseCode = "200", description = "A page of submissions")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  PageResponse<CompletionDetail> forJob(UUID jobId, @Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "listCompletionReviewQueue",
      summary =
          "The review queue: submissions in your branches, oldest first (permission `installation:review`)",
      description = "`status` defaults to `NEEDS_REVIEW`.")
  @ApiResponse(responseCode = "200", description = "A page of submissions")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<CompletionDetail> queue(
      SubmissionStatus status, @Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "resolveCompletion",
      summary = "Office decision on a NEEDS_REVIEW submission (permission `installation:review`)",
      description =
          """
          `APPROVE` applies the completion if the job can still be completed (the job becomes \
          `COMPLETED`, its version moves, so the engineer sees it on the next pull); if not (for \
          example it was cancelled meanwhile) it is `409 SUBMISSION_NOT_REVIEWABLE` and the \
          submission stays in the queue. `REJECT` leaves the job unchanged. Either way the \
          decision is audited. A submission can be decided once.\
          """,
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {"decision": "APPROVE", "note": "Checked with the engineer by phone."}
                                  """))))
  @ApiResponse(responseCode = "200", description = "Resolved")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description =
          "Already decided, or the job can no longer be completed (`SUBMISSION_NOT_REVIEWABLE`)")
  CompletionDetail resolve(UUID submissionId, ResolveRequest request);
}
