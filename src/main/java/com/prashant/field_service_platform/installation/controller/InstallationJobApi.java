package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.AssignJobRequest;
import com.prashant.field_service_platform.installation.dto.CancelJobRequest;
import com.prashant.field_service_platform.installation.dto.CreateJobRequest;
import com.prashant.field_service_platform.installation.dto.JobQuery;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.installation.dto.JobSummaryResponse;
import com.prashant.field_service_platform.installation.dto.MyJobsResponse;
import com.prashant.field_service_platform.installation.dto.PendingServiceResponse;
import com.prashant.field_service_platform.installation.dto.RescheduleJobRequest;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;

/** API documentation of the InstallationJob endpoints; InstallationJobController implements it. */
@Tag(name = "Installation")
interface InstallationJobApi {

  @Operation(
      operationId = "createInstallationJob",
      summary = "Create a job for a PENDING service (permission `installation:manage`)",
      description =
          """
          The customer's address is **snapshotted** into the job at creation. The visit window is \
          optional, but if one date is given both are required and the end must be after the start \
          (`INVALID_SCHEDULE_WINDOW`). The response carries `Location` and an `ETag` holding the job \
          version. A service that already has an open or completed job is \
          `409 JOB_ALREADY_EXISTS`.\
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
                                    "serviceId": "7f3c1b2e-5d4a-4e6f-8a9b-0c1d2e3f4a5b",
                                    "scheduledStart": "2026-12-05T05:00:00Z",
                                    "scheduledEnd": "2026-12-05T07:00:00Z"
                                  }
                                  """))))
  @Parameter(
      name = ApiDocs.IDEMPOTENCY_KEY,
      in = ParameterIn.HEADER,
      description = ApiDocs.IDEMPOTENCY_KEY_HELP)
  @ApiResponse(responseCode = "201", description = "Created (SCHEDULED)")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description = "The service already has an open or completed job (`JOB_ALREADY_EXISTS`)")
  @ApiResponse(responseCode = "422", description = ApiDocs.UNPROCESSABLE)
  ResponseEntity<JobResponse> create(CreateJobRequest request);

  @Operation(
      operationId = "listInstallationJobs",
      summary = "List jobs in the caller's branches (permission `installation:read`)",
      description =
          "Sort by `createdAt` (default), `scheduledStart`, `status` or `jobNumber`; `desc` reverses"
              + " an explicit sort. `scheduledTo` keeps jobs starting before that instant.")
  @ApiResponse(responseCode = "200", description = "A page of jobs")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<JobResponse> list(@ParameterObject JobQuery query);

  @Operation(
      operationId = "getInstallationJobSummary",
      summary = "Counters for the office home (permission `installation:read`)",
      description =
          """
          Job counts by status in the caller's branches, how many services are still waiting for a \
          job, and how many field reports need review. A pending service has at most one job that \
          is not cancelled, so `waitingForJob` is the pending services minus those jobs.\
          """)
  @ApiResponse(responseCode = "200", description = "Counters")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  JobSummaryResponse summary();

  @Operation(
      operationId = "listPendingServicesForInstallation",
      summary = "Services waiting for installation (permission `installation:manage`)",
      description =
          """
          For the create-job picker: PENDING services in the caller's branches, ordered by service \
          number. `hasJob` is true when the service already has a job that is not cancelled \
          (creating another would return `JOB_ALREADY_EXISTS`).\
          """)
  @ApiResponse(responseCode = "200", description = "A page of pending services")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<PendingServiceResponse> pendingServices(
      @Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "listMyInstallationJobs",
      summary =
          "Jobs assigned to me, for incremental pull (permission `installation:read-assigned`)",
      description =
          """
          Without `updatedSince` (first pull) returns the caller's ASSIGNED and IN_PROGRESS jobs. \
          With it, returns every job of theirs changed since then, plus **tombstones** for jobs \
          cancelled or reassigned away. A tombstone has only `id`, `jobNumber`, `status`, `version` \
          and `removed: true` (no address). The app stores the returned `serverTime` and sends it \
          as the next `updatedSince`; it is a few seconds behind the real clock so nothing is \
          missed.\
          """)
  @Parameter(name = "updatedSince", description = "Return only changes after this instant")
  @ApiResponse(responseCode = "200", description = "My jobs and tombstones")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  MyJobsResponse myJobs(
      @Nullable Instant updatedSince, @Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "listMyJobHistory",
      summary = "My finished jobs, newest first (permission `installation:read-assigned`)",
      description =
          """
          The caller's COMPLETED and CANCELLED jobs. Completed jobs carry their address and visit \
          window; a cancelled job is a bare entry (`id`, `jobNumber`, `status`, `version`, \
          `removed: true`), as in the pull. Read online, not stored on the device.\
          """)
  @ApiResponse(responseCode = "200", description = "One page of finished jobs")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<JobResponse> history(@Nullable Integer page, @Nullable Integer size);

  @Operation(
      operationId = "getInstallationJob",
      summary = "Job detail (permission `installation:read` or `installation:read-assigned`)",
      description =
          "Engineers can only see jobs assigned to them (anything else is `404`). The `ETag` holds"
              + " the version.")
  @ApiResponse(responseCode = "200", description = "The job")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  ResponseEntity<JobResponse> get(UUID jobId);

  @Operation(
      operationId = "assignInstallationJob",
      summary = "Assign or reassign an engineer (permission `installation:manage`)",
      description =
          """
          Bumps the job version; the previous engineer sees a tombstone on the next pull. \
          Assigning the engineer who already holds the job changes nothing. An engineer without the \
          engineer role in the job's branch is `422 ENGINEER_NOT_IN_BRANCH`.\
          """,
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {"engineerId": "5c6d7e8f-9a1b-4c2d-8e3f-4a5b6c7d8e9f"}
                                  """))))
  @ApiResponse(responseCode = "200", description = "Assigned; the new `ETag` is the job version")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = ApiDocs.CONFLICT)
  @ApiResponse(
      responseCode = "422",
      description = "The engineer has no engineer grant in the job's branch")
  ResponseEntity<JobResponse> assign(
      UUID jobId,
      @Parameter(description = ApiDocs.IF_MATCH_HELP) String ifMatch,
      AssignJobRequest request);

  @Operation(
      operationId = "rescheduleInstallationJob",
      summary = "Change the visit window (permission `installation:manage`)",
      description = "Only SCHEDULED or ASSIGNED jobs. Bumps the version.",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {
                                    "scheduledStart": "2026-12-06T05:00:00Z",
                                    "scheduledEnd": "2026-12-06T07:00:00Z"
                                  }
                                  """))))
  @ApiResponse(responseCode = "200", description = "Rescheduled")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = ApiDocs.CONFLICT)
  @ApiResponse(responseCode = "422", description = ApiDocs.UNPROCESSABLE)
  ResponseEntity<JobResponse> reschedule(
      UUID jobId,
      @Parameter(description = ApiDocs.IF_MATCH_HELP) String ifMatch,
      RescheduleJobRequest request);

  @Operation(
      operationId = "startInstallationJob",
      summary = "The assigned engineer starts the visit (permission `installation:complete`)",
      description =
          """
          Moves an ASSIGNED job to IN_PROGRESS and bumps the version. Only the engineer the job is \
          assigned to can call it; anyone else gets `404`. Starting a job that is already \
          IN_PROGRESS changes nothing, so a retry is safe. Online only: the app does not queue it, \
          because a start made offline would change the version under the engineer's own \
          completion. The new `ETag` is the job version.\
          """)
  @ApiResponse(responseCode = "200", description = "Started (or already started)")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(
      responseCode = "409",
      description = "The job is not ASSIGNED (`ILLEGAL_JOB_TRANSITION`)")
  ResponseEntity<JobResponse> start(UUID jobId);

  @Operation(
      operationId = "cancelInstallationJob",
      summary = "Cancel a job that is not COMPLETED (permission `installation:manage`)",
      description =
          "The open assignment is closed and the engineer sees a tombstone on the next pull.",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {"reason": "Customer cancelled the order"}
                                  """))))
  @ApiResponse(responseCode = "200", description = "Cancelled")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = ApiDocs.CONFLICT)
  ResponseEntity<JobResponse> cancel(
      UUID jobId,
      @Parameter(description = ApiDocs.IF_MATCH_HELP) String ifMatch,
      CancelJobRequest request);
}
